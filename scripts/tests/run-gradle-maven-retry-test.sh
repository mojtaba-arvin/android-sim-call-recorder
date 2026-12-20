#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
mkdir -p "$tmp/bin"

cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
count="$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')"
case "$count" in
  1)
    echo "Received status code 429 from server"
    exit 1
    ;;
  2)
    echo "Plugin [id: 'com.google.devtools.ksp', version: '2.3.14'] was not found"
    exit 1
    ;;
  3)
    echo "BUILD SUCCESSFUL"
    exit 0
    ;;
  *)
    echo "Unexpected Gradle invocation count: $count" >&2
    exit 99
    ;;
esac
MOCK
chmod +x "$tmp/bin/gradle"

export PATH="$tmp/bin:$PATH"
export GRADLE_MOCK_CALLS="$tmp/gradle-calls.log"
# Exercise the retry helper against the PATH mock rather than the repository Wrapper.
export GRADLE_COMMAND=gradle
export GRADLE_MAVEN_RETRY_BACKOFF_SECONDS=0
export GRADLE_COMMAND_TIMEOUT_SECONDS=60
export GRADLE_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1
source "$repo_root/scripts/ci/gradle-maven-retry.sh"

if ! run_gradle_with_maven_rate_limit_retry "$tmp/success.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/success.stdout" 2>&1; then
  echo "FAIL: transient Maven/UTP failures did not recover." >&2
  cat "$tmp/success.log" >&2
  exit 1
fi
[[ "$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')" == "3" ]] || {
  echo "FAIL: expected exactly three Gradle attempts." >&2
  exit 1
}
if grep -Fq -- "--refresh-dependencies" "$GRADLE_MOCK_CALLS"; then
  echo "FAIL: retry must not force-refresh cached plugin metadata." >&2
  exit 1
fi
grep -Fq "Received status code 429 from server" "$tmp/success.log"
grep -Fq "BUILD SUCCESSFUL" "$tmp/success.log"
grep -Fq "Starting Gradle attempt 3" "$tmp/success.stdout"

# A sustained Maven Central 429 sequence must receive the full bounded retry budget.
cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
count="$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')"
if (( count <= 5 )); then
  echo "Received status code 429 from server"
  exit 1
fi
echo "BUILD SUCCESSFUL"
MOCK
chmod +x "$tmp/bin/gradle"
: > "$GRADLE_MOCK_CALLS"
unset GRADLE_MAVEN_RETRY_MAX_ATTEMPTS GRADLE_MAVEN_RETRY_BACKOFF_SECONDS
export SLEEP_LOG="$tmp/backoff.log"
sleep() { printf '%s\\n' "$1" >> "$SLEEP_LOG"; }
if ! run_gradle_with_maven_rate_limit_retry "$tmp/extended-retry.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/extended-retry.stdout" 2>&1; then
  echo "FAIL: the extended bounded Maven retry budget did not recover." >&2
  cat "$tmp/extended-retry.log" >&2
  exit 1
fi
[[ "$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')" == "6" ]] || {
  echo "FAIL: expected one initial Gradle attempt plus five bounded retries." >&2
  exit 1
}
grep -Fq "retry 5/5" "$tmp/extended-retry.log"
printf '30\\n60\\n90\\n120\\n150\\n' > "$tmp/expected-backoff.log"
diff -u "$tmp/expected-backoff.log" "$SLEEP_LOG"
unset -f sleep
export GRADLE_MAVEN_RETRY_BACKOFF_SECONDS=0

# A plugin marker miss without a preceding observed HTTP 429 is terminal.
cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
echo "Plugin [id: 'com.google.devtools.ksp', version: '2.3.14'] was not found"
exit 1
MOCK
chmod +x "$tmp/bin/gradle"
: > "$GRADLE_MOCK_CALLS"
if run_gradle_with_maven_rate_limit_retry "$tmp/plugin-not-found.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/plugin-not-found.stdout" 2>&1; then
  echo "FAIL: an uncorrelated plugin marker miss unexpectedly passed." >&2
  exit 1
