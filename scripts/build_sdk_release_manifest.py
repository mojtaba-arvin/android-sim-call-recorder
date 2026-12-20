#!/usr/bin/env python3
"""Build the common release envelope for the exact SDK AAR candidate bytes."""

from __future__ import annotations

import argparse
import json
from pathlib import Path
import sys

REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
if str(REPOSITORY_ROOT) not in sys.path:
    sys.path.insert(0, str(REPOSITORY_ROOT))

if __package__:
    from .android_release_manifest import (
        artifact_entry,
        build_release_manifest,
        validate_release_manifest,
        verify_artifact_files,
        write_release_manifest,
    )
    from .sdk_release_version import validate_sdk_tag
else:
    from android_release_manifest import (
        artifact_entry,
        build_release_manifest,
        validate_release_manifest,
        verify_artifact_files,
        write_release_manifest,
    )
    from sdk_release_version import validate_sdk_tag


def build(args: argparse.Namespace) -> dict:
    version = validate_sdk_tag(args.release_tag)
    if version != args.version:
        raise ValueError("SDK release tag and requested product version do not match.")
    if len(args.source_sha) != 40 or any(ch not in "0123456789abcdef" for ch in args.source_sha):
        raise ValueError("SDK source must be a full lowercase Git SHA.")
    root = args.asset_dir.resolve(strict=True)
    metadata_path = root / "SDK-ARTIFACTS.json"
    metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
    if metadata.get("schema_version") != 1 or metadata.get("sdk_version") != version:
        raise ValueError("SDK product metadata schema/version mismatch.")
    if metadata.get("source_sha") != args.source_sha:
        raise ValueError("SDK product metadata source SHA mismatch.")
    if metadata.get("min_sdk") != 24:
        raise ValueError("Unexpected SDK minSdk.")
    records = metadata.get("artifacts")
    if (
        not isinstance(records, list)
        or len(records) != 2
        or any(not isinstance(item, dict) for item in records)
        or {item.get("id") for item in records} != {"core", "shizuku"}
    ):
        raise ValueError("SDK product metadata must declare exactly one Core and one Shizuku artifact.")
    by_id = {item["id"]: item for item in records}
    if by_id["core"].get("optional") is not False or by_id["shizuku"].get("optional") is not True:
        raise ValueError("SDK Core must be required and Shizuku must be optional.")
    if by_id["core"].get("requires") != []:
        raise ValueError("Core artifact must not require optional Shizuku.")
    if by_id["shizuku"].get("requires") != ["core"]:
        raise ValueError("Shizuku artifact must require the matching Core artifact.")
    expected_files = {
        "core": f"callrecorder-sdk-{version}.aar",
        "shizuku": f"callrecorder-sdk-shizuku-{version}.aar",
    }
    if any(by_id[key].get("file") != expected for key, expected in expected_files.items()):
        raise ValueError("SDK AAR filenames must match the immutable SemVer product version.")
    for item in records:
        name = item.get("file")
        if not isinstance(name, str) or Path(name).name != name:
            raise ValueError("SDK artifact metadata contains an unsafe filename.")
        if not (root / name).is_file():
            raise ValueError(f"SDK artifact is missing: {name}")
    toolchain = metadata.get("toolchain", {})
    expected_toolchain = {
        "jdk": args.jdk,
        "gradle_wrapper": args.gradle,
        "android_gradle_plugin": args.agp,
        "kotlin": args.kotlin,
        "ksp": args.ksp,
        "compile_sdk": args.compile_sdk,
    }
    if not isinstance(toolchain, dict) or any(toolchain.get(key) != value for key, value in expected_toolchain.items()):
        raise ValueError("SDK product metadata toolchain does not match the verified build toolchain.")
    manifest = build_release_manifest(
        product_id="android-sdk",
        product_version=version,
        release_tag=args.release_tag,
        source={"repository": "mojtaba-arvin/android-sim-call-recorder", "androidSha": args.source_sha},
        artifacts=[
            artifact_entry(root / by_id["core"]["file"], "core-aar", "application/java-archive"),
            artifact_entry(root / by_id["shizuku"]["file"], "shizuku-aar", "application/java-archive"),
        ],
        provenance={
            "workflowRunId": args.workflow_run_id,
            "runAttempt": args.run_attempt,
            "sourceRef": args.release_tag,
            "toolchain": {
                "jdk": args.jdk,
                "gradle": args.gradle,
                "androidGradlePlugin": args.agp,
                "kotlin": args.kotlin,
                "ksp": args.ksp,
                "compileSdk": args.compile_sdk,
                "buildTools": args.build_tools,
            },
        },
        compatibility={
            "minSdk": metadata["min_sdk"],
            "coreSdkVersion": version,
            "shizukuSdkVersion": version,
        },
    )
    output = root / "release-manifest.json"
    if args.verify:
        existing = json.loads(output.read_text(encoding="utf-8"))
        validate_release_manifest(existing)
        if existing != manifest:
            raise ValueError("Downloaded SDK common release manifest does not match the AAR and metadata bytes.")
    else:
        write_release_manifest(output, manifest)
    verify_artifact_files(manifest, root)
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--asset-dir", type=Path, required=True)
    parser.add_argument("--release-tag", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--source-sha", required=True)
    parser.add_argument("--workflow-run-id", type=int, required=True)
    parser.add_argument("--run-attempt", type=int, required=True)
    parser.add_argument("--jdk", required=True)
    parser.add_argument("--gradle", required=True)
    parser.add_argument("--agp", required=True)
    parser.add_argument("--kotlin", required=True)
    parser.add_argument("--ksp", required=True)
    parser.add_argument("--compile-sdk", required=True)
    parser.add_argument("--build-tools", required=True)
    parser.add_argument("--verify", action="store_true")
    args = parser.parse_args()
    try:
        manifest = build(args)
    except (OSError, ValueError, KeyError, json.JSONDecodeError) as error:
        parser.error(str(error))
    print(json.dumps(manifest, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
