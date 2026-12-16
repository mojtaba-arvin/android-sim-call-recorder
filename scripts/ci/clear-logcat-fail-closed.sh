#!/usr/bin/env bash
set -euo pipefail

# Clear the logcat buffers only after the caller has established emulator readiness.
# ADB/logd can transiently reject a clear immediately after boot or an ADB restart.
# Restart the ADB server once, then use a bounded retry window; fail closed if the
# diagnostic boundary still cannot be established.
clear_logcat_buffers() {
  local timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
  timeout "$timeout_seconds" adb logcat -c || timeout "$timeout_seconds" adb logcat -b all -c
}

clear_logcat_fail_closed() {
  local adb_timeout_seconds="${ADB_PREFLIGHT_TIMEOUT_SECONDS:-10}"
  local device_inventory

  if [[ ! "$adb_timeout_seconds" =~ ^[1-9][0-9]*$ ]]; then
    echo "Invalid ADB preflight timeout; expected a positive integer number of seconds." >&2
    return 2
  fi

  if clear_logcat_buffers; then
    return 0
  fi

  echo "Logcat clear failed; restarting the ADB server once before refusing instrumentation." >&2
  timeout 15 adb kill-server || true
  if ! timeout 30 adb start-server; then
    echo "ADB server did not restart after logcat clear failure." >&2
    return 1
  fi
  if ! timeout 120 adb wait-for-device; then
    echo "Emulator did not reconnect after the ADB server restart." >&2
    return 1
  fi
  if ! timeout "$adb_timeout_seconds" adb get-state >/dev/null 2>&1; then
    echo "ADB default target did not return to device state within ${adb_timeout_seconds}s after restart." >&2
    return 1
  fi
  if ! device_inventory="$(timeout "$adb_timeout_seconds" adb devices -l)"; then
    echo "ADB device inventory did not respond within ${adb_timeout_seconds}s after restart." >&2
    return 1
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
