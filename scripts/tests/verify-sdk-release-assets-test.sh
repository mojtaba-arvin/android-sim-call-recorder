#!/usr/bin/env bash
set -euo pipefail
root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
verifier="$root/scripts/verify-sdk-release-assets.sh"
builder="$root/scripts/build_sdk_release_manifest.py"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT
version="0.1.0-beta.1"
release_tag="sdk-v$version"
source_sha="0123456789abcdef0123456789abcdef01234567"
core="callrecorder-sdk-$version.aar"
shizuku="callrecorder-sdk-shizuku-$version.aar"
fail() { echo "FAIL: $*" >&2; exit 1; }
make_valid_bundle() {
  local dir="$1"; mkdir -p "$dir"
  printf 'core-aar-fixture\n' > "$dir/$core"
  printf 'shizuku-aar-fixture\n' > "$dir/$shizuku"
  cat > "$dir/SDK-ARTIFACTS.json" <<EOF
{"schema_version":1,"sdk_version":"$version","source_sha":"$source_sha","min_sdk":24,"toolchain":{"jdk":"21","gradle_wrapper":"9.9.4","android_gradle_plugin":"9.5.3","kotlin":"2.5.0","ksp":"2.3.15","compile_sdk":"37.2"},"artifacts":[{"id":"core","module":":callrecorder-sdk","file":"$core","optional":false,"requires":[],"dependencies":["androidx.core:core-ktx:1.19.1"]},{"id":"shizuku","module":":callrecorder-sdk-shizuku","file":"$shizuku","optional":true,"requires":["core"],"dependencies":["dev.rikka.shizuku:api:13.1.5","dev.rikka.shizuku:provider:13.1.5"]}]}
EOF
  python3 "$builder" --asset-dir "$dir" --release-tag "$release_tag" --version "$version" --source-sha "$source_sha" --workflow-run-id 1 --run-attempt 1 --jdk 21 --gradle 9.9.4 --agp 9.5.3 --kotlin 2.5.0 --ksp 2.3.15 --compile-sdk 37.2 --build-tools 37.0.0 >/dev/null
  (cd "$dir" && sha256sum "$core" "$shizuku" SDK-ARTIFACTS.json release-manifest.json > SHA256SUMS.txt)
}
expect_rejected() { local dir="$1"; if bash "$verifier" "$dir" "$version" "$source_sha" >/dev/null 2>&1; then fail "verifier accepted invalid bundle: $dir"; fi; }
valid="$tmp/valid"; make_valid_bundle "$valid"; bash "$verifier" "$valid" "$version" "$source_sha" >/dev/null
tampered="$tmp/tampered"; make_valid_bundle "$tampered"; printf 'tampered\n' >> "$tampered/$core"; expect_rejected "$tampered"
missing="$tmp/missing"; make_valid_bundle "$missing"; rm "$missing/$shizuku"; expect_rejected "$missing"
multiple="$tmp/multiple"; make_valid_bundle "$multiple"; cp "$multiple/$core" "$multiple/callrecorder-sdk-0.1.1.aar"; expect_rejected "$multiple"
unexpected="$tmp/unexpected"; make_valid_bundle "$unexpected"; printf 'unexpected\n' > "$unexpected/notes.txt"; expect_rejected "$unexpected"
wrong_source="$tmp/wrong-source"; make_valid_bundle "$wrong_source"; sed -i "s/$source_sha/ffffffffffffffffffffffffffffffffffffffff/" "$wrong_source/SDK-ARTIFACTS.json"; expect_rejected "$wrong_source"
wrong_version="$tmp/wrong-version"; make_valid_bundle "$wrong_version"; sed -i 's/"sdk_version":"0.1.0-beta.1"/"sdk_version":"0.1.0"/' "$wrong_version/SDK-ARTIFACTS.json"; expect_rejected "$wrong_version"
missing_dependency="$tmp/missing-dependency"; make_valid_bundle "$missing_dependency"; sed -i 's/"requires":\["core"\]/"requires":[]/' "$missing_dependency/SDK-ARTIFACTS.json"; expect_rejected "$missing_dependency"
missing_manifest="$tmp/missing-manifest"; make_valid_bundle "$missing_manifest"; rm "$missing_manifest/release-manifest.json"; expect_rejected "$missing_manifest"
empty="$tmp/empty"; make_valid_bundle "$empty"; : > "$empty/$core"; (cd "$empty" && sha256sum "$core" "$shizuku" SDK-ARTIFACTS.json release-manifest.json > SHA256SUMS.txt); expect_rejected "$empty"
symlink="$tmp/symlink"; mkdir -p "$symlink"; printf 'external\n' > "$tmp/external.aar"; ln -s "$tmp/external.aar" "$symlink/$core"; expect_rejected "$symlink"
echo "SDK release asset verification tests passed."

