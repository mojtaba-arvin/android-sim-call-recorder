#!/usr/bin/env bash
set -euo pipefail

SDK_ROOT="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
if [[ -z "$SDK_ROOT" ]]; then
  echo "ANDROID_SDK_ROOT or ANDROID_HOME is required." >&2
  exit 2
fi
AAPT="$SDK_ROOT/build-tools/37.0.0/aapt"
STANDALONE="app/build/outputs/apk/standalone/debug/app-standalone-debug.apk"
GHIF_LOCAL="app/build/outputs/apk/ghifLocal/debug/app-ghifLocal-debug.apk"
[[ -x "$AAPT" ]] || { echo "Pinned Android build-tools aapt is missing." >&2; exit 2; }
[[ -s "$STANDALONE" ]] || { echo "Standalone debug APK is missing." >&2; exit 2; }
[[ -s "$GHIF_LOCAL" ]] || { echo "Ghif Local debug APK is missing." >&2; exit 2; }

standalone_badging="$("$AAPT" dump badging "$STANDALONE")"
local_badging="$("$AAPT" dump badging "$GHIF_LOCAL")"
grep -Fq "package: name='com.mojtaba.simcallrecorder'" <<< "$standalone_badging"
grep -Fq "application-label:'SIM Call Recorder'" <<< "$standalone_badging"
grep -Fq "package: name='com.mojtaba.simcallrecorder.ghiflocal'" <<< "$local_badging"
grep -Fq "application-label:'Ghif Local'" <<< "$local_badging"

release_output="$(./gradlew --no-daemon --console=plain :app:assembleGhifLocalRelease 2>&1 || true)"
if ! grep -Fq "Task ':app:assembleGhifLocalRelease' not found" <<< "$release_output"; then
  echo "ghifLocalRelease was not rejected as an unavailable variant." >&2
  printf '%s\\n' "$release_output" >&2
  exit 1
fi

echo "Standalone and Ghif Local APK identities passed; ghifLocalRelease is unavailable."
