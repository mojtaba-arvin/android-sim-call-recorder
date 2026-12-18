#!/usr/bin/env bash
set -euo pipefail
mode="${1:-full}"
fixture="${2:-sdk-consumer-external}"
libs="$fixture/libs"
fail() { echo "EXTERNAL_SDK_CONSUMER_INVALID: $*" >&2; exit 1; }
artifacts() {
  [[ -d "$libs" ]] || fail "AAR input directory is missing."
  for f in callrecorder-sdk-release.aar callrecorder-sdk-shizuku-release.aar artifact-metadata.properties SHA256SUMS.txt; do
    [[ ! -L "$libs/$f" && -s "$libs/$f" ]] || fail "Required non-empty input missing or symlinked: $f"
  done
  [[ "$(find "$libs" -mindepth 1 -maxdepth 1 ! -name .gitkeep | wc -l | tr -d ' ')" == 4 ]] || fail "Unexpected input files."
  meta="$libs/artifact-metadata.properties"
  value() { awk -F= -v k="$1" '$1==k { print substr($0,index($0,"=")+1); n++ } END { if(n!=1) exit 1 }' "$meta"; }
  version="$(value artifact_version)" || fail "Invalid artifact_version."
  source="$(value source_sha)" || fail "Invalid source_sha."
  core="$(value core_version)" || fail "Invalid core_version."
  shiz="$(value shizuku_version)" || fail "Invalid shizuku_version."
  [[ "$source" =~ ^[0-9a-f]{40}$ ]] || fail "source_sha must be a full lowercase commit SHA."
  [[ "$version" == "ci-$source" || "$version" == "local-$source" ]] || fail "Artifact identity must bind source SHA."
  [[ "$core" == "$version" && "$shiz" == "$version" ]] || fail "Core and Shizuku versions differ."
  [[ "$(wc -l < "$libs/SHA256SUMS.txt" | tr -d ' ')" == 2 ]] || fail "Exactly two checksum entries required."
  grep -Eq '^[0-9a-f]{64}  callrecorder-sdk-release\.aar$' "$libs/SHA256SUMS.txt" || fail "Core checksum entry malformed."
  grep -Eq '^[0-9a-f]{64}  callrecorder-sdk-shizuku-release\.aar$' "$libs/SHA256SUMS.txt" || fail "Shizuku checksum entry malformed."
  (cd "$libs" && sha256sum --check --strict SHA256SUMS.txt) || fail "Checksum verification failed."
}
contract() {
  local core="$fixture/core-consumer/build.gradle.kts"
  local shiz="$fixture/shizuku-consumer/build.gradle.kts"
  [[ -s "$core" && -s "$shiz" ]] || fail "Both consumer build files are required."
  ! grep -Eq 'dev\.rikka\.shizuku' "$core" || fail "Core-only fixture declares Shizuku."
  grep -Fq 'dev.rikka.shizuku:api:13.1.5' "$shiz" || fail "Optional API dependency missing."
  grep -Fq 'dev.rikka.shizuku:provider:13.1.5' "$shiz" || fail "Optional provider dependency missing."
  grep -Fq 'minSdk = 24' "$core" || fail "Core-only consumer must declare minSdk 24."
  grep -Fq 'minSdk = 24' "$shiz" || fail "Optional consumer must declare minSdk 24."
}
class_overlap() {
  local core_aar="$libs/callrecorder-sdk-release.aar"
  local shiz_aar="$libs/callrecorder-sdk-shizuku-release.aar"
  [[ -s "$core_aar" && -s "$shiz_aar" ]] || fail "Both AARs are required for duplicate-class inspection."
  local temp
  temp="$(mktemp -d)"
  if ! unzip -p "$core_aar" classes.jar > "$temp/core.jar" || ! unzip -p "$shiz_aar" classes.jar > "$temp/shizuku.jar"; then
    rm -rf "$temp"
    fail "Both AARs must contain a readable classes.jar."
  fi
  local overlap
  overlap="$(comm -12 <(jar tf "$temp/core.jar" | grep '\.class$' | sort -u) <(jar tf "$temp/shizuku.jar" | grep '\.class$' | sort -u) || true)"
  rm -rf "$temp"
  [[ -z "$overlap" ]] || fail "Duplicate class definitions exist across core and Shizuku AARs: $overlap"
}
case "$mode" in
  --artifacts-only) artifacts; exit 0 ;;
  --contract-only) contract; exit 0 ;;
  --class-overlap-only) class_overlap; exit 0 ;;
  full) artifacts; contract; class_overlap ;;
  *) fail "Unknown mode: $mode" ;;
