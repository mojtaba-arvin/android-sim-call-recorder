#!/usr/bin/env bash

# Retry Gradle only when a failed invocation indicates transient Maven Central
# or plugin/dependency resolution trouble. Never force-refresh all cached metadata:
# doing so can turn one Maven 429 into a new plugin-marker resolution failure.
#
# Stream each attempt into both the durable CI artifact log and the Actions log.
# A bounded invocation timeout ensures a stalled Gradle/UTP process leaves useful
# diagnostics before the enclosing emulator job reaches its own timeout.
run_gradle_with_maven_rate_limit_retry() {
  local log_file="$1"
  shift
  local attempt_log
  local gradle_command="${GRADLE_COMMAND:-./gradlew}"
  local timeout_command="${TIMEOUT_COMMAND:-timeout}"
  local timeout_seconds="${GRADLE_COMMAND_TIMEOUT_SECONDS:-1200}"
  local kill_after_seconds="${GRADLE_COMMAND_TIMEOUT_KILL_AFTER_SECONDS:-10}"
  local status=0
  local max_retries="${GRADLE_MAVEN_RETRY_MAX_ATTEMPTS:-5}"
  local backoff_seconds="${GRADLE_MAVEN_RETRY_BACKOFF_SECONDS:-30}"
  local retry_count=0
  local attempt_number=0
  local rate_limit_pattern='Received status code 429 from server|Too Many Requests|HTTP 429|Could not (GET|get resource).*repo\\.maven\\.apache\\.org.*429'
  local followup_resolution_pattern='Could not resolve org\\.junit\\.platform:junit-platform-(engine|launcher):1\\.13\\.3|Plugin \\[id: .*com\\.google\\.devtools\\.ksp.*\\] was not found|Could not resolve plugin artifact .*com\\.google\\.devtools\\.ksp'
  local maven_rate_limited_seen=0

  set -o pipefail
  if ! mkdir -p "$(dirname "$log_file")"; then
    echo "Unable to create the Gradle log directory: $(dirname "$log_file")" >&2
    return 2
  fi
  if ! : > "$log_file"; then
    echo "Unable to create the Gradle log file: $log_file" >&2
    return 2
  fi

  if [[ ! "$max_retries" =~ ^[0-9]+$ || ! "$backoff_seconds" =~ ^[0-9]+$ || ! "$timeout_seconds" =~ ^[1-9][0-9]*$ || ! "$kill_after_seconds" =~ ^[1-9][0-9]*$ ]]; then
    echo "Invalid Gradle bounds; retries/backoff must be non-negative integers and timeout/kill-after must be positive integers." | tee -a "$log_file" >&2
    return 2
  fi

  if ! command -v "$timeout_command" >/dev/null 2>&1; then
    if [[ "$timeout_command" == "timeout" ]] && command -v gtimeout >/dev/null 2>&1; then
      timeout_command="gtimeout"
    else
      echo "A GNU-compatible timeout command is required to bound Gradle execution." | tee -a "$log_file" >&2
      return 127
    fi
  fi

  attempt_log="$(mktemp)"
  while true; do
    attempt_number=$((attempt_number + 1))
    : > "$attempt_log"
    printf 'Starting Gradle attempt %s (timeout %ss): %s --console=plain %s\n' "$attempt_number" "$timeout_seconds" "$gradle_command" "$*" | tee -a "$log_file"

    if "$timeout_command" --signal=TERM --kill-after="${kill_after_seconds}s" "${timeout_seconds}s" "$gradle_command" --console=plain "$@" 2>&1 | tee -a "$attempt_log" "$log_file"; then
      status=0
    else
      status=$?
    fi

    if [[ "$status" -eq 0 ]]; then
      rm -f "$attempt_log"
      return 0
    fi

    # GNU timeout returns 124 when the deadline expires and 137 when the
    # command requires SIGKILL after the grace period. Neither is retryable.
    if [[ "$status" -eq 124 || "$status" -eq 137 ]]; then
      printf 'Gradle invocation timed out after %ss (exit status %s); automatic retry is disabled for timeouts.\n' "$timeout_seconds" "$status" | tee -a "$log_file" >&2
      rm -f "$attempt_log"
      return "$status"
    fi

    if grep -Eq "$rate_limit_pattern" "$attempt_log"; then
      maven_rate_limited_seen=1
    elif [[ "$maven_rate_limited_seen" -eq 1 ]] && grep -Eq "$followup_resolution_pattern" "$attempt_log"; then
      :
    else
      rm -f "$attempt_log"
      return "$status"
    fi

    if (( retry_count >= max_retries )); then
      rm -f "$attempt_log"
      return "$status"
    fi

    retry_count=$((retry_count + 1))
    local delay=$((backoff_seconds * retry_count))
    printf 'Transient Maven/Gradle dependency resolution failure; retry %s/%s in %ss without refreshing cached metadata.\n' "$retry_count" "$max_retries" "$delay" | tee -a "$log_file"
    if (( delay > 0 )); then
      sleep "$delay"
    fi
  done
}
