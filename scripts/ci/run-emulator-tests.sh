#!/usr/bin/env bash
set -uo pipefail
source scripts/ci/bounded-timeout.sh
mkdir -p app/build/reports/emulator
test_log="app/build/reports/emulator/connected-tests.log"
ghif_test_log="app/build/reports/emulator/ghif-local-connected-tests.log"
adb_timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
adb_start_server_timeout_seconds="${ADB_START_SERVER_TIMEOUT_SECONDS:-30}"
adb_wait_for_device_timeout_seconds="${ADB_WAIT_FOR_DEVICE_TIMEOUT_SECONDS:-120}"
adb_boot_wait_timeout_seconds="${ADB_BOOT_WAIT_TIMEOUT_SECONDS:-120}"
process_death_timeout_seconds="${PROCESS_DEATH_SUITE_TIMEOUT_SECONDS:-600}"
run_marker=""
if [[ -n "${GITHUB_RUN_ID:-}" ]]; then
  run_marker="app/build/reports/emulator/connected-suite-complete-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT:-1}"
  if [[ -f "$run_marker" ]]; then
    echo "Connected emulator suite already completed for this workflow attempt; skipping duplicate runner invocation."
    exit 0
  fi
fi
for value in "$adb_timeout_seconds" "$adb_start_server_timeout_seconds" "$adb_wait_for_device_timeout_seconds" "$adb_boot_wait_timeout_seconds" "$process_death_timeout_seconds"; do
  if [[ ! "$value" =~ ^[1-9][0-9]*$ ]]; then
    echo "Invalid emulator timeout; expected positive integer seconds." >&2
    exit 2
  fi
done
if [[ ! "${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}" =~ ^[1-9][0-9]*$ ]]; then
  echo "Invalid ADB command KILL-after grace period; expected positive integer seconds." >&2
  exit 2
fi
adb_diagnostics() {
  echo "==> ADB diagnostics"
  run_bounded_timeout 5 adb version || true
  run_bounded_timeout 5 adb devices -l || true
  run_bounded_timeout 5 pgrep -af 'adb|emulator' || true
}
recover_adb_after_instrumentation() {
  local suite="$1"
  local adb_status
  echo "==> Re-establishing ADB after $suite connected instrumentation tests" >> "$test_log"
  if run_bounded_timeout "$adb_start_server_timeout_seconds" adb start-server >> "$test_log" 2>&1; then :; else
    adb_status=$?
    echo "ADB server could not be restarted after $suite instrumentation tests within ${adb_start_server_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    return "$adb_status"
  fi
  if run_bounded_timeout "$adb_wait_for_device_timeout_seconds" adb wait-for-device >> "$test_log" 2>&1; then :; else
    adb_status=$?
    echo "Emulator did not reconnect after $suite instrumentation tests within ${adb_wait_for_device_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    return "$adb_status"
  fi
  return 0
}
echo "==> Starting and verifying the ADB server"
if run_bounded_timeout "$adb_start_server_timeout_seconds" adb start-server; then :; else
  adb_status=$?
  echo "ADB server could not start within ${adb_start_server_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status); refusing to run instrumentation." >&2
  adb_diagnostics
  exit "$adb_status"
fi
echo "==> Waiting for the emulator device"
if run_bounded_timeout "$adb_wait_for_device_timeout_seconds" adb wait-for-device; then :; else
  adb_status=$?
  echo "Emulator did not become available through ADB within ${adb_wait_for_device_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
echo "==> Verifying exactly one connected emulator"
if device_inventory="$(run_bounded_timeout "$adb_timeout_seconds" adb devices -l)"; then :; else
  adb_status=$?
  echo "ADB device inventory did not respond within ${adb_timeout_seconds}s (exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
if ! awk 'NR > 1 && $1 ~ /^emulator-/ && $2 == "device" { count++ } END { exit (count == 1 ? 0 : 1) }' <<< "$device_inventory"; then
  echo "Expected exactly one online emulator in ADB; refusing to run instrumentation." >&2
  adb_diagnostics
  exit 1
fi
if run_bounded_timeout "$adb_timeout_seconds" adb get-state >/dev/null 2>&1; then :; else
  adb_status=$?
  echo "ADB default target did not enter device state within ${adb_timeout_seconds}s (exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
