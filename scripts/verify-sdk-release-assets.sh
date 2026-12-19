#!/usr/bin/env bash
set -euo pipefail
asset_dir="${1:-release-assets}"
version="${2:-}"
source_sha="${3:-}"
[[ -d "$asset_dir" ]] || { echo "Release asset directory does not exist: $asset_dir" >&2; exit 1; }
[[ "$version" =~ ^[0-9][A-Za-z0-9.+-]*$ ]] || { echo "A valid SDK version is required as argument 2." >&2; exit 1; }
[[ "$source_sha" =~ ^[0-9a-f]{40}$ ]] || { echo "A full lowercase source SHA is required as argument 3." >&2; exit 1; }
core="callrecorder-sdk-$version.aar"
shizuku="callrecorder-sdk-shizuku-$version.aar"
metadata="SDK-ARTIFACTS.json"
release_manifest="release-manifest.json"
checksums="SHA256SUMS.txt"
expected_sorted="$(printf '%s\n' "$core" "$shizuku" "$metadata" "$release_manifest" "$checksums" | sort)"
actual_sorted="$(find "$asset_dir" -mindepth 1 -maxdepth 1 -printf '%f\n' | sort)"
[[ "$actual_sorted" == "$expected_sorted" ]] || { echo "Release bundle must contain exactly two versioned AARs, SDK-ARTIFACTS.json, release-manifest.json and SHA256SUMS.txt." >&2; exit 1; }
for file in "$core" "$shizuku" "$metadata" "$release_manifest" "$checksums"; do
  [[ ! -L "$asset_dir/$file" && -s "$asset_dir/$file" ]] || { echo "Required release asset is empty, missing or symlinked: $file" >&2; exit 1; }
done
PYTHONPATH="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)" python3 - "$asset_dir" "$metadata" "$release_manifest" "$version" "$source_sha" "$core" "$shizuku" <<'PY'
import json, pathlib, sys
from scripts.android_release_manifest import ReleaseManifestError, validate_release_manifest, verify_artifact_files

root = pathlib.Path(sys.argv[1]).resolve(strict=True)
metadata_name, manifest_name, version, source_sha, core, shizuku = sys.argv[2:]
metadata = json.loads((root / metadata_name).read_text(encoding="utf-8"))
assert metadata.get("schema_version") == 1, "Unsupported SDK artifact metadata schema."
assert metadata.get("sdk_version") == version, "SDK metadata version mismatch."
assert metadata.get("source_sha") == source_sha, "SDK metadata source SHA mismatch."
assert metadata.get("min_sdk") == 24, "Unexpected SDK minSdk."
assert isinstance(metadata.get("artifacts"), list) and len(metadata["artifacts"]) == 2, "Exactly two artifact records required."
by_id = {item.get("id"): item for item in metadata["artifacts"]}
assert set(by_id) == {"core", "shizuku"}, "Core and Shizuku artifact records are required."
assert by_id["core"].get("file") == core and by_id["core"].get("optional") is False, "Core artifact metadata mismatch."
assert by_id["shizuku"].get("file") == shizuku and by_id["shizuku"].get("optional") is True, "Shizuku artifact metadata mismatch."
assert by_id["shizuku"].get("requires") == ["core"], "Shizuku artifact must require the core artifact."
for item in by_id.values():
    assert item.get("module") in {":callrecorder-sdk", ":callrecorder-sdk-shizuku"}, "Unexpected Gradle module."
    assert isinstance(item.get("dependencies"), list), "Dependency metadata must be an array."
    assert all(isinstance(dep, str) and dep and not dep.startswith("/") for dep in item["dependencies"]), "Invalid dependency metadata."
manifest = json.loads((root / manifest_name).read_text(encoding="utf-8"))
validate_release_manifest(manifest)
assert manifest["productId"] == "android-sdk" and manifest["channel"] == "public-sdk", "Wrong release product/channel."
assert manifest["productVersion"] == version and manifest["releaseTag"] == f"sdk-v{version}", "SDK common release identity mismatch."
assert manifest["source"]["repository"] == "mojtaba-arvin/android-sim-call-recorder", "Unexpected SDK source repository."
assert manifest["source"]["androidSha"] == source_sha, "Common manifest source SHA mismatch."
assert manifest["compatibility"]["minSdk"] == metadata["min_sdk"], "Common manifest minSdk mismatch."
assert manifest["compatibility"]["coreSdkVersion"] == version and manifest["compatibility"]["shizukuSdkVersion"] == version, "SDK compatibility versions mismatch."
expected = {"core-aar": core, "shizuku-aar": shizuku}
actual = {item["role"]: item["fileName"] for item in manifest["artifacts"]}
assert actual == expected, "Common manifest artifact roles/files mismatch."
verify_artifact_files(manifest, root)
PY
[[ "$(wc -l < "$asset_dir/$checksums" | tr -d ' ')" == "4" ]] || { echo "SHA256SUMS.txt must contain exactly four entries." >&2; exit 1; }
expected_checksum_names="$(printf '%s\n' "$core" "$shizuku" "$metadata" "$release_manifest" | sort)"
actual_checksum_names="$(awk 'NF == 2 { print $2 }' "$asset_dir/$checksums" | sort)"
[[ "$actual_checksum_names" == "$expected_checksum_names" ]] || { echo "SHA256SUMS.txt must cover each AAR and both manifests exactly once." >&2; exit 1; }
(cd "$asset_dir" && sha256sum --check --strict "$checksums")
