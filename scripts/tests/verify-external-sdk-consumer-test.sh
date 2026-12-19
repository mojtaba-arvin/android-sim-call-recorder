#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "$0")/../.." && pwd)"
verify="$root/scripts/verify-external-sdk-consumer.sh"
source="$root/sdk-consumer-external"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
valid="$tmp/valid"
mkdir -p "$valid/libs" "$valid/core-consumer" "$valid/shizuku-consumer"
printf 'core aar\n' > "$valid/libs/callrecorder-sdk-release.aar"
printf 'shizuku aar\n' > "$valid/libs/callrecorder-sdk-shizuku-release.aar"
version=ci-0123456789abcdef0123456789abcdef01234567
printf 'artifact_version=%s\nsource_sha=0123456789abcdef0123456789abcdef01234567\ncore_version=%s\nshizuku_version=%s\n' "$version" "$version" "$version" > "$valid/libs/artifact-metadata.properties"
(cd "$valid/libs" && sha256sum *.aar > SHA256SUMS.txt)
cp "$source/core-consumer/build.gradle.kts" "$valid/core-consumer/"
cp "$source/shizuku-consumer/build.gradle.kts" "$valid/shizuku-consumer/"
expect_fail() { local label="$1"; shift; if "$@"; then echo "Expected failure did not occur: $label" >&2; exit 1; fi; }
bash "$verify" --artifacts-only "$valid"
bash "$verify" --contract-only "$valid"
missing="$tmp/missing"; cp -R "$valid" "$missing"; rm "$missing/libs/callrecorder-sdk-shizuku-release.aar"
expect_fail missing-aar bash "$verify" --artifacts-only "$missing"
bad="$tmp/bad"; cp -R "$valid" "$bad"; printf '%064d  callrecorder-sdk-release.aar\n%064d  callrecorder-sdk-shizuku-release.aar\n' 0 0 > "$bad/libs/SHA256SUMS.txt"
expect_fail bad-checksum bash "$verify" --artifacts-only "$bad"
mismatch="$tmp/mismatch"; cp -R "$valid" "$mismatch"; sed -i 's/^shizuku_version=.*/shizuku_version=ci-ffffffffffffffffffffffffffffffffffffffff/' "$mismatch/libs/artifact-metadata.properties"
expect_fail version-mismatch bash "$verify" --artifacts-only "$mismatch"
invalid="$tmp/invalid"; cp -R "$valid" "$invalid"; printf '\nimplementation("dev.rikka.shizuku:api:13.1.5")\n' >> "$invalid/core-consumer/build.gradle.kts"
expect_fail invalid-core-dependency bash "$verify" --contract-only "$invalid"
duplicate="$tmp/duplicate"
mkdir -p "$duplicate/libs" "$tmp/core-classes/com/example" "$tmp/shizuku-classes/com/example" "$tmp/core-aar" "$tmp/shizuku-aar"
printf 'core-class' > "$tmp/core-classes/com/example/Shared.class"
printf 'shizuku-class' > "$tmp/shizuku-classes/com/example/Shared.class"
jar cf "$tmp/core-classes.jar" -C "$tmp/core-classes" .
jar cf "$tmp/shizuku-classes.jar" -C "$tmp/shizuku-classes" .
cp "$tmp/core-classes.jar" "$tmp/core-aar/classes.jar"
cp "$tmp/shizuku-classes.jar" "$tmp/shizuku-aar/classes.jar"
(cd "$tmp/core-aar" && zip -q "$duplicate/libs/callrecorder-sdk-release.aar" classes.jar)
(cd "$tmp/shizuku-aar" && zip -q "$duplicate/libs/callrecorder-sdk-shizuku-release.aar" classes.jar)
expect_fail duplicate-class bash "$verify" --class-overlap-only "$duplicate"
echo "External AAR consumer negative cases passed."

external_root="sdk-consumer-external/build.gradle.kts"
grep -Fq 'classpath("org.jetbrains.kotlin:kotlin-gradle-plugin")' "$external_root" || {
  echo "The external fixture must pin the built-in Kotlin Gradle plugin." >&2
  exit 1
}
grep -Fq 'strictly("2.5.0")' "$external_root" || {
  echo "The external fixture Kotlin Gradle plugin must match the SDK metadata version." >&2
  exit 1
}
if grep -R -Fq 'org.jetbrains.kotlin.android' sdk-consumer-external/core-consumer sdk-consumer-external/shizuku-consumer; then
  echo "AGP 9 built-in Kotlin must not be combined with the legacy Kotlin Android plugin." >&2
  exit 1
fi
