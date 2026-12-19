#!/usr/bin/env python3
"""Build or verify the common release envelope for a pinned Ghif APK."""

from __future__ import annotations

import argparse
import json
import re
from pathlib import Path
import sys

REPOSITORY_ROOT = Path(__file__).resolve().parents[1]
if str(REPOSITORY_ROOT) not in sys.path:
    sys.path.insert(0, str(REPOSITORY_ROOT))

from scripts.android_release_manifest import artifact_entry, build_release_manifest, validate_release_manifest, verify_artifact_files, write_release_manifest
from scripts.ghif_release_identity import verify_manifest


def build(args: argparse.Namespace) -> dict:
    root = args.asset_dir.resolve(strict=True)
    provenance = json.loads((root / "provenance.json").read_text(encoding="utf-8"))
    if not isinstance(provenance, dict):
        raise ValueError("Ghif provenance must be a JSON object.")
    android_source = provenance.get("androidSource")
    ghif_source = provenance.get("ghifSource")
    if not isinstance(android_source, dict) or not isinstance(ghif_source, dict):
        raise ValueError("Ghif provenance must bind Android and Ghif source objects.")
    capability = ghif_source.get("androidCapabilityProfile")
    if not isinstance(capability, dict):
        raise ValueError("Ghif provenance must bind its immutable Android capability profile.")
    verify_manifest(args.release_tag, provenance)
    if android_source.get("repository") != "mojtaba-arvin/android-sim-call-recorder":
        raise ValueError("Ghif release provenance must identify the canonical Android repository.")
    if ghif_source.get("repository") != "mojtaba-arvin/ghif":
        raise ValueError("Ghif release provenance must identify the canonical Ghif repository.")
    if capability.get("brandProfileRevision") != ghif_source.get("profileRevision"):
        raise ValueError("Ghif capability profile must bind the same immutable brand profile revision.")
    if provenance.get("variant") != "ghifDebug":
        raise ValueError("Only the Ghif debug variant can produce a Ghif release manifest.")
    version_name = provenance.get("versionName")
    version_code = provenance.get("versionCode")
    build_identity = provenance.get("buildIdentity", {})
    if (
        not isinstance(version_name, str)
        or not isinstance(version_code, int)
        or isinstance(version_code, bool)
        or version_code <= 0
        or not isinstance(build_identity, dict)
        or build_identity.get("product") != "ghif-android"
        or build_identity.get("identifier") != f"ghif-android-{version_name}"
        or build_identity.get("versionName") != version_name
        or build_identity.get("versionCode") != version_code
        or build_identity.get("brandProfileRevision") != ghif_source.get("profileRevision")
        or build_identity.get("capabilityProfileRevision") != capability.get("capabilityRevision")
    ):
        raise ValueError("Ghif provenance must carry a consistent Ghif-only build identity and positive versionCode.")
    capabilities = provenance.get("capabilities")
    if not isinstance(capabilities, dict) or any(
        not isinstance(value, dict) or type(value.get("packaged")) is not bool
        for value in capabilities.values()
    ):
        raise ValueError("Ghif capability provenance must contain explicit packaged-state records.")
    for forbidden in ("telemetry", "push", "remoteVault"):
        entry = capabilities.get(forbidden)
        if not isinstance(entry, dict) or entry.get("runtimeEnabled") is not False:
            raise ValueError(f"Ghif release must keep {forbidden} runtime disabled.")
        if forbidden in ("push", "remoteVault") and entry.get("packaged") is not False:
            raise ValueError(f"Ghif release must keep {forbidden} absent from the APK.")
    apk_record = provenance.get("apk")
    if not isinstance(apk_record, dict):
        raise ValueError("Ghif APK provenance record is missing.")
    apk_name = apk_record.get("fileName")
    if not isinstance(apk_name, str) or Path(apk_name).name != apk_name:
        raise ValueError("Ghif APK filename is missing or unsafe.")
    apk = root / apk_name
    if not apk.is_file() or apk.is_symlink() or apk.stat().st_size <= 0:
        raise ValueError("Ghif APK candidate is missing, empty or symlinked.")
    if android_source.get("commit") != args.android_source_sha:
        raise ValueError("Ghif provenance Android source SHA does not match the checked-out release tag.")
    if apk_record.get("sizeBytes") != apk.stat().st_size or apk_record.get("sha256") != artifact_entry(apk, "ghif-debug-apk", "application/vnd.android.package-archive")["sha256"]:
        raise ValueError("Ghif APK provenance does not match the candidate APK bytes.")
    toolchain = provenance.get("toolchain")
    if not isinstance(toolchain, dict):
        raise ValueError("Ghif toolchain provenance is missing.")
    catalog = (Path.cwd() / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    ksp_match = re.search(r'^ksp\s*=\s*"([^"]+)"', catalog, re.MULTILINE)
    if not ksp_match:
        raise ValueError("The checked-in KSP version could not be resolved.")
    selected = sorted(
        name for name, value in capabilities.items()
        if isinstance(value, dict) and value.get("packaged") is True and value.get("runtimeEnabled") is not False
    )
    manifest = build_release_manifest(
        product_id="ghif-android",
        product_version=provenance["versionName"],
        release_tag=args.release_tag,
        source={
            "repository": android_source["repository"],
            "androidSha": android_source["commit"],
            "ghifRepository": ghif_source["repository"],
            "ghifSha": ghif_source["commit"],
            "brandProfileRevision": ghif_source["profileRevision"],
            "capabilityProfileRevision": capability["capabilityRevision"],
        },
        artifacts=[artifact_entry(apk, "ghif-debug-apk", "application/vnd.android.package-archive")],
        provenance={
            "workflowRunId": args.workflow_run_id,
            "runAttempt": args.run_attempt,
            "sourceRef": args.release_tag,
            "toolchain": {
                "jdk": toolchain["jdkMajor"],
                "gradle": toolchain["gradle"],
                "androidGradlePlugin": toolchain["agp"],
                "kotlin": toolchain["kotlin"],
                "ksp": ksp_match.group(1),
                "compileSdk": toolchain["compileSdk"],
                "buildTools": toolchain["androidBuildToolsRevision"],
            },
        },
        compatibility={
            "minSdk": 24,
            "appVersionName": provenance["versionName"],
            "appVersionCode": int(provenance["versionCode"]),
            "applicationId": provenance["applicationId"],
            "variant": provenance["variant"],
            "brandProfileRevision": ghif_source["profileRevision"],
            "capabilityProfileRevision": capability["capabilityRevision"],
            "capabilities": selected,
        },
    )
    verify_artifact_files(manifest, root)
    output = root / "release-manifest.json"
    if args.verify:
        existing = json.loads(output.read_text(encoding="utf-8"))
        validate_release_manifest(existing)
        if existing != manifest:
            raise ValueError("Downloaded common Ghif release manifest does not match the APK and provenance.")
    else:
        write_release_manifest(output, manifest)
    return manifest


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--asset-dir", type=Path, required=True)
    parser.add_argument("--release-tag", required=True)
    parser.add_argument("--android-source-sha", required=True)
    parser.add_argument("--workflow-run-id", type=int, required=True)
    parser.add_argument("--run-attempt", type=int, required=True)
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
