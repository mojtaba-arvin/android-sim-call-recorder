#!/usr/bin/env bash
set -euo pipefail
source "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/bounded-timeout.sh"

clear_logcat_buffers() {
  local timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
  run_bounded_timeout "$timeout_seconds" adb logcat -c || run_bounded_timeout "$timeout_seconds" adb logcat -b all -c
}

clear_logcat_fail_closed() {
  local adb_timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
  local start_timeout_seconds="${ADB_START_SERVER_TIMEOUT_SECONDS:-30}"
  local wait_timeout_seconds="${ADB_WAIT_FOR_DEVICE_TIMEOUT_SECONDS:-120}"
  local device_inventory
  local adb_status
  for value in "$adb_timeout_seconds" "$start_timeout_seconds" "$wait_timeout_seconds"; do
    if [[ ! "$value" =~ ^[1-9][0-9]*$ ]]; then
      echo "Invalid ADB timeout; expected positive integer seconds." >&2
      return 2
    fi
  done
  if clear_logcat_buffers; then return 0; fi
  echo "Logcat clear failed; restarting the ADB server once before refusing instrumentation." >&2
  run_bounded_timeout 15 adb kill-server || true
  if run_bounded_timeout "$start_timeout_seconds" adb start-server; then :; else
    adb_status=$?
    echo "ADB server did not restart within ${start_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >&2
    return "$adb_status"
  fi
  if run_bounded_timeout "$wait_timeout_seconds" adb wait-for-device; then :; else
    adb_status=$?
    echo "Emulator did not reconnect within ${wait_timeout_seconds}s (+${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}s hard-kill grace; exit status $adb_status)." >&2
    return "$adb_status"
  fi
  if run_bounded_timeout "$adb_timeout_seconds" adb get-state >/dev/null 2>&1; then :; else
    adb_status=$?
    echo "ADB default target did not return to device state within ${adb_timeout_seconds}s (exit status $adb_status)." >&2
    return "$adb_status"
  fi
  if device_inventory="$(run_bounded_timeout "$adb_timeout_seconds" adb devices -l)"; then :; else
    adb_status=$?
    echo "ADB device inventory did not respond within ${adb_timeout_seconds}s (exit status $adb_status)." >&2
    return "$adb_status"
  fi
  if ! awk 'NR > 1 && $1 ~ /^emulator-/ && $2 == "device" { count++ } END { exit (count == 1 ? 0 : 1) }' <<< "$device_inventory"; then
    echo "Expected exactly one online emulator after the ADB server restart." >&2
    return 1
  fi
  for attempt in 1 2 3; do
    if clear_logcat_buffers; then
      echo "Logcat buffers cleared after the one-time ADB server restart (attempt $attempt)." >&2
      return 0
    fi
    if [[ "$attempt" -lt 3 ]]; then
      echo "Logcat clear still unavailable after ADB restart (attempt $attempt/3); waiting 2 seconds." >&2
      sleep 2
    fi
  done
  echo "Unable to clear logcat after the bounded ADB server restart and retries; refusing to continue." >&2
  return 1
}
