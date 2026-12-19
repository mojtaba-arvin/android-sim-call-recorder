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
manifest="SHA256SUMS.txt"
expected_sorted="$(printf '%s\n' "$core" "$shizuku" "$metadata" "$manifest" | sort)"
actual_sorted="$(find "$asset_dir" -mindepth 1 -maxdepth 1 -printf '%f\n' | sort)"
[[ "$actual_sorted" == "$expected_sorted" ]] || { echo "Release bundle must contain exactly two versioned AARs, SDK-ARTIFACTS.json and SHA256SUMS.txt." >&2; exit 1; }
for file in "$core" "$shizuku" "$metadata" "$manifest"; do
  [[ ! -L "$asset_dir/$file" && -s "$asset_dir/$file" ]] || { echo "Required release asset is empty, missing or symlinked: $file" >&2; exit 1; }
done
python3 - "$asset_dir/$metadata" "$version" "$source_sha" "$core" "$shizuku" <<'PY'
import json, pathlib, sys
path, version, source_sha, core, shizuku = sys.argv[1:]
data = json.loads(pathlib.Path(path).read_text(encoding="utf-8"))
assert data.get("schema_version") == 1, "Unsupported SDK artifact metadata schema."
assert data.get("sdk_version") == version, "SDK metadata version mismatch."
assert data.get("source_sha") == source_sha, "SDK metadata source SHA mismatch."
assert data.get("min_sdk") == 24, "Unexpected SDK minSdk."
assert isinstance(data.get("artifacts"), list) and len(data["artifacts"]) == 2, "Exactly two artifact records required."
by_id = {item.get("id"): item for item in data["artifacts"]}
assert set(by_id) == {"core", "shizuku"}, "Core and Shizuku artifact records are required."
assert by_id["core"].get("file") == core and by_id["core"].get("optional") is False, "Core artifact metadata mismatch."
assert by_id["shizuku"].get("file") == shizuku and by_id["shizuku"].get("optional") is True, "Shizuku artifact metadata mismatch."
assert "core" in by_id["shizuku"].get("requires", []), "Shizuku artifact must declare the core artifact dependency."
for item in by_id.values():
    assert item.get("module") in {":callrecorder-sdk", ":callrecorder-sdk-shizuku"}, "Unexpected Gradle module."
    assert isinstance(item.get("dependencies"), list), "Dependency metadata must be an array."
    assert all(isinstance(dep, str) and dep and not dep.startswith("/") for dep in item["dependencies"]), "Invalid dependency metadata."
PY
[[ "$(wc -l < "$asset_dir/$manifest" | tr -d ' ')" == "3" ]] || { echo "SHA256SUMS.txt must contain exactly three entries." >&2; exit 1; }
expected_checksum_names="$(printf '%s\n' "$core" "$shizuku" "$metadata" | sort)"
actual_checksum_names="$(awk 'NF == 2 { print $2 }' "$asset_dir/$manifest" | sort)"
[[ "$actual_checksum_names" == "$expected_checksum_names" ]] || { echo "SHA256SUMS.txt must cover each AAR and metadata file exactly once." >&2; exit 1; }
(cd "$asset_dir" && sha256sum --check --strict "$manifest")
