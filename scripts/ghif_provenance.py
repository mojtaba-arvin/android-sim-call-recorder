#!/usr/bin/env python3
"""Create verifiable provenance for a Ghif profile-driven Android debug APK."""

from __future__ import annotations

import hashlib
import json
import os
import re
import shutil
import subprocess
from pathlib import Path


class ProvenanceError(ValueError):
    """The built APK or one of its declared inputs does not match provenance."""


def sha256(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def read_toolchain(repository_root: Path) -> dict[str, str]:
    wrapper = (repository_root / "gradle/wrapper/gradle-wrapper.properties").read_text(encoding="utf-8")
    versions = (repository_root / "gradle/libs.versions.toml").read_text(encoding="utf-8")
    app_build = (repository_root / "app/build.gradle.kts").read_text(encoding="utf-8")
    wrapper_match = re.search(r"gradle-([0-9]+(?:\.[0-9]+)+)-bin\.zip", wrapper)
    agp_match = re.search(r'^agp\s*=\s*"([^"]+)"', versions, re.MULTILINE)
    kotlin_match = re.search(r'^kotlin\s*=\s*"([^"]+)"', versions, re.MULTILINE)
    compile_match = re.search(r"version\s*=\s*release\((\d+)\)\s*\{\s*minorApiLevel\s*=\s*(\d+)", app_build)
    if not all((wrapper_match, agp_match, kotlin_match, compile_match)):
        raise ProvenanceError("The checked-in Android build toolchain versions could not be resolved.")
    java = subprocess.run(
        ["java", "-version"],
        check=False,
        capture_output=True,
        text=True,
    )
    java_text = java.stderr + java.stdout
    java_match = re.search(r'version\s+"(\d+)(?:\.[^"]*)?"', java_text)
    if java.returncode != 0 or not java_match:
        raise ProvenanceError("The active Java toolchain version could not be resolved.")
    sdk_root_value = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk_root_value:
        raise ProvenanceError("ANDROID_HOME or ANDROID_SDK_ROOT is required to identify the installed Android SDK.")
    sdk_root = Path(sdk_root_value)
    platform_id = f"android-{compile_match.group(1)}.{compile_match.group(2)}"
    platform_properties = sdk_root / "platforms" / platform_id / "source.properties"
    build_tools_properties = sdk_root / "build-tools" / "37.0.0" / "source.properties"
    if not platform_properties.is_file() or not build_tools_properties.is_file():
        raise ProvenanceError("The installed Android platform or build-tools package metadata is missing.")

    def package_revision(path: Path) -> str:
        match = re.search(r"^Pkg[.]Revision *= *([^\s]+)", path.read_text(encoding="utf-8"), re.MULTILINE)
        if not match:
            raise ProvenanceError(f"Android SDK package revision is missing from {path.name}.")
        return match.group(1).strip()

    return {
        "gradle": wrapper_match.group(1),
        "agp": agp_match.group(1),
        "kotlin": kotlin_match.group(1),
        "jdkMajor": java_match.group(1),
        "compileSdk": f"{compile_match.group(1)}.{compile_match.group(2)}",
        "androidPlatformRevision": package_revision(platform_properties),
        "androidBuildToolsRevision": package_revision(build_tools_properties),
    }



def parse_aapt_badging(output: str) -> dict[str, str]:
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']*)'", output, re.MULTILINE)
    label = re.search(r"^application-label:'([^']*)'", output, re.MULTILINE)
    if not package or not label or not label.group(1):
        raise ProvenanceError("aapt did not report a package identity and application label.")
    return {
        "applicationId": package.group(1),
        "versionCode": package.group(2),
        "versionName": package.group(3),
        "applicationLabel": label.group(1),
    }


def inspect_apk_badging(apk_path: Path, expected_application_id: str) -> dict[str, str]:
    sdk_root_value = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not sdk_root_value:
        raise ProvenanceError("ANDROID_HOME or ANDROID_SDK_ROOT is required to inspect the APK package metadata.")
    aapt = Path(sdk_root_value) / "build-tools" / "37.0.0" / "aapt"
    if not aapt.is_file():
        raise ProvenanceError("The installed Android build-tools aapt executable is missing.")
    result = subprocess.run([str(aapt), "dump", "badging", str(apk_path)], check=False, capture_output=True, text=True)
    if result.returncode != 0:
        raise ProvenanceError("aapt could not inspect the built Ghif APK.")
    metadata = parse_aapt_badging(result.stdout)
    if metadata["applicationId"] != expected_application_id:
        raise ProvenanceError("APK package identity does not match the pinned Ghif profile.")
    return metadata

def build_manifest(
    *,
    android_source_commit: str,
    ghif_repository: str,
    ghif_commit: str,
    profile_path: str,
    profile_bytes: bytes,
    profile: dict,
    archive_bytes: bytes,
    apk_path: Path,
    output_metadata_path: Path,
    toolchain: dict[str, str],
    capability_catalog_bytes: bytes,
    capability_profile_path: str,
    capability_profile_bytes: bytes,
    capability_profile: dict,
) -> dict:
    if not re.fullmatch(r"[0-9a-f]{40}", android_source_commit):
        raise ProvenanceError("Android source commit must be a full immutable Git SHA.")
    if not re.fullmatch(r"[0-9a-f]{40}", ghif_commit):
        raise ProvenanceError("Ghif source commit must be a full immutable Git SHA.")
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", ghif_repository):
        raise ProvenanceError("Ghif repository must use owner/name form.")
    if (
        not isinstance(capability_profile_path, str)
        or not capability_profile_path
        or capability_profile_path.startswith("/")
        or "\\" in capability_profile_path
        or ".." in capability_profile_path.split("/")
    ):
        raise ProvenanceError("The Android capability profile path must be a safe repository-relative path.")
    try:
        decoded_capability_profile = json.loads(capability_profile_bytes.decode("utf-8"))
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ProvenanceError("The pinned Android capability profile bytes are not valid UTF-8 JSON.") from exc
    if decoded_capability_profile != capability_profile:
        raise ProvenanceError("The parsed Android capability profile does not match the pinned profile bytes.")
    if capability_profile.get("brandId") != "ghif" or not re.fullmatch(
        r"[0-9]{4}\.[0-9]{2}\.[0-9]+", str(capability_profile.get("capabilityRevision", ""))
    ):
        raise ProvenanceError("The Android capability profile identity or revision is invalid.")
    expected_archive_digest = profile["assets"]["android"]["sha256"]
    shizuku_profile = capability_profile.get("capabilities", {}).get("shizuku")
    if (
        capability_profile.get("schemaVersion") != "ghif.android-capabilities/v1"
        or capability_profile.get("brandProfileRevision") != profile.get("profileRevision")
        or not isinstance(shizuku_profile, dict)
        or type(shizuku_profile.get("packaged")) is not bool
        or shizuku_profile.get("runtimeOptInRequired") is not True
        or shizuku_profile.get("packaged") is not True
    ):
        raise ProvenanceError("The pinned Android capability profile is invalid or does not select the supported Shizuku packaging mode.")
    if sha256(archive_bytes) != expected_archive_digest:
        raise ProvenanceError("The Android archive bytes do not match the pinned profile digest.")
    if not apk_path.is_file() or apk_path.stat().st_size == 0:
        raise ProvenanceError("The Ghif APK is missing or empty.")
    try:
        output_metadata = json.loads(output_metadata_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ProvenanceError("The AGP APK output metadata is missing or invalid.") from exc
    elements = output_metadata.get("elements")
    if output_metadata.get("variantName") != "ghifDebug" or not isinstance(elements, list) or len(elements) != 1:
        raise ProvenanceError("AGP metadata must describe exactly one ghifDebug APK output.")
    element = elements[0]
    if element.get("outputFile") != apk_path.name:
        raise ProvenanceError("AGP output metadata does not identify the expected Ghif APK.")
    application_id = output_metadata.get("applicationId")
    if application_id != profile["platforms"]["android"]["applicationId"]:
        raise ProvenanceError("APK application ID does not match the pinned Ghif profile.")
    package_metadata = inspect_apk_badging(apk_path, application_id)
    if package_metadata["applicationLabel"] != profile["displayName"]:
        raise ProvenanceError("APK application label does not match the pinned Ghif profile.")
    if package_metadata["versionCode"] != str(element.get("versionCode")) or package_metadata["versionName"] != str(element.get("versionName")):
        raise ProvenanceError("APK package version metadata does not match the AGP output metadata.")
    features = profile["features"]
    apk_bytes = apk_path.read_bytes()
    return {
        "schemaVersion": "android.ghif-apk-provenance/v3",
        "androidSource": {
            "repository": "mojtaba-arvin/android-sim-call-recorder",
            "commit": android_source_commit,
        },
        "ghifSource": {
            "repository": ghif_repository,
            "commit": ghif_commit,
            "profilePath": profile_path,
            "profileSchemaVersion": profile["schemaVersion"],
            "profileRevision": profile["profileRevision"],
            "profileSha256": sha256(profile_bytes),
            "androidArchivePath": profile["assets"]["android"]["archivePath"],
            "androidArchiveSha256": expected_archive_digest,
            "androidCapabilityProfile": {
                "path": capability_profile_path,
                "schemaVersion": capability_profile["schemaVersion"],
                "capabilityRevision": capability_profile["capabilityRevision"],
                "brandProfileRevision": capability_profile["brandProfileRevision"],
                "sha256": sha256(capability_profile_bytes),
            },
        },
        "capabilityCatalog": {
            "path": "config/android-capability-matrix.json",
            "schemaVersion": "android.capability-catalog/v1",
            "sha256": sha256(capability_catalog_bytes),
        },
        "capabilities": {
            "coreRecording": {"packaged": True, "runtimeEnabled": "consent-permission-and-provider-gated"},
            "shizukuIntegration": {"packaged": shizuku_profile["packaged"], "runtimeEnabled": "user-authorized"},
            "ghifIdentityDevice": {"packaged": True, "runtimeEnabled": features["identityDevice"]},
            "telemetry": {"packaged": True, "runtimeEnabled": False},
            "push": {"packaged": False, "runtimeEnabled": False},
            "remoteVault": {"packaged": False, "runtimeEnabled": False},
        },
        "variant": output_metadata["variantName"],
        "applicationId": application_id,
        "applicationLabel": package_metadata["applicationLabel"],
        "displayName": profile["displayName"],
        "versionCode": int(package_metadata["versionCode"]),
        "versionName": element.get("versionName"),
        "buildIdentity": {
            "product": "ghif-android",
            "identifier": f"ghif-android-{package_metadata['versionName']}",
            "androidSourceSha": android_source_commit,
            "ghifCommit": ghif_commit,
            "brandProfileRevision": profile["profileRevision"],
            "capabilityProfileRevision": capability_profile["capabilityRevision"],
            "versionName": package_metadata["versionName"],
            "versionCode": int(package_metadata["versionCode"]),
        },
        "toolchain": dict(sorted(toolchain.items())),
        "apk": {
            "fileName": apk_path.name,
            "sizeBytes": len(apk_bytes),
            "sha256": sha256(apk_bytes),
        },
    }


def verify_artifact_bundle(output: Path) -> dict:
    manifest_path = output / "provenance.json"
    try:
        manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    except (OSError, json.JSONDecodeError) as exc:
        raise ProvenanceError("The provenance manifest is missing or invalid.") from exc
    if not isinstance(manifest, dict) or manifest.get("schemaVersion") != "android.ghif-apk-provenance/v3":
        raise ProvenanceError("The provenance manifest schema is missing or unsupported.")
    identity = manifest.get("buildIdentity")
    ghif_source = manifest.get("ghifSource", {})
    capability_profile = ghif_source.get("androidCapabilityProfile", {})
    if (
        not isinstance(identity, dict)
        or identity.get("product") != "ghif-android"
        or identity.get("identifier") != f"ghif-android-{manifest.get('versionName')}"
        or identity.get("androidSourceSha") != manifest.get("androidSource", {}).get("commit")
        or identity.get("ghifCommit") != ghif_source.get("commit")
        or identity.get("brandProfileRevision") != ghif_source.get("profileRevision")
        or identity.get("capabilityProfileRevision") != capability_profile.get("capabilityRevision")
        or identity.get("versionName") != manifest.get("versionName")
        or identity.get("versionCode") != manifest.get("versionCode")
    ):
        raise ProvenanceError("The deterministic Ghif build identity is missing or inconsistent.")
    apk = manifest.get("apk")
    if not isinstance(apk, dict):
        raise ProvenanceError("The provenance manifest APK record is missing.")
    file_name = apk.get("fileName")
    if not isinstance(file_name, str) or not file_name or Path(file_name).name != file_name or file_name in {".", ".."}:
        raise ProvenanceError("The provenance manifest APK filename is unsafe.")
    apk_path = output / file_name
    if not apk_path.is_file() or apk_path.stat().st_size <= 0:
        raise ProvenanceError("The provenance bundle APK is missing or empty.")
    apk_bytes = apk_path.read_bytes()
    actual_digest = sha256(apk_bytes)
    if apk.get("sizeBytes") != len(apk_bytes) or apk.get("sha256") != actual_digest:
        raise ProvenanceError("The provenance manifest does not match the bundled APK bytes.")
    sums_path = output / "SHA256SUMS.txt"
    try:
        sums = sums_path.read_text(encoding="ascii")
    except (OSError, UnicodeDecodeError) as exc:
        raise ProvenanceError("The provenance checksum file is missing or invalid.") from exc
    if sums != f"{actual_digest}  {file_name}\n":
        raise ProvenanceError("The provenance checksum file does not exactly match the bundled APK.")
    catalog = manifest.get("capabilityCatalog")
    if not isinstance(catalog, dict) or catalog.get("schemaVersion") != "android.capability-catalog/v1":
        raise ProvenanceError("The Android capability catalog binding is missing from provenance.")
    if not isinstance(catalog.get("sha256"), str) or not re.fullmatch(r"[0-9a-f]{64}", catalog["sha256"]):
        raise ProvenanceError("The Android capability catalog digest in provenance is invalid.")
    capability_profile = manifest.get("ghifSource", {}).get("androidCapabilityProfile")
    if (
        not isinstance(capability_profile, dict)
        or capability_profile.get("schemaVersion") != "ghif.android-capabilities/v1"
        or not isinstance(capability_profile.get("sha256"), str)
        or not re.fullmatch(r"[0-9a-f]{64}", capability_profile["sha256"])
        or capability_profile.get("brandProfileRevision") != manifest.get("ghifSource", {}).get("profileRevision")
        or not isinstance(capability_profile.get("path"), str)
        or capability_profile["path"].startswith("/")
        or "\\" in capability_profile["path"]
        or ".." in capability_profile["path"].split("/")
        or not re.fullmatch(r"[0-9]{4}\.[0-9]{2}\.[0-9]+", str(capability_profile.get("capabilityRevision", "")))
    ):
        raise ProvenanceError("The Android capability profile binding is missing or inconsistent in provenance.")
    shizuku = manifest.get("capabilities", {}).get("shizukuIntegration")
    if not isinstance(shizuku, dict) or shizuku.get("packaged") is not True or shizuku.get("runtimeEnabled") != "user-authorized":
        raise ProvenanceError("The packaged Shizuku capability must remain user-authorized in provenance.")
    serialized = json.dumps(manifest, sort_keys=True)
    if any(secret in serialized.lower() for secret in ("access_token", "refresh_token", "private_key", "keystore_password")):
        raise ProvenanceError("The provenance manifest contains a forbidden credential field.")
    if re.search(r'(?<![A-Za-z0-9])/(?:home|Users|private|tmp)/', serialized):
        raise ProvenanceError("The provenance manifest contains a machine-specific absolute path.")
    return manifest


def write_artifacts(repository_root: Path, apk_path: Path, manifest: dict) -> Path:
    output = repository_root / "build" / "ghif-debug-artifact"
    if output.exists():
        shutil.rmtree(output)
    output.mkdir(parents=True)
    shutil.copyfile(apk_path, output / apk_path.name)
    (output / "provenance.json").write_text(
        json.dumps(manifest, indent=2, sort_keys=True) + "\n",
        encoding="utf-8",
    )
    (output / "SHA256SUMS.txt").write_text(
        f"{manifest['apk']['sha256']}  {apk_path.name}\n",
        encoding="utf-8",
    )
    verify_artifact_bundle(output)
    return output
