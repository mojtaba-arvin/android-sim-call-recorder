#!/usr/bin/env bash
set -euo pipefail

LOCAL_PHONE="+12025550126"
SPOKEN_TEXT="Hello world. This is a local speech test. Please transcribe this audio. Hello world."
ROOT="$PWD"
GHIF_ROOT="$ROOT/ghif"
AUDIO_PATH="${RUNNER_TEMP:-/tmp}/ghif-android-local-sample.wav"
DEVICE_AUDIO_PATH="/sdcard/Android/data/com.mojtaba.simcallrecorder.ghiflocal/files/ghif-local-sample.wav"

adb wait-for-device

AUTH_PAYLOAD="$(
  cd "$GHIF_ROOT"
  GHIF_LOCAL_PHONE="$LOCAL_PHONE" python3 - <<'PY'
import json
import os

from scripts.product_dev import read_local_otp, request_json

challenge = request_json(
    "/v1/auth/otp/challenges",
    {"phone": os.environ["GHIF_LOCAL_PHONE"], "region": "US"},
)
print(json.dumps({"challenge_id": challenge["challenge_id"], "otp": read_local_otp()}))
PY
)"
CHALLENGE_ID="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["challenge_id"])' "$AUTH_PAYLOAD")"
OTP="$(python3 -c 'import json,sys; print(json.loads(sys.argv[1])["otp"])' "$AUTH_PAYLOAD")"
unset AUTH_PAYLOAD
echo "::add-mask::$OTP"
echo "::add-mask::$CHALLENGE_ID"
echo "::add-mask::$LOCAL_PHONE"

(
  cd "$GHIF_ROOT"
  docker compose --env-file .env.product.local -f compose.product.yaml exec -T voxpipe-workflow-worker \
    sh -ec 'espeak-ng --stdout "$1" | ffmpeg -hide_banner -loglevel error -y -i pipe:0 -ar 16000 -ac 1 -c:a pcm_s16le /tmp/ghif-android-local-sample.wav' \
    sh "$SPOKEN_TEXT"
  docker compose --env-file .env.product.local -f compose.product.yaml cp \
    voxpipe-workflow-worker:/tmp/ghif-android-local-sample.wav "$AUDIO_PATH"
)

test -s "$AUDIO_PATH"
./gradlew --no-daemon :app:installGhifLocalDebug
adb shell mkdir -p "$(dirname "$DEVICE_AUDIO_PATH")"
adb push "$AUDIO_PATH" "$DEVICE_AUDIO_PATH"

./gradlew --no-daemon :app:connectedGhifLocalDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.ghifLocalChallengeId=${CHALLENGE_ID}" \
  "-Pandroid.testInstrumentationRunnerArguments.ghifLocalOtp=${OTP}"
