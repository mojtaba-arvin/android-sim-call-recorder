#!/usr/bin/env bash
set -uo pipefail

output_dir="\${1:-app/build/reports/emulator}"
command_timeout="\${ADB_DIAGNOSTIC_TIMEOUT_SECONDS:-10}"
kill_after="\${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}"

if [[ ! "$command_timeout" =~ ^[1-9][0-9]*$ ]]; then
  echo "Invalid emulator diagnostic timeout; expected positive integer seconds." >&2
  exit 2
fi
if [[ ! "$kill_after" =~ ^[1-9][0-9]*$ ]]; then
  echo "Invalid ADB command KILL-after grace period; expected positive integer seconds." >&2
  exit 2
fi

source scripts/ci/bounded-timeout.sh
mkdir -p "$output_dir"
summary="$output_dir/diagnostics-summary.txt"
: > "$summary"

capture_adb() {
  local name="$1"
  shift
  local status
  if run_bounded_timeout "$command_timeout" adb "$@" > "$output_dir/$name.txt" 2>&1; then
    status=0
  else
    status=$?
  fi
  printf '%s exit_status=%s timeout_seconds=%s kill_after_seconds=%s\n' \
    "$name" "$status" "$command_timeout" "$kill_after" >> "$summary"
}

capture_adb adb-version version
capture_adb device-inventory devices -l
capture_adb boot-properties shell getprop sys.boot_completed
capture_adb instrumentation-state shell dumpsys activity
capture_adb installed-instrumentations shell pm list instrumentation
# UTP can stall before AndroidJUnitRunner starts. Capture package-install state
# independently so an absent test package can be distinguished from a test
# process deadlock or an instrumentation cleanup that ran after test execution.
capture_adb third-party-packages shell pm list packages -3
capture_adb package-installer-state shell dumpsys package installer
capture_adb app-package-state shell dumpsys package com.mojtaba.simcallrecorder
capture_adb test-package-state shell dumpsys package com.mojtaba.simcallrecorder.test
capture_adb process-inventory shell ps
capture_adb activity-processes shell dumpsys activity processes
capture_adb activity-services shell dumpsys activity services
capture_adb audio-state shell dumpsys audio
capture_adb logcat-tail logcat -d -t 10000

cat "$summary"
