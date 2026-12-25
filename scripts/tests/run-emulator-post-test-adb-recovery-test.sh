#!/usr/bin/env bash
set -euo pipefail
repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

for hanging_command in start-server wait-for-device; do
  case_dir="$tmp/$hanging_command"
  mkdir -p "$case_dir/bin" "$case_dir/scripts/ci"
  cp "$repo_root/scripts/ci/run-emulator-tests.sh" "$case_dir/scripts/ci/run-emulator-tests.sh"
  cp "$repo_root/scripts/ci/clear-logcat-fail-closed.sh" "$case_dir/scripts/ci/clear-logcat-fail-closed.sh"
  cp "$repo_root/scripts/ci/bounded-timeout.sh" "$case_dir/scripts/ci/bounded-timeout.sh"
  cp "$repo_root/scripts/ci/gradle-maven-retry.sh" "$case_dir/scripts/ci/gradle-maven-retry.sh"
  cp "$repo_root/scripts/ci/capture-emulator-diagnostics.sh" "$case_dir/scripts/ci/capture-emulator-diagnostics.sh"

  cat > "$case_dir/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail
case "$*" in
  "start-server")
    if [[ -e "${GRADLE_MARKER:?}" && "${ADB_HANG_COMMAND:?}" == "start-server" ]]; then
      exec python3 -c 'import signal,time; signal.signal(signal.SIGTERM, signal.SIG_IGN); time.sleep(30)'
    fi
    exit 0
    ;;
  "wait-for-device")
    if [[ -e "${GRADLE_MARKER:?}" && "${ADB_HANG_COMMAND:?}" == "wait-for-device" ]]; then
      exec python3 -c 'import signal,time; signal.signal(signal.SIGTERM, signal.SIG_IGN); time.sleep(30)'
    fi
    exit 0
    ;;
  "devices -l") printf 'List of devices attached\nemulator-5554 device product:ci\n' ;;
  "get-state") echo "device" ;;
  "shell getprop sys.boot_completed") echo "1" ;;
  "shell getprop ro.build.version.sdk") echo "24" ;;
  "logcat -c"|"logcat -b all -c") exit 0 ;;
  "version") echo "Android Debug Bridge test stub" ;;
  "logcat -d -t 5000"|"shell dumpsys activity"|"shell ps"|"shell dumpsys activity services"|"shell dumpsys audio") exit 0 ;;
  *) exit 0 ;;
esac
ADB
  chmod +x "$case_dir/bin/adb"

  cat > "$case_dir/bin/gradle" <<'GRADLE'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "${GRADLE_CALLS:?}"
if [[ "$*" == *":app:connectedStandaloneDebugAndroidTest"* ]]; then
  touch "${GRADLE_MARKER:?}"
  echo "BUILD SUCCESSFUL"
  exit 0
fi
echo "Unexpected Gradle task: $*" >&2
exit 99
GRADLE
  chmod +x "$case_dir/bin/gradle"

  started=$SECONDS
  status=0
  if (
    cd "$case_dir"
    PATH="$case_dir/bin:$PATH" \
      GRADLE_COMMAND=gradle \
      GRADLE_COMMAND_TIMEOUT_SECONDS=5 \
      GRADLE_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1 \
      GRADLE_MARKER="$case_dir/gradle-completed" \
      GRADLE_CALLS="$case_dir/gradle-calls.log" \
      ADB_HANG_COMMAND="$hanging_command" \
      ADB_PREFLIGHT_TIMEOUT_SECONDS=1 \
      ADB_START_SERVER_TIMEOUT_SECONDS=1 \
      ADB_WAIT_FOR_DEVICE_TIMEOUT_SECONDS=1 \
      ADB_BOOT_WAIT_TIMEOUT_SECONDS=1 \
      ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1 \
      PROCESS_DEATH_SUITE_TIMEOUT_SECONDS=5 \
      bash scripts/ci/run-emulator-tests.sh > "$case_dir/output.log" 2>&1
  ); then
    status=0
  else
    status=$?
  fi
  elapsed=$((SECONDS - started))

  [[ "$status" -eq 124 || "$status" -eq 137 ]] || {
    cat "$case_dir/output.log" >&2
    echo "FAIL: expected bounded timeout status 124 or 137 for post-test $hanging_command, received $status." >&2
    exit 1
  }
  [[ "$elapsed" -lt 10 ]] || {
    cat "$case_dir/output.log" >&2
    echo "FAIL: post-test $hanging_command recovery exceeded the hard bound (${elapsed}s)." >&2
    exit 1
  }
  grep -Fq "BUILD SUCCESSFUL" "$case_dir/output.log"
  grep -Eq "exit status (124|137)" "$case_dir/output.log"
  grep -Fq "instrumentation-state exit_status=0" "$case_dir/app/build/reports/emulator/standalone/diagnostics-summary.txt"
  grep -Fq "process-inventory exit_status=0" "$case_dir/app/build/reports/emulator/standalone/diagnostics-summary.txt"
  [[ "$(wc -l < "$case_dir/gradle-calls.log" | tr -d ' ')" == "1" ]] || {
    cat "$case_dir/gradle-calls.log" >&2
    echo "FAIL: the harness continued to another instrumentation phase after ADB recovery failed." >&2
    exit 1
  }
  echo "Post-test ADB $hanging_command hard timeout passed in ${elapsed}s."
done
echo "Post-instrumentation ADB recovery hard-bound tests passed."
