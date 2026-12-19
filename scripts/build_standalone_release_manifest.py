#!/usr/bin/env python3
"""Build or verify the common release envelope for a standalone debug APK."""

from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path
import sys

REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
if str(REPOSITORY_ROOT) not in sys.path:
    sys.path.insert(0, str(REPOSITORY_ROOT))

from scripts.android_app_release_version import parse_app_debug_tag
from scripts.android_release_manifest import artifact_entry, build_release_manifest, validate_release_manifest, verify_artifact_files, write_release_manifest


def build(args: argparse.Namespace) -> dict:
    version, code = parse_app_debug_tag(args.release_tag)
    root = args.asset_dir.resolve(strict=True)
    provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
    apk_name = "app-standalone-debug.apk"
    apk = root / apk_name
    if not apk.is_file() or apk.is_symlink() or apk.stat().st_size <= 0:
        raise ValueError("Standalone APK candidate is missing, empty or symlinked.")
    if provenance.get("schemaVersion") != "android.standalone-debug-release/v1":
        raise ValueError("Unsupported standalone APK provenance schema.")
    expected = {
        "releaseTag": args.release_tag,
        "sourceCommit": args.source_sha,
        "versionName": version,
        "versionCode": code,
        "variant": "standaloneDebug",
        "applicationId": "com.mojtaba.simcallrecorder",
        "channel": "debug-test",
        "signing": "debug-only-not-production-signed",
    }
    for field, value in expected.items():
        if provenance.get(field) != value:
            raise ValueError(f"Standalone APK provenance mismatch: {field}.")
    apk_record = provenance.get("apk", {})
    if apk_record.get("fileName") != apk_name or apk_record.get("sizeBytes") != apk.stat().st_size or apk_record.get("sha256") != hashlib.sha256(apk.read_bytes()).hexdigest():
        raise ValueError("Standalone APK provenance size, digest or filename mismatch.")
    manifest = build_release_manifest(
        product_id="android-standalone-host",
        product_version=version,
        release_tag=args.release_tag,
        source={"repository": "mojtaba-arvin/android-sim-call-recorder", "androidSha": args.source_sha},
        artifacts=[artifact_entry(apk, "standalone-debug-apk", "application/vnd.android.package-archive")],
        provenance={
            "workflowRunId": int(provenance["workflowRunId"]),
            "runAttempt": int(provenance["workflowRunAttempt"]),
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
            "minSdk": 24,
            "appVersionName": version,
            "appVersionCode": code,
            "applicationId": "com.mojtaba.simcallrecorder",
            "variant": "standaloneDebug",
        },
    )
    verify_artifact_files(manifest, root)
    output = root / "release-manifest.json"
    if args.verify:
        existing = json.loads(output.read_text(encoding="utf-8"))
        validate_release_manifest(existing)
        if existing != manifest:
            raise ValueError("Downloaded common release manifest does not match the APK and provenance bytes.")
    else:
        write_release_manifest(output, manifest)
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--asset-dir", type=Path, required=True)
    parser.add_argument("--release-tag", required=True)
    parser.add_argument("--source-sha", required=True)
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