python3 -m unittest scripts.tests.test_sdk_release_version -v
python3 -m unittest scripts.tests.test_verify_release_tag_identity -v

release_workflow=".github/workflows/release.yml"
grep -Fq 'release-assets/SDK-ARTIFACTS.json' "$release_workflow" || {
  echo "The publish job must upload SDK-ARTIFACTS.json." >&2
  exit 1
}
grep -Fq 'release-assets/release-manifest.json' "$release_workflow" || {
  echo "The SDK release workflow must include the common release manifest." >&2
  exit 1
}
grep -Fq 'bash scripts/verify-sdk-release-assets.sh release-assets "$VERSION" "$SOURCE_SHA"' "$release_workflow" || {
  echo "The publish job must pass the version and source SHA to the release asset verifier." >&2
  exit 1
}
grep -Fq 'bash scripts/verify-external-sdk-consumer.sh' "$release_workflow" || {
  echo "The SDK release build must validate the exact candidate AARs with the external consumer fixture." >&2
  exit 1
}
version_parser_calls="$(grep -Fc 'VERSION="$(python3 scripts/sdk_release_version.py "$RELEASE_TAG" --check-existing-tags)' "$release_workflow")"
[[ "$version_parser_calls" == "3" ]] || {
  echo "Both SDK build and publish jobs must derive the version from the sdk-v tag validator." >&2
  exit 1
}
grep -Fq 'overwrite_files: false' "$release_workflow" || {
  echo "The SDK release workflow must refuse to overwrite an existing published asset." >&2
  exit 1
}
grep -Fq 'python3 scripts/verify_release_tag_identity.py --tag-commit-sha "$TAG_COMMIT" --source-sha "$SOURCE_SHA"' "$release_workflow" || {
  echo "The SDK publish job must reverify the tag target against the built source SHA." >&2
  exit 1
}
grep -Fq 'git fetch --no-tags origin "refs/tags/${RELEASE_TAG}"' "$release_workflow" || {
  echo "The SDK publish job must re-fetch the remote tag immediately before publication." >&2
  exit 1
}
grep -Fq 'REMOTE_TAG_COMMIT="$(git rev-parse "FETCH_HEAD^{commit}")"' "$release_workflow" || {
  echo "The SDK publish job must verify the peeled remote tag commit." >&2
  exit 1
}
python3 - <<'PY'
from pathlib import Path
workflow = Path(".github/workflows/release.yml").read_text(encoding="utf-8")
publish = workflow.split("  publish:", 1)[1]
verify_index = publish.index("scripts/verify_release_tag_identity.py")
release_index = publish.index("softprops/action-gh-release")
assert verify_index < release_index, "Tag identity must be verified before any GitHub Release mutation."
PY
grep -Fq "startsWith(inputs.release_tag, 'sdk-v0.')" "$release_workflow" || {
  echo "Every pre-1.0 SDK version must be marked as a GitHub prerelease." >&2
  exit 1
}
