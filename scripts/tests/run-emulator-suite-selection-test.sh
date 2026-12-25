#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

mkdir -p "$tmp/bin" "$tmp/scripts/ci"
for file in run-emulator-tests.sh bounded-timeout.sh clear-logcat-fail-closed.sh gradle-maven-retry.sh capture-emulator-diagnostics.sh; do
  cp "$repo_root/scripts/ci/$file" "$tmp/scripts/ci/$file"
done

cat > "$tmp/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "${ADB_CALLS:?}"
case "$*" in
  "start-server"|"wait-for-device"|"logcat -c"|"logcat -b all -c") exit 0 ;;
  "devices -l") printf 'List of devices attached\nemulator-5554 device product:ci\n' ;;
  "get-state") echo "device" ;;
  "shell getprop sys.boot_completed") echo "1" ;;
  "shell getprop ro.build.version.sdk") echo "24" ;;
  "version") echo "Android Debug Bridge test stub" ;;
  *) exit 0 ;;
esac
ADB
chmod +x "$tmp/bin/adb"

cat > "$tmp/bin/gradle" <<'GRADLE'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "${GRADLE_CALLS:?}"
echo "BUILD SUCCESSFUL"
GRADLE
chmod +x "$tmp/bin/gradle"

(
  cd "$tmp"
  PATH="$tmp/bin:$PATH" \
    ADB_CALLS="$tmp/adb-calls.log" \
    GRADLE_CALLS="$tmp/gradle-calls.log" \
    GRADLE_COMMAND=gradle \
    GRADLE_COMMAND_TIMEOUT_SECONDS=5 \
    ADB_PREFLIGHT_TIMEOUT_SECONDS=5 \
    ADB_START_SERVER_TIMEOUT_SECONDS=5 \
    ADB_WAIT_FOR_DEVICE_TIMEOUT_SECONDS=5 \
    ADB_BOOT_WAIT_TIMEOUT_SECONDS=5 \
    ADB_DIAGNOSTIC_TIMEOUT_SECONDS=5 \
    ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1 \
    PROCESS_DEATH_SUITE_TIMEOUT_SECONDS=5 \
    EMULATOR_TEST_SUITE=ghif-local \
    GITHUB_RUN_ID=123 \
    GITHUB_RUN_ATTEMPT=1 \
    bash scripts/ci/run-emulator-tests.sh > "$tmp/output.log" 2>&1
)

grep -Fq ':app:connectedGhifLocalDebugAndroidTest' "$tmp/gradle-calls.log"
if grep -Fq ':app:connectedStandaloneDebugAndroidTest' "$tmp/gradle-calls.log"; then
  echo "FAIL: Ghif Local suite also invoked Standalone instrumentation." >&2
  cat "$tmp/gradle-calls.log" >&2
  exit 1
fi
if grep -Fq 'install ' "$tmp/adb-calls.log"; then
  echo "FAIL: Ghif Local suite ran Standalone APK installation/process-death steps." >&2
  cat "$tmp/adb-calls.log" >&2
  exit 1
fi
[[ -s "$tmp/app/build/reports/emulator/ghif-local/connected-tests.log" ]]
[[ -s "$tmp/app/build/reports/emulator/ghif-local/diagnostics-summary.txt" ]]
[[ -f "$tmp/app/build/reports/emulator/ghif-local/connected-suite-complete-123-1" ]]
[[ ! -e "$tmp/app/build/reports/emulator/standalone/connected-suite-complete-123-1" ]]

echo "Ghif Local emulator suite selection and suite-scoped diagnostics passed."