esac
temp_root="${RUNNER_TEMP:-$(mktemp -d)}"
core_graph="$temp_root/core-consumer-dependencies.txt"
shiz_graph="$temp_root/shizuku-consumer-dependencies.txt"
core_insight="$temp_root/core-consumer-core-ktx-insight.txt"
shiz_insight="$temp_root/shizuku-consumer-core-ktx-insight.txt"
(cd "$fixture" && ./gradlew --no-daemon --console=plain :core-consumer:assembleDebug :shizuku-consumer:assembleDebug)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :core-consumer:dependencies --configuration debugRuntimeClasspath > "$core_graph" 2>&1)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :shizuku-consumer:dependencies --configuration debugRuntimeClasspath > "$shiz_graph" 2>&1)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :core-consumer:dependencyInsight --configuration debugRuntimeClasspath --dependency androidx.core:core-ktx > "$core_insight" 2>&1)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :shizuku-consumer:dependencyInsight --configuration debugRuntimeClasspath --dependency androidx.core:core-ktx > "$shiz_insight" 2>&1)
! grep -Fq 'dev.rikka.shizuku' "$core_graph" || fail "Core-only resolved graph contains Shizuku."
grep -Fq 'dev.rikka.shizuku:api:13.1.5' "$shiz_graph" || fail "Shizuku API is not resolved."
grep -Fq 'dev.rikka.shizuku:provider:13.1.5' "$shiz_graph" || fail "Shizuku provider is not resolved."
grep -Fq 'androidx.core:core-ktx:1.19.1' "$core_insight" || fail "Core-only dependency conflict selection differs from the documented core-ktx version."
grep -Fq 'androidx.core:core-ktx:1.19.1' "$shiz_insight" || fail "Optional dependency conflict selection differs from the documented core-ktx version."
core_manifest="$(find "$fixture/core-consumer/build/intermediates/merged_manifest" -type f -path '*/debug/*' -name AndroidManifest.xml -print -quit)"
shiz_manifest="$(find "$fixture/shizuku-consumer/build/intermediates/merged_manifest" -type f -path '*/debug/*' -name AndroidManifest.xml -print -quit)"
[[ -s "$core_manifest" && -s "$shiz_manifest" ]] || fail "Merged debug manifests not found."
! grep -Fq 'rikka.shizuku.ShizukuProvider' "$core_manifest" || fail "Core manifest declares ShizukuProvider."
grep -Fq 'rikka.shizuku.ShizukuProvider' "$shiz_manifest" || fail "Optional manifest is missing ShizukuProvider."
sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
aapt="$sdk_root/build-tools/37.0.0/aapt"
[[ -x "$aapt" ]] || fail "Android SDK Build Tools 37.0.0 aapt is unavailable."
"$aapt" dump badging "$fixture/core-consumer/build/outputs/apk/debug/core-consumer-debug.apk" | grep -Fxq "sdkVersion:'24'" || fail "Core-only APK minimum SDK is not 24."
"$aapt" dump badging "$fixture/shizuku-consumer/build/outputs/apk/debug/shizuku-consumer-debug.apk" | grep -Fxq "sdkVersion:'24'" || fail "Optional APK minimum SDK is not 24."
echo "Independent AAR consumer verified: $(grep '^artifact_version=' "$libs/artifact-metadata.properties" | cut -d= -f2)"