echo "==> Waiting up to ${adb_boot_wait_timeout_seconds}s for Android boot completion"
if boot_completed="$(run_bounded_timeout "$adb_boot_wait_timeout_seconds" bash -c '
  while true; do
    value="$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r" || true)"
    if [[ "$value" == "1" ]]; then printf "1"; exit 0; fi
    sleep 2
  done
')"; then :; else
  adb_status=$?
  echo "Emulator did not report sys.boot_completed=1 within ${adb_boot_wait_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
if [[ "$boot_completed" != "1" ]]; then
  echo "Emulator connected but Android did not report sys.boot_completed=1." >&2
  adb_diagnostics
  exit 1
fi
if api_level="$(run_bounded_timeout "$adb_timeout_seconds" adb shell getprop ro.build.version.sdk | tr -d '\r')"; then :; else
  adb_status=$?
  echo "Unable to read the emulator API level within ${adb_timeout_seconds}s (exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
echo "==> Emulator ready: API $api_level"
source scripts/ci/clear-logcat-fail-closed.sh
echo "==> Establishing logcat diagnostic boundary"
if clear_logcat_fail_closed; then
  :
else
  adb_status=$?
  echo "Unable to establish a clean logcat boundary after emulator readiness; refusing to run instrumentation (exit status $adb_status)." >&2
  adb_diagnostics
  exit "$adb_status"
fi
echo "==> Logcat diagnostic boundary established"
source scripts/ci/gradle-maven-retry.sh
echo "==> Starting Gradle connected instrumentation (timeout ${GRADLE_COMMAND_TIMEOUT_SECONDS:-1200}s)"
if run_gradle_with_maven_rate_limit_retry "$test_log" :app:connectedStandaloneDebugAndroidTest; then test_exit_code=0; else test_exit_code=$?; fi
echo "==> Gradle connected instrumentation exited with status $test_exit_code"
if [[ "$test_exit_code" -eq 0 ]]; then
  if recover_adb_after_instrumentation "standalone"; then :; else test_exit_code=$?; fi
fi
if [[ "$test_exit_code" -eq 0 ]]; then
  echo "==> Starting Ghif Local connected instrumentation"
  if run_gradle_with_maven_rate_limit_retry "$ghif_test_log" :app:connectedGhifLocalDebugAndroidTest; then test_exit_code=0; else test_exit_code=$?; fi
fi
if [[ "$test_exit_code" -eq 0 ]]; then
  if recover_adb_after_instrumentation "Ghif Local"; then :; else test_exit_code=$?; fi
fi
if [[ "$test_exit_code" -eq 0 ]]; then
  apk="app/build/outputs/apk/standalone/debug/app-standalone-debug.apk"
  if [[ ! -s "$apk" ]]; then
    echo "Debug APK is missing after connected instrumentation tests." >> "$test_log"
    test_exit_code=1
  elif install_output="$(run_bounded_timeout 60 adb install --no-streaming -r "$apk" 2>&1)"; then
    printf '%s\n' "$install_output" >> "$test_log"
    if run_bounded_timeout 10 adb shell pm path com.mojtaba.simcallrecorder >/dev/null 2>&1; then
      if run_bounded_timeout "$process_death_timeout_seconds" bash -x scripts/run-process-death-emulator-tests.sh >> "$test_log" 2>&1; then
        test_exit_code=0
      else
        test_exit_code=$?
        echo "Process-death emulator suite failed or exceeded ${process_death_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $test_exit_code)." >> "$test_log"
      fi
    else
      adb_status=$?
      echo "Debug APK installation did not produce the expected application package (exit status $adb_status)." >> "$test_log"
      test_exit_code="$adb_status"
    fi
  else
    adb_status=$?
    printf '%s\n' "$install_output" >> "$test_log"
    echo "Unable to reinstall the debug APK before process-death tests (exit status $adb_status)." >> "$test_log"
    test_exit_code="$adb_status"
  fi
fi
cat "$test_log"
if [[ -f "$ghif_test_log" ]]; then cat "$ghif_test_log"; fi
if [[ "$test_exit_code" -eq 0 && -n "$run_marker" ]]; then touch "$run_marker"; fi
run_bounded_timeout 10 adb logcat -d -t 5000 > app/build/reports/emulator/logcat.txt || true
run_bounded_timeout 10 adb shell dumpsys activity services > app/build/reports/emulator/services.txt || true
run_bounded_timeout 10 adb shell dumpsys audio > app/build/reports/emulator/audio.txt || true
exit "$test_exit_code"
