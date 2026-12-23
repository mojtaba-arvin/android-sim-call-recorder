#!/usr/bin/env bash
set -euo pipefail

apk="${1:-standalone-debug-release/app-standalone-debug.apk}"
test -s "$apk"

adb install -r "$apk"
adb shell monkey -p com.mojtaba.simcallrecorder -c android.intent.category.LAUNCHER 1

for _ in {1..20}; do
  if adb shell ps | grep -Fq "com.mojtaba.simcallrecorder"; then
    if adb shell dumpsys activity activities | grep -Fq "com.mojtaba.simcallrecorder"; then
      echo "PASS: exact packaged standalone debug candidate installed and launched."
      exit 0
    fi
  fi
  sleep 1
done

echo "FAIL: exact packaged standalone debug candidate did not remain active after launcher startup." >&2
adb logcat -d -t 1500 | tail -n 200 >&2
exit 1
