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
  [[ -s "$fixture/core-consumer/build.gradle.kts" && -s "$fixture/shizuku-consumer/build.gradle.kts" ]] || fail "Both consumer build files are required."
  ! grep -Eq 'dev\.rikka\.shizuku' "$fixture/core-consumer/build.gradle.kts" || fail "Core-only fixture declares Shizuku."
  grep -Fq 'dev.rikka.shizuku:api:13.1.5' "$fixture/shizuku-consumer/build.gradle.kts" || fail "Optional API dependency missing."
  grep -Fq 'dev.rikka.shizuku:provider:13.1.5' "$fixture/shizuku-consumer/build.gradle.kts" || fail "Optional provider dependency missing."
}
case "$mode" in
  --artifacts-only) artifacts; exit 0 ;;
  --contract-only) contract; exit 0 ;;
  full) artifacts; contract ;;
  *) fail "Unknown mode: $mode" ;;
esac
temp_root="${RUNNER_TEMP:-$(mktemp -d)}"
core_graph="$temp_root/core-consumer-dependencies.txt"
shiz_graph="$temp_root/shizuku-consumer-dependencies.txt"
(cd "$fixture" && ./gradlew --no-daemon --console=plain :core-consumer:assembleDebug :shizuku-consumer:assembleDebug)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :core-consumer:dependencies --configuration debugRuntimeClasspath > "$core_graph" 2>&1)
(cd "$fixture" && ./gradlew --no-daemon --console=plain :shizuku-consumer:dependencies --configuration debugRuntimeClasspath > "$shiz_graph" 2>&1)
! grep -Fq 'dev.rikka.shizuku' "$core_graph" || fail "Core-only resolved graph contains Shizuku."
grep -Fq 'dev.rikka.shizuku:api:13.1.5' "$shiz_graph" || fail "Shizuku API is not resolved."
grep -Fq 'dev.rikka.shizuku:provider:13.1.5' "$shiz_graph" || fail "Shizuku provider is not resolved."
core_manifest="$(find "$fixture/core-consumer/build/intermediates/merged_manifest" -type f -path '*/debug/*' -name AndroidManifest.xml -print -quit)"
shiz_manifest="$(find "$fixture/shizuku-consumer/build/intermediates/merged_manifest" -type f -path '*/debug/*' -name AndroidManifest.xml -print -quit)"
[[ -s "$core_manifest" && -s "$shiz_manifest" ]] || fail "Merged debug manifests not found."
! grep -Fq 'rikka.shizuku.ShizukuProvider' "$core_manifest" || fail "Core manifest declares ShizukuProvider."
grep -Fq 'rikka.shizuku.ShizukuProvider' "$shiz_manifest" || fail "Optional manifest is missing ShizukuProvider."
echo "Independent AAR consumer verified: $(grep '^artifact_version=' "$libs/artifact-metadata.properties" | cut -d= -f2)"
