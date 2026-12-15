#!/usr/bin/env bash
set -euo pipefail

APP_ID="com.mojtaba.simcallrecorder.ghiflocal"
LOCAL_PHONE="+12025550126"

adb wait-for-device

ROOT="$PWD"
AUTH_PAYLOAD="$(
  cd "$ROOT/ghif"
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

./gradlew --no-daemon :app:connectedGhifLocalDebugAndroidTest \
  "-Pandroid.testInstrumentationRunnerArguments.ghifLocalChallengeId=${CHALLENGE_ID}" \
  "-Pandroid.testInstrumentationRunnerArguments.ghifLocalOtp=${OTP}"
