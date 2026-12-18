#!/usr/bin/env bash
run_bounded_timeout() {
  if [[ "$#" -lt 2 ]]; then
    echo "run_bounded_timeout requires a positive duration and a command." >&2
    return 2
  fi
  local duration_seconds="$1"
  shift
  local kill_after_seconds="${ADB_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-5}"
  local timeout_command="${TIMEOUT_COMMAND:-timeout}"
  if [[ ! "$duration_seconds" =~ ^[1-9][0-9]*$ ]]; then
    echo "Invalid bounded command timeout: $duration_seconds" >&2
    return 2
  fi
  if [[ ! "$kill_after_seconds" =~ ^[1-9][0-9]*$ ]]; then
    echo "Invalid ADB command KILL-after grace period: $kill_after_seconds" >&2
    return 2
  fi
  if ! command -v "$timeout_command" >/dev/null 2>&1; then
    if [[ "$timeout_command" == "timeout" ]] && command -v gtimeout >/dev/null 2>&1; then
      timeout_command="gtimeout"
    else
      echo "A GNU-compatible timeout command is required to bound emulator commands." >&2
      return 127
    fi
  fi
  "$timeout_command" --signal=TERM --kill-after="${kill_after_seconds}s" "${duration_seconds}s" "$@"
}