fi
[[ "$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')" == "1" ]] || {
  echo "FAIL: plugin marker miss without an observed 429 must not retry." >&2
  exit 1
}
grep -Fq "Plugin [id:" "$tmp/plugin-not-found.log"

# A non-dependency failure must not be retried.
cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
echo "Execution failed for task ':app:connectedStandaloneDebugAndroidTest'."
exit 1
MOCK
chmod +x "$tmp/bin/gradle"
: > "$GRADLE_MOCK_CALLS"
if run_gradle_with_maven_rate_limit_retry "$tmp/non-transient.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/non-transient.stdout" 2>&1; then
  echo "FAIL: non-transient Gradle failure unexpectedly passed." >&2
  exit 1
fi
[[ "$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')" == "1" ]] || {
  echo "FAIL: non-transient failure should not retry." >&2
  exit 1
}
grep -Fq "Execution failed for task" "$tmp/non-transient.log"

# Output must reach the durable log before a long-running Gradle process exits.
cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
echo "LIVE_GRADLE_OUTPUT"
sleep 2
echo "BUILD SUCCESSFUL"
MOCK
chmod +x "$tmp/bin/gradle"
: > "$GRADLE_MOCK_CALLS"
run_gradle_with_maven_rate_limit_retry "$tmp/stream.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/stream.stdout" 2>&1 &
stream_pid=$!
stream_seen=0
for attempt in $(seq 1 30); do
  if grep -Fq "LIVE_GRADLE_OUTPUT" "$tmp/stream.log"; then
    stream_seen=1
    break
  fi
  sleep 0.1
done
if [[ "$stream_seen" -ne 1 ]]; then
  kill "$stream_pid" 2>/dev/null || true
  wait "$stream_pid" 2>/dev/null || true
  echo "FAIL: Gradle output was not persisted while the command was still running." >&2
  exit 1
fi
if ! wait "$stream_pid"; then
  echo "FAIL: streaming Gradle command did not complete successfully." >&2
  cat "$tmp/stream.log" >&2
  exit 1
fi
grep -Fq "LIVE_GRADLE_OUTPUT" "$tmp/stream.stdout"
grep -Fq "BUILD SUCCESSFUL" "$tmp/stream.log"

# A timeout is terminal and must not retry even when its partial log contains
# a transient Maven marker. The partial output and timeout reason must survive.
cat > "$tmp/bin/gradle" <<'MOCK'
#!/usr/bin/env bash
printf '%s\n' "$*" >> "$GRADLE_MOCK_CALLS"
echo "Received status code 429 from server"
echo "GRADLE_TIMEOUT_STARTED"
sleep 10
MOCK
chmod +x "$tmp/bin/gradle"
: > "$GRADLE_MOCK_CALLS"
timeout_status=0
if GRADLE_COMMAND_TIMEOUT_SECONDS=1 GRADLE_COMMAND_TIMEOUT_KILL_AFTER_SECONDS=1 run_gradle_with_maven_rate_limit_retry "$tmp/timeout.log" :app:connectedStandaloneDebugAndroidTest > "$tmp/timeout.stdout" 2>&1; then
  echo "FAIL: a stalled Gradle invocation unexpectedly passed." >&2
  exit 1
else
  timeout_status=$?
fi
[[ "$timeout_status" -eq 124 ]] || {
  echo "FAIL: expected timeout exit status 124, received $timeout_status." >&2
  cat "$tmp/timeout.stdout" >&2
  exit 1
}
[[ "$(wc -l < "$GRADLE_MOCK_CALLS" | tr -d ' ')" == "1" ]] || {
  echo "FAIL: a timeout must not be retried even when its partial log matches the Maven retry pattern." >&2
  exit 1
}
grep -Fq "GRADLE_TIMEOUT_STARTED" "$tmp/timeout.log"
grep -Fq "Gradle invocation timed out after 1s" "$tmp/timeout.log"
grep -Fq "Gradle invocation timed out after 1s" "$tmp/timeout.stdout"

echo "Gradle Maven retry, live logging, and timeout regression tests passed."
