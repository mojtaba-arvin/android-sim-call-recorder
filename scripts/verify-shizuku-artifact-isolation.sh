#!/usr/bin/env bash
set -euo pipefail

CORE_AAR="callrecorder-sdk/build/outputs/aar/callrecorder-sdk-release.aar"
SHIZUKU_AAR="callrecorder-sdk-shizuku/build/outputs/aar/callrecorder-sdk-shizuku-release.aar"

for artifact in "$CORE_AAR" "$SHIZUKU_AAR"; do
  if [[ ! -f "$artifact" ]]; then
    echo "Missing expected AAR: $artifact" >&2
    exit 1
  fi
done

core_dependencies="$(./gradlew --console=plain :callrecorder-sdk:dependencies --configuration releaseRuntimeClasspath)"
if grep -Eiq 'dev\.rikka\.shizuku' <<< "$core_dependencies"; then
  echo "Core SDK unexpectedly resolves a Shizuku runtime dependency." >&2
  exit 1
fi

optional_dependencies="$(./gradlew --console=plain :callrecorder-sdk-shizuku:dependencies --configuration releaseRuntimeClasspath)"
if ! grep -Eiq 'dev\.rikka\.shizuku' <<< "$optional_dependencies"; then
  echo "Optional Shizuku SDK does not resolve its required Shizuku runtime dependencies." >&2
  exit 1
fi

core_manifest="$(unzip -p "$CORE_AAR" AndroidManifest.xml)"
if grep -Fq 'rikka.shizuku.ShizukuProvider' <<< "$core_manifest"; then
  echo "Core AAR unexpectedly contributes ShizukuProvider." >&2
  exit 1
fi

optional_manifest="$(unzip -p "$SHIZUKU_AAR" AndroidManifest.xml)"
if ! grep -Fq 'rikka.shizuku.ShizukuProvider' <<< "$optional_manifest"; then
  echo "Optional Shizuku AAR is missing its provider manifest declaration." >&2
  exit 1
fi

optional_jar="$(mktemp)"
trap 'rm -f "$optional_jar"' EXIT
unzip -p "$SHIZUKU_AAR" classes.jar > "$optional_jar"
if ! jar tf "$optional_jar" | grep -Fq 'com/mojtaba/simcallrecorder/recording/shizuku/ShizukuCaptureTransport.class'; then
  echo "Optional Shizuku AAR is missing ShizukuCaptureTransport." >&2
  exit 1
fi
if ! jar tf "$optional_jar" | grep -Fq 'com/mojtaba/simcallrecorder/recording/shizuku/PrivilegedCallRecorderUserService.class'; then
  echo "Optional Shizuku AAR is missing the privileged UserService." >&2
  exit 1
fi

echo "Core-only AAR isolation and optional Shizuku AAR packaging verified."
