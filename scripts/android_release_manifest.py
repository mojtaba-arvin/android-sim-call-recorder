#!/usr/bin/env python3
"""Build and validate the shared envelope for Android release artifacts."""

from __future__ import annotations

import hashlib
import json
import re
from pathlib import Path
from typing import Any


SCHEMA_VERSION = "android.release-manifest/v1"
PRODUCT_CHANNELS = {
    "android-sdk": "public-sdk",
    "android-standalone-host": "debug-test",
    "ghif-android": "debug-test",
}
PRODUCT_ROLES = {
    "android-sdk": {"core-aar", "shizuku-aar"},
    "android-standalone-host": {"standalone-debug-apk"},
    "ghif-android": {"ghif-debug-apk"},
}
SHA40 = re.compile(r"^[0-9a-f]{40}$")
SHA64 = re.compile(r"^[0-9a-f]{64}$")
SAFE_NAME = re.compile(r"^[A-Za-z0-9._-]+$")
REPOSITORY = re.compile(r"^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
ALLOWED_TOOLCHAIN = {"jdk", "gradle", "androidGradlePlugin", "kotlin", "ksp", "compileSdk", "buildTools", "ndk"}
ALLOWED_COMPATIBILITY = {
    "minSdk", "maxSdk", "compileSdk", "appVersionCode", "appVersionName", "applicationId", "variant",
    "coreSdkVersion", "shizukuSdkVersion", "brandProfileRevision",
    "capabilityProfileRevision", "capabilities",
}


class ReleaseManifestError(ValueError):
    """Raised when a release manifest is incomplete or inconsistent."""


def artifact_entry(path: Path, role: str, media_type: str) -> dict[str, Any]:
    if role not in {"core-aar", "shizuku-aar", "standalone-debug-apk", "ghif-debug-apk"}:
        raise ReleaseManifestError(f"Unsupported artifact role: {role}")
    if path.is_symlink() or not path.is_file() or path.name in {"", ".", ".."} or not SAFE_NAME.fullmatch(path.name):
        raise ReleaseManifestError(f"Artifact path is missing or unsafe: {path}")
    data = path.read_bytes()
    if not data:
        raise ReleaseManifestError(f"Artifact is empty: {path.name}")
    return {
        "role": role,
        "fileName": path.name,
        "mediaType": media_type,
        "sizeBytes": len(data),
        "sha256": hashlib.sha256(data).hexdigest(),
    }


def validate_release_manifest(manifest: dict[str, Any]) -> None:
    if not isinstance(manifest, dict):
        raise ReleaseManifestError("Release manifest must be a JSON object.")
    required = {
        "schemaVersion", "productId", "channel", "productVersion", "releaseTag",
        "source", "artifacts", "provenance", "compatibility",
    }
    if set(manifest) != required:
        raise ReleaseManifestError("Release manifest has missing or unknown top-level fields.")
    product = manifest["productId"]
    if not isinstance(product, str) or product not in PRODUCT_CHANNELS:
        raise ReleaseManifestError("Unknown Android release productId.")
    if manifest["schemaVersion"] != SCHEMA_VERSION:
        raise ReleaseManifestError("Unsupported Android release manifest schema.")
    if manifest["channel"] != PRODUCT_CHANNELS[product]:
        raise ReleaseManifestError("Release channel does not match product identity.")
    for field in ("productVersion", "releaseTag"):
        value = manifest[field]
        if not isinstance(value, str) or not value or len(value) > 256:
            raise ReleaseManifestError(f"Invalid {field}.")
    if not re.fullmatch(r"[A-Za-z0-9._+-]+", manifest["releaseTag"]):
        raise ReleaseManifestError("Release tag contains unsafe characters.")

    source = manifest["source"]
    expected_source_fields = {"repository", "androidSha"}
    if product == "ghif-android":
        expected_source_fields |= {"ghifRepository", "ghifSha", "brandProfileRevision", "capabilityProfileRevision"}
    if not isinstance(source, dict) or set(source) != expected_source_fields:
        raise ReleaseManifestError("Release source fields are missing or unknown.")
    if not isinstance(source.get("repository"), str) or not REPOSITORY.fullmatch(source["repository"]):
        raise ReleaseManifestError("Release source repository must use owner/repository form.")
    if not SHA40.fullmatch(str(source.get("androidSha", ""))):
        raise ReleaseManifestError("Android source must be pinned to a full Git SHA.")
    if product == "ghif-android":
        if not isinstance(source.get("ghifRepository"), str) or not REPOSITORY.fullmatch(source["ghifRepository"]) or not SHA40.fullmatch(str(source.get("ghifSha", ""))):
            raise ReleaseManifestError("Ghif releases must pin the Ghif repository and full commit SHA.")
        for field in ("brandProfileRevision", "capabilityProfileRevision"):
            if not isinstance(source.get(field), str) or not re.fullmatch(r"[0-9]{4}\.[0-9]{2}\.[0-9]+", source[field]):
                raise ReleaseManifestError(f"Ghif release requires a valid {field}.")

    artifacts = manifest["artifacts"]
    if not isinstance(artifacts, list) or not artifacts:
        raise ReleaseManifestError("At least one release artifact is required.")
    roles, names = [], []
    for artifact in artifacts:
        if not isinstance(artifact, dict) or set(artifact) != {"role", "fileName", "mediaType", "sizeBytes", "sha256"}:
            raise ReleaseManifestError("Artifact entries must contain exactly role, fileName, mediaType, sizeBytes and sha256.")
        role, name = artifact["role"], artifact["fileName"]
        if not isinstance(role, str) or role not in PRODUCT_ROLES[product]:
            raise ReleaseManifestError("Artifact role does not belong to this product.")
        if not isinstance(name, str) or name in {"", ".", ".."} or not SAFE_NAME.fullmatch(name):
            raise ReleaseManifestError("Artifact filename is unsafe.")
        if not isinstance(artifact["mediaType"], str) or not re.fullmatch(r"[a-z0-9.+-]+/[a-z0-9.+-]+", artifact["mediaType"]):
            raise ReleaseManifestError("Artifact media type must be a canonical MIME type.")
        if not isinstance(artifact["sizeBytes"], int) or isinstance(artifact["sizeBytes"], bool) or artifact["sizeBytes"] <= 0:
            raise ReleaseManifestError("Artifact sizeBytes must be a positive integer.")
        if not SHA64.fullmatch(str(artifact["sha256"])):
            raise ReleaseManifestError("Artifact SHA-256 must contain 64 lowercase hexadecimal characters.")
        roles.append(role)
        names.append(name)
    if len(roles) != len(set(roles)) or len(names) != len(set(names)):
        raise ReleaseManifestError("Artifact roles and filenames must be unique.")
    if set(roles) != PRODUCT_ROLES[product]:
        raise ReleaseManifestError("Release artifact set is incomplete for the selected product.")

    provenance = manifest["provenance"]
    if not isinstance(provenance, dict) or set(provenance) != {"workflowRunId", "runAttempt", "sourceRef", "toolchain"}:
        raise ReleaseManifestError("Release provenance fields are incomplete or unknown.")
    for field in ("workflowRunId", "runAttempt"):
        if not isinstance(provenance[field], int) or isinstance(provenance[field], bool) or provenance[field] <= 0:
            raise ReleaseManifestError(f"{field} must be a positive integer.")
    if not isinstance(provenance["sourceRef"], str) or provenance["sourceRef"] != manifest["releaseTag"]:
        raise ReleaseManifestError("Provenance sourceRef must equal the immutable release tag.")
    toolchain = provenance["toolchain"]
    if not isinstance(toolchain, dict) or not toolchain or not set(toolchain).issubset(ALLOWED_TOOLCHAIN):
        raise ReleaseManifestError("Toolchain provenance contains missing or unsafe fields.")
    if any(not isinstance(value, (str, int)) or isinstance(value, bool) for value in toolchain.values()):
        raise ReleaseManifestError("Toolchain values must be strings or integers.")
    compatibility = manifest["compatibility"]
    if not isinstance(compatibility, dict) or not set(compatibility).issubset(ALLOWED_COMPATIBILITY):
        raise ReleaseManifestError("Compatibility metadata contains unknown or unsafe fields.")
    for key in ("minSdk", "maxSdk", "compileSdk", "appVersionCode"):
        if key in compatibility and (not isinstance(compatibility[key], int) or isinstance(compatibility[key], bool) or compatibility[key] <= 0):
            raise ReleaseManifestError(f"Compatibility field {key} must be a positive integer.")
    for key in ("appVersionName", "applicationId", "variant", "coreSdkVersion", "shizukuSdkVersion", "brandProfileRevision", "capabilityProfileRevision"):
        if key in compatibility and (not isinstance(compatibility[key], str) or not compatibility[key]):
            raise ReleaseManifestError(f"Compatibility field {key} must be a non-empty string.")
    required_compatibility = {
        "android-sdk": {"minSdk", "coreSdkVersion", "shizukuSdkVersion"},
        "android-standalone-host": {"minSdk", "appVersionName", "applicationId", "variant", "appVersionCode"},
        "ghif-android": {"minSdk", "appVersionName", "applicationId", "variant", "appVersionCode", "brandProfileRevision", "capabilityProfileRevision"},
    }[product]
    if not required_compatibility.issubset(compatibility):
        raise ReleaseManifestError("Product compatibility metadata is incomplete.")
    if "minSdk" in compatibility and "maxSdk" in compatibility and compatibility["minSdk"] > compatibility["maxSdk"]:
        raise ReleaseManifestError("Compatibility minSdk cannot exceed maxSdk.")
    if product == "android-sdk":
        if compatibility["coreSdkVersion"] != manifest["productVersion"] or compatibility["shizukuSdkVersion"] != manifest["productVersion"]:
            raise ReleaseManifestError("SDK artifact versions must match the common productVersion.")
        if manifest["releaseTag"] != f"sdk-v{manifest['productVersion']}":
            raise ReleaseManifestError("SDK releaseTag must match its dedicated SemVer productVersion.")
    elif product == "android-standalone-host":
        if compatibility["appVersionName"] != manifest["productVersion"]:
            raise ReleaseManifestError("Standalone appVersionName must match the common productVersion.")
        expected_tag = f"app-debug-v{manifest['productVersion']}-code.{compatibility['appVersionCode']}"
        if manifest["releaseTag"] != expected_tag:
            raise ReleaseManifestError("Standalone releaseTag must bind its versionName and versionCode.")
    else:
        if compatibility["appVersionName"] != manifest["productVersion"]:
            raise ReleaseManifestError("Ghif appVersionName must match the common productVersion.")
        for field in ("brandProfileRevision", "capabilityProfileRevision"):
            if compatibility[field] != source[field]:
                raise ReleaseManifestError(f"Ghif compatibility {field} must match its immutable source profile.")
        version_pattern = re.compile(
            r"^(?P<base>(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?)"
            r"-ghif\\.(?P<brand>[0-9]{4}\\.[0-9]{2}\\.[0-9]+)"
            r"\\.caps\\.(?P<caps>[0-9]{4}\\.[0-9]{2}\\.[0-9]+)"
            r"\\.a(?P<android>[0-9a-f]{12})\\.g(?P<ghif>[0-9a-f]{12})$"
        )
        match = version_pattern.fullmatch(manifest["productVersion"])
        if not match or (
            match.group("brand") != source["brandProfileRevision"]
            or match.group("caps") != source["capabilityProfileRevision"]
            or match.group("android") != source["androidSha"][:12]
            or match.group("ghif") != source["ghifSha"][:12]
        ):
            raise ReleaseManifestError("Ghif productVersion must bind both immutable source commits and profile revisions.")
        expected_tag = (
            f"ghif-android-v{match.group('base')}-brand.{source['brandProfileRevision']}"
            f"-caps.{source['capabilityProfileRevision']}-a{source['androidSha']}"
            f"-g{source['ghifSha']}-code.{compatibility['appVersionCode']}"
        )
        if manifest["releaseTag"] != expected_tag:
            raise ReleaseManifestError("Ghif releaseTag must bind the full source/profile identity and versionCode.")
    if "capabilities" in compatibility and (
        not isinstance(compatibility["capabilities"], list)
        or any(not isinstance(value, str) or not value for value in compatibility["capabilities"])
    ):
        raise ReleaseManifestError("Compatibility capabilities must be a list of non-empty strings.")


def build_release_manifest(
    *,
    product_id: str,
    product_version: str,
    release_tag: str,
    source: dict[str, Any],
    artifacts: list[dict[str, Any]],
    provenance: dict[str, Any],
    compatibility: dict[str, Any],
) -> dict[str, Any]:
    manifest = {
        "schemaVersion": SCHEMA_VERSION,
        "productId": product_id,
        "channel": PRODUCT_CHANNELS.get(product_id),
        "productVersion": product_version,
        "releaseTag": release_tag,
        "source": source,
        "artifacts": artifacts,
        "provenance": provenance,
        "compatibility": compatibility,
    }
    validate_release_manifest(manifest)
    return manifest


def write_release_manifest(path: Path, manifest: dict[str, Any]) -> None:
    validate_release_manifest(manifest)
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(manifest, indent=2, sort_keys=True) + "\n", encoding="utf-8")



def verify_artifact_files(manifest: dict[str, Any], directory: Path) -> None:
    validate_release_manifest(manifest)
    root = directory.resolve(strict=True)
    for artifact in manifest["artifacts"]:
        path = directory / artifact["fileName"]
        if path.is_symlink() or not path.is_file() or path.resolve(strict=True).parent != root:
            raise ReleaseManifestError(f"Release artifact is missing or escapes the release directory: {artifact['fileName']}")
        data = path.read_bytes()
        if len(data) != artifact["sizeBytes"] or hashlib.sha256(data).hexdigest() != artifact["sha256"]:
            raise ReleaseManifestError(f"Release artifact bytes do not match the common manifest: {artifact['fileName']}")
