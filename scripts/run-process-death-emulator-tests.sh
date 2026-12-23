#!/usr/bin/env bash
set -euo pipefail

PACKAGE="com.mojtaba.simcallrecorder"
COMPONENT="${PACKAGE}/.ProcessDeathHarnessActivity"
TAG="CallRecorderProcessDeath"
RECOVERY_TAG="StaleRecordingRecovery"
SERVICE_TAG="CallRecordingForegroundService"
LOG_TAGS=("$TAG:V" "$RECOVERY_TAG:V" "$SERVICE_TAG:I")
ACTION_ONE="com.mojtaba.simcallrecorder.debug.PREPARE_WINDOW_ONE"
ACTION_TWO="com.mojtaba.simcallrecorder.debug.RECOVER_ONE_AND_PREPARE_WINDOW_TWO"
ACTION_THREE="com.mojtaba.simcallrecorder.debug.RECOVER_TWO_AND_TEST_NEW_CAPTURE"

adb wait-for-device
clear_result="$(adb shell pm clear "$PACKAGE" | tr -d '\r')"
if [[ "$clear_result" != "Success" ]]; then
  echo "Unable to reset app data before process-death tests: $clear_result" >&2
  exit 1
fi
adb shell pm grant "$PACKAGE" android.permission.RECORD_AUDIO
adb shell pm grant "$PACKAGE" android.permission.READ_PHONE_STATE
API_LEVEL="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
if [[ "$API_LEVEL" -ge 33 ]]; then
  # The output of pm list permissions -d varies by platform build and can omit
  # a declared runtime permission. Grant and verify the harness prerequisite.
  adb shell pm grant "$PACKAGE" android.permission.POST_NOTIFICATIONS
  adb shell appops set "$PACKAGE" POST_NOTIFICATION allow
  # Android 15's pm shell parser does not consistently expose check-permission.
  # Read the authoritative runtime-grant state from dumpsys package instead.
  package_dump="$(adb shell dumpsys package "$PACKAGE" | tr -d '\r')"
  if ! grep -Eq 'android\.permission\.POST_NOTIFICATIONS: granted=true([,[:space:]]|$)' <<< "$package_dump"; then
    echo "POST_NOTIFICATIONS was not granted before process-death tests." >&2
    grep -F 'android.permission.POST_NOTIFICATIONS:' <<< "$package_dump" >&2 || true
    exit 1
  fi
fi
adb shell appops set "$PACKAGE" RECORD_AUDIO allow
source scripts/ci/clear-logcat-fail-closed.sh
if ! clear_logcat_fail_closed; then
  echo "Unable to establish a clean logcat boundary before process-death instrumentation; refusing to run with ambiguous phase markers." >&2
  adb version || true
  adb devices -l || true
  exit 1
fi

wait_for_marker() {
  local marker="$1"
  local attempt
  for attempt in $(seq 1 120); do
    if adb logcat -d -s "${LOG_TAGS[@]}" | grep -Fq "$marker"; then
      echo "Observed: $marker"
      return 0
    fi
    sleep 1
  done
  echo "Timed out waiting for marker: $marker" >&2
  adb logcat -d -s "${LOG_TAGS[@]}" >&2
  return 1
}

wait_for_process_exit() {
  local attempt
  for attempt in $(seq 1 30); do
    if [[ -z "$(adb shell pidof "$PACKAGE" | tr -d '\r')" ]]; then
      return 0
    fi
    sleep 1
  done
  echo "App process did not exit after the requested process-death fault." >&2
  return 1
}

adb shell am start -W -n "$COMPONENT" -a "$ACTION_ONE"
wait_for_marker "WINDOW1_READY"
# Runtime permission revocation is a real platform process-death event for this package.
adb shell pm revoke "$PACKAGE" android.permission.RECORD_AUDIO
wait_for_process_exit
adb shell pm grant "$PACKAGE" android.permission.RECORD_AUDIO
adb shell appops set "$PACKAGE" RECORD_AUDIO allow

adb shell am start -W -n "$COMPONENT" -a "$ACTION_TWO"
wait_for_marker "WINDOW1_RECOVERED"
wait_for_marker "WINDOW2_STOP_REQUESTED"
wait_for_marker "WINDOW2_KILL_AFTER_WAV_PROMOTION"
wait_for_process_exit

adb shell am start -W -n "$COMPONENT" -a "$ACTION_THREE"
wait_for_marker "RECOVERY_CAPTURE_RACE_PASSED"
wait_for_marker "PROCESS_DEATH_SUITE_PASSED"

API_LEVEL="$(adb shell getprop ro.build.version.sdk | tr -d '\r')"
if [[ "$API_LEVEL" -ge 33 ]]; then
  # Revoke notification permission while no Service is active, then prove automatic arm fails closed.
  adb shell pm revoke "$PACKAGE" android.permission.POST_NOTIFICATIONS
  wait_for_process_exit
  adb shell am start -W -n "$COMPONENT" -a "com.mojtaba.simcallrecorder.debug.TEST_NOTIFICATION_PERMISSION_GATE"
  wait_for_marker "NOTIFICATION_PERMISSION_GATE_PASSED"
  adb shell pm grant "$PACKAGE" android.permission.POST_NOTIFICATIONS
  adb shell appops set "$PACKAGE" POST_NOTIFICATION allow || true
fi
wait_for_fgs_denial() {
  local attempt
  local output
  for attempt in $(seq 1 120); do
    output="$(adb logcat -d -s "${LOG_TAGS[@]}")"
    if grep -Fq "FGS_START_DENIED_BY_PLATFORM" <<< "$output"; then
      echo "Observed: FGS_START_DENIED_BY_PLATFORM"
      return 0
    fi
    if grep -Eq "FGS_START_ALLOWED_UNEXPECTEDLY|FGS_START_DENIAL_SIDE_EFFECT" <<< "$output"; then
      echo "Background FGS start was unexpectedly allowed or caused side effects." >&2
      printf '%s\\n' "$output" >&2
      return 1
    fi
    sleep 1
  done
  echo "Timed out waiting for a background FGS denial result." >&2
  adb logcat -d -s "${LOG_TAGS[@]}" >&2
  return 1
}

if [[ "$API_LEVEL" -ge 31 ]]; then
  # The notification-gate Activity has finished. Wait out the recent-activity exemption,
  # then send a shell-protected broadcast so the receiver is started in the background.
  sleep 12
  adb shell am broadcast -n "$PACKAGE/.ProcessDeathHarnessReceiver" \
    -a "com.mojtaba.simcallrecorder.debug.TEST_BACKGROUND_FGS_DENIAL"
  wait_for_fgs_denial
fi

summary="Real process-death recovery, both crash windows, and recovery/new-capture ordering passed."
if [[ "$API_LEVEL" -ge 33 ]]; then
  summary+=", notification permission gate passed"
fi
if [[ "$API_LEVEL" -ge 31 ]]; then
  summary+=", background FGS denial passed"
fi
echo "$summary."
