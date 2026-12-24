#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

for scenario in success command-failure hung-command; do
  case_dir="$tmp/$scenario"
  mkdir -p "$case_dir/bin" "$case_dir/reports"
  cat > "$case_dir/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\\n' "$*" >> "${ADB_CALLS:?}"
case "$*" in
  "version") echo "Android Debug Bridge test stub" ;;
  "devices -l") printf 'List of devices attached\\nemulator-5554 device product:ci\\n' ;;
  "shell getprop sys.boot_completed") echo "1" ;;
  "shell dumpsys activity")
    if [[ "${DIAG_SCENARIO:?}" == "command-failure" ]]; then
      echo "instrumentation query unavailable"
      exit 42
    fi
    echo "INSTRUMENTATION_STATE"
    ;;
  "shell pm list instrumentation") echo "instrumentation:com.mojtaba.simcallrecorder.test/androidx.test.runner.AndroidJUnitRunner" ;;
  "shell pm list packages -3") echo "package:com.mojtaba.simcallrecorder" ;;
  "shell dumpsys package installer") echo "PACKAGE_INSTALLER_STATE" ;;
  "shell dumpsys package com.mojtaba.simcallrecorder") echo "APP_PACKAGE_STATE" ;;
  "shell dumpsys package com.mojtaba.simcallrecorder.test") echo "TEST_PACKAGE_STATE" ;;
  "shell ps")
    if [[ "${DIAG_SCENARIO:?}" == "hung-command" ]]; then
      exec python3 -c 'import signal,time; signal.signal(signal.SIGTERM, signal.SIG_IGN); time.sleep(30)'
    fi
    echo "PID NAME"
    ;;
  "shell dumpsys activity processes") echo "ACTIVITY_PROCESS_STATE" ;;
  "shell dumpsys activity services") echo "ACTIVITY_SERVICE_STATE" ;;
  "shell dumpsys audio") echo "AUDIO_STATE" ;;
  "logcat -d -t 10000") echo "LOGCAT_TAIL" ;;
  *) echo "unexpected adb command: $*" >&2; exit 99 ;;
esac
ADB
  chmod +x "$case_dir/bin/adb"

  started=$SECONDS
  (
    cd "$repo_root"
    PATH="$case_dir/bin:$PATH" \\
      ADB_CALLS="$case_dir/adb-calls.log" \\
      DIAG_SCENARIO="$scenario" \\
      ADB_DIAGNOSTIC_TIMEOUT_SECONDS=1 \\
      ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1 \\
      bash scripts/ci/capture-emulator-diagnostics.sh "$case_dir/reports"
  ) > "$case_dir/output.log" 2>&1
  elapsed=$((SECONDS - started))

  [[ -s "$case_dir/reports/diagnostics-summary.txt" ]]
  for diagnostic in instrumentation-state installed-instrumentations third-party-packages package-installer-state app-package-state test-package-state process-inventory logcat-tail; do
    grep -Fq "$diagnostic" "$case_dir/reports/diagnostics-summary.txt"
  done
  grep -Fq "shell pm list packages -3" "$case_dir/adb-calls.log"
  grep -Fq "shell dumpsys package installer" "$case_dir/adb-calls.log"
  grep -Fq "shell dumpsys package com.mojtaba.simcallrecorder.test" "$case_dir/adb-calls.log"

  case "$scenario" in
    success)
      grep -Fq "instrumentation-state exit_status=0" "$case_dir/reports/diagnostics-summary.txt"
      grep -Fq "INSTRUMENTATION_STATE" "$case_dir/reports/instrumentation-state.txt"
      grep -Fq "PACKAGE_INSTALLER_STATE" "$case_dir/reports/package-installer-state.txt"
      grep -Fq "TEST_PACKAGE_STATE" "$case_dir/reports/test-package-state.txt"
      ;;
    command-failure)
      grep -Fq "instrumentation-state exit_status=42" "$case_dir/reports/diagnostics-summary.txt"
      grep -Fq "instrumentation query unavailable" "$case_dir/reports/instrumentation-state.txt"
      ;;
    hung-command)
      grep -Eq "process-inventory exit_status=(124|137)" "$case_dir/reports/diagnostics-summary.txt"
      [[ "$elapsed" -lt 10 ]] || {
        cat "$case_dir/reports/diagnostics-summary.txt" >&2
        echo "FAIL: hung diagnostic command exceeded its hard bound (${elapsed}s)." >&2
        exit 1
      }
      ;;
  esac
  echo "Emulator diagnostics scenario $scenario passed."
done

echo "Emulator diagnostic capture tests passed."
