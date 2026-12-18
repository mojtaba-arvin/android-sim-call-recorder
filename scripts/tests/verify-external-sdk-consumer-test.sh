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
expect_fail() { if "$@"; then echo "Expected failure did not occur: $1" >&2; exit 1; fi; }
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
echo "External AAR consumer negative cases passed."
