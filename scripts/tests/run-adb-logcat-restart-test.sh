#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bin"

cat > "$tmp/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail
case "$*" in
  "logcat -c"|"logcat -b all -c")
    attempts_file="${ADB_LOGCAT_ATTEMPTS:?}"
    attempts=0
    [[ -f "$attempts_file" ]] && attempts="$(cat "$attempts_file")"
    attempts=$((attempts + 1))
    printf '%s' "$attempts" > "$attempts_file"
    [[ -e "${ADB_RESTARTED:?}" && "$attempts" -ge 5 ]] && exit 0
    exit 23
    ;;
  "kill-server") touch "$ADB_RESTARTED" ;;
  "start-server"|"wait-for-device") exit 0 ;;
  "get-state") echo "device" ;;
  "devices -l") printf 'List of devices attached\nemulator-5554 device product:ci\n' ;;
  *) exit 0 ;;
esac
ADB
chmod +x "$tmp/bin/adb"

(
  cd "$tmp"
  PATH="$tmp/bin:$PATH" ADB_RESTARTED="$tmp/adb-restarted" ADB_LOGCAT_ATTEMPTS="$tmp/adb-logcat-attempts" \
    bash -c 'source "'"$repo_root"'/scripts/ci/clear-logcat-fail-closed.sh"; clear_logcat_fail_closed'
)

[[ -e "$tmp/adb-restarted" ]] || {
  echo "FAIL: helper did not restart the ADB server after logcat clear failure." >&2
  exit 1
}
[[ "$(cat "$tmp/adb-logcat-attempts")" -ge 5 ]] || {
  echo "FAIL: helper did not retry logcat clearing after the ADB restart." >&2
  exit 1
}

# ADB state and device-list probes after the restart must be bounded. A stalled
# daemon must fail closed instead of holding the emulator job until its timeout.
for hanging_probe in "get-state" "devices -l"; do
  cat > "$tmp/bin/adb" <<'ADB'
#!/usr/bin/env bash
set -euo pipefail
case "$*" in
  "logcat -c"|"logcat -b all -c") exit 23 ;;
  "kill-server"|"start-server"|"wait-for-device") exit 0 ;;
  "get-state")
    [[ "${ADB_HANG_PROBE:?}" == "get-state" ]] && sleep 10
    echo "device"
    ;;
  "devices -l")
    [[ "${ADB_HANG_PROBE:?}" == "devices -l" ]] && sleep 10
    printf 'List of devices attached\nemulator-5554 device product:ci\n'
    ;;
  *) exit 0 ;;
esac
ADB
  chmod +x "$tmp/bin/adb"
  output="$tmp/adb-timeout-$(
    [[ "$hanging_probe" == "get-state" ]] && echo state || echo devices
  ).log"
  if (
    cd "$tmp"
    PATH="$tmp/bin:$PATH" ADB_PREFLIGHT_TIMEOUT_SECONDS=1 ADB_HANG_PROBE="$hanging_probe" \
      bash -c 'source "'"$repo_root"'/scripts/ci/clear-logcat-fail-closed.sh"; clear_logcat_fail_closed'
  ) > "$output" 2>&1; then
    echo "FAIL: stalled ADB $hanging_probe probe unexpectedly passed." >&2
    exit 1
  fi
  case "$hanging_probe" in
    get-state)
      grep -Fq "ADB default target did not return to device state within 1s" "$output"
      ;;
    "devices -l")
      grep -Fq "ADB device inventory did not respond within 1s" "$output"
      ;;
  esac
done

echo "ADB restart, logcat clear recovery, and bounded probe tests passed."
