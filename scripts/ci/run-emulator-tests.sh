#!/usr/bin/env bash
set -uo pipefail

mkdir -p app/build/reports/emulator
test_log="app/build/reports/emulator/connected-tests.log"
ghif_test_log="app/build/reports/emulator/ghif-local-connected-tests.log"
adb_timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
run_marker=""
if [[ -n "${GITHUB_RUN_ID:-}" ]]; then
  run_marker="app/build/reports/emulator/connected-suite-complete-${GITHUB_RUN_ID}-${GITHUB_RUN_ATTEMPT:-1}"
  if [[ -f "$run_marker" ]]; then
    echo "Connected emulator suite already completed for this workflow attempt; skipping duplicate runner invocation."
    exit 0
  fi
fi

if [[ ! "$adb_timeout_seconds" =~ ^[1-9][0-9]*$ ]]; then
  echo "Invalid ADB preflight timeout; expected a positive integer number of seconds." >&2
  exit 2
fi

adb_diagnostics() {
  echo "==> ADB diagnostics"
  timeout 5 adb version || true
  timeout 5 adb devices -l || true
  timeout 5 pgrep -af 'adb|emulator' || true
}

echo "==> Starting and verifying the ADB server"
if ! timeout 30 adb start-server; then
  echo "ADB server could not start within 30 seconds; refusing to run instrumentation without a device." >&2
  adb_diagnostics
  exit 1
fi

echo "==> Waiting for the emulator device"
if ! timeout 120 adb wait-for-device; then
  echo "Emulator did not become available through ADB within 120 seconds." >&2
  adb_diagnostics
  exit 1
fi

echo "==> Verifying exactly one connected emulator"
if ! device_inventory="$(timeout "$adb_timeout_seconds" adb devices -l)"; then
  echo "ADB device inventory did not respond within ${adb_timeout_seconds}s." >&2
  adb_diagnostics
  exit 1
fi
if ! awk 'NR > 1 && $1 ~ /^emulator-/ && $2 == "device" { count++ } END { exit (count == 1 ? 0 : 1) }' <<< "$device_inventory"; then
  echo "Expected exactly one online emulator in ADB; refusing to run instrumentation." >&2
  adb_diagnostics
  exit 1
fi
if ! timeout "$adb_timeout_seconds" adb get-state >/dev/null 2>&1; then
  echo "ADB default target did not enter device state within ${adb_timeout_seconds}s." >&2
  adb_diagnostics
  exit 1
fi

boot_completed=""
for attempt in $(seq 1 60); do
  boot_completed="$(timeout 5 adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r' || true)"
  if [[ "$boot_completed" == "1" ]]; then
    break
  fi
  sleep 2
done
if [[ "$boot_completed" != "1" ]]; then
  echo "Emulator connected but Android did not report sys.boot_completed=1 within 120 seconds." >&2
  adb_diagnostics
  exit 1
fi

if ! api_level="$(timeout "$adb_timeout_seconds" adb shell getprop ro.build.version.sdk | tr -d '\r')"; then
  echo "Unable to read the emulator API level within ${adb_timeout_seconds}s." >&2
  adb_diagnostics
  exit 1
fi
echo "==> Emulator ready: API $api_level"

source scripts/ci/clear-logcat-fail-closed.sh
echo "==> Establishing logcat diagnostic boundary"
if ! clear_logcat_fail_closed; then
  echo "Unable to establish a clean logcat boundary after emulator readiness; refusing to run instrumentation with ambiguous diagnostics." >&2
  adb_diagnostics
  exit 1
fi
echo "==> Logcat diagnostic boundary established"

# The connected instrumentation task may uninstall the target APK on completion.
# Retry only transient dependency-resolution failures; do not force-refresh cached plugin metadata.
source scripts/ci/gradle-maven-retry.sh
echo "==> Starting Gradle connected instrumentation (timeout ${GRADLE_COMMAND_TIMEOUT_SECONDS:-1200}s)"
if run_gradle_with_maven_rate_limit_retry "$test_log" :app:connectedStandaloneDebugAndroidTest; then
  test_exit_code=0
else
  test_exit_code=$?
fi
echo "==> Gradle connected instrumentation exited with status $test_exit_code"

if [[ "$test_exit_code" -eq 0 ]]; then
  echo "==> Re-establishing ADB after connected instrumentation tests" >> "$test_log"
  if ! timeout 30 adb start-server >> "$test_log" 2>&1; then
    echo "ADB server could not be restarted after instrumentation tests." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    test_exit_code=1
  elif ! timeout 120 adb wait-for-device >> "$test_log" 2>&1; then
    echo "Emulator did not reconnect through ADB after instrumentation tests." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    test_exit_code=1
  fi
fi

if [[ "$test_exit_code" -eq 0 ]]; then
  echo "==> Starting Ghif Local connected instrumentation"
  if run_gradle_with_maven_rate_limit_retry "$ghif_test_log" :app:connectedGhifLocalDebugAndroidTest; then
    test_exit_code=0
  else
    test_exit_code=$?
  fi
fi

if [[ "$test_exit_code" -eq 0 ]]; then
  echo "==> Re-establishing ADB after Ghif Local instrumentation tests"
  if ! timeout 30 adb start-server; then
    echo "ADB server could not be restarted after Ghif Local instrumentation tests." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    test_exit_code=1
  elif ! timeout 120 adb wait-for-device; then
    echo "Emulator did not reconnect through ADB after Ghif Local instrumentation tests." >> "$test_log"
    adb_diagnostics >> "$test_log" 2>&1
    test_exit_code=1
  fi
fi

if [[ "$test_exit_code" -eq 0 ]]; then
  apk="app/build/outputs/apk/standalone/debug/app-standalone-debug.apk"
  if [[ ! -s "$apk" ]]; then
    echo "Debug APK is missing after connected instrumentation tests." >> "$test_log"
    test_exit_code=1
  elif ! install_output="$(timeout 60 adb install --no-streaming -r "$apk" 2>&1)"; then
    printf '%s\n' "$install_output" >> "$test_log"
    echo "Unable to reinstall the debug APK before process-death tests." >> "$test_log"
    test_exit_code=1
  else
    printf '%s\n' "$install_output" >> "$test_log"
    if ! timeout 10 adb shell pm path com.mojtaba.simcallrecorder >/dev/null 2>&1; then
      echo "Debug APK installation did not produce the expected application package." >> "$test_log"
      test_exit_code=1
    elif bash -x scripts/run-process-death-emulator-tests.sh >> "$test_log" 2>&1; then
      test_exit_code=0
    else
      test_exit_code=$?
    fi
  fi
fi

cat "$test_log"
if [[ -f "$ghif_test_log" ]]; then cat "$ghif_test_log"; fi
if [[ "$test_exit_code" -eq 0 && -n "$run_marker" ]]; then
  touch "$run_marker"
fi
timeout 10 adb logcat -d -t 5000 > app/build/reports/emulator/logcat.txt || true
timeout 10 adb shell dumpsys activity services > app/build/reports/emulator/services.txt || true
timeout 10 adb shell dumpsys audio > app/build/reports/emulator/audio.txt || true
exit "$test_exit_code"
