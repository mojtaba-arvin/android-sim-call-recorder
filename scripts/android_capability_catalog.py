#!/usr/bin/env python3
"""Validate the repository-owned Android capability catalog against a pinned Ghif profile."""

from __future__ import annotations

import json
from pathlib import Path
from typing import Any


CATALOG_SCHEMA = "android.capability-catalog/v1"
PROFILE_SCHEMA = "ghif.brand-profile/v1"
REQUIRED_CAPABILITIES = {
    "coreRecording",
    "shizukuIntegration",
    "ghifIdentityDevice",
    "telemetry",
    "push",
    "remoteVault",
}
REQUIRED_FIELDS = {
    "id",
    "owner",
    "module",
    "profileField",
    "default",
    "packaging",
    "runtimeGate",
    "permissionsAndComponents",
    "failClosedConditions",
    "evidence",
    "buildTimeSelection",
    "runtimeEnablement",
    "gradleDependencies",
    "androidPermissions",
    "manifestComponents",
    "conflicts",
    "unsupportedCombinations",
    "verification",
}


class CapabilityCatalogError(ValueError):
    """The Android capability catalog is invalid or inconsistent with the profile."""


def _reject_duplicate_keys(pairs: list[tuple[str, Any]]) -> dict[str, Any]:
    result: dict[str, Any] = {}
    for key, value in pairs:
        if key in result:
            raise CapabilityCatalogError(f"Capability catalog contains duplicate key: {key}.")
        result[key] = value
    return result


def load_capability_catalog(path: Path, profile: dict[str, Any], android_capability_profile: dict[str, Any]) -> tuple[dict[str, Any], bytes]:
    try:
        raw = path.read_bytes()
    except OSError as exc:
        raise CapabilityCatalogError("Android capability catalog is missing or unreadable.") from exc
    if len(raw) > 256_000:
        raise CapabilityCatalogError("Android capability catalog exceeds the 256 KB limit.")
    try:
        catalog = json.loads(raw.decode("utf-8"), object_pairs_hook=_reject_duplicate_keys)
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise CapabilityCatalogError("Android capability catalog must be valid UTF-8 JSON.") from exc
    if not isinstance(catalog, dict) or catalog.get("schemaVersion") != CATALOG_SCHEMA:
        raise CapabilityCatalogError(f"Capability catalog schemaVersion must be {CATALOG_SCHEMA}.")
    if catalog.get("profileContract") != PROFILE_SCHEMA:
        raise CapabilityCatalogError(f"Capability catalog must target {PROFILE_SCHEMA}.")
    compatibility = catalog.get("schemaCompatibility")
    if not isinstance(compatibility, dict):
        raise CapabilityCatalogError("Capability catalog schemaCompatibility policy is required.")
    if compatibility.get("supportedSchemaVersions") != [PROFILE_SCHEMA]:
        raise CapabilityCatalogError("Capability catalog must explicitly allow only the supported profile schema.")
    if compatibility.get("unknownSchemaVersions") != "Reject before Gradle packaging":
        raise CapabilityCatalogError("Unknown profile schema versions must be rejected before packaging.")
    if compatibility.get("unknownProfileFields") != "Reject before Gradle packaging":
        raise CapabilityCatalogError("Unknown profile fields must be rejected before packaging.")

    rows = catalog.get("capabilities")
    if not isinstance(rows, list):
        raise CapabilityCatalogError("Capability catalog capabilities must be an array.")
    by_id: dict[str, dict[str, Any]] = {}
    for row in rows:
        if not isinstance(row, dict):
            raise CapabilityCatalogError("Every capability entry must be an object.")
        missing = REQUIRED_FIELDS - row.keys()
        if missing:
            raise CapabilityCatalogError("Capability entry is missing fields: " + ", ".join(sorted(missing)) + ".")
        capability_id = row["id"]
        if not isinstance(capability_id, str) or not capability_id or capability_id in by_id:
            raise CapabilityCatalogError("Capability IDs must be unique non-empty strings.")
        by_id[capability_id] = row
        for field in ("evidence", "gradleDependencies", "androidPermissions", "manifestComponents", "conflicts", "unsupportedCombinations", "verification"):
            if not isinstance(row[field], list) or any(not isinstance(value, str) or not value.strip() for value in row[field]):
                raise CapabilityCatalogError(f"{capability_id}.{field} must be an array of non-empty strings.")
        for field in ("owner", "packaging", "runtimeGate", "permissionsAndComponents", "failClosedConditions", "buildTimeSelection", "runtimeEnablement"):
            if not isinstance(row[field], str) or not row[field].strip():
                raise CapabilityCatalogError(f"{capability_id}.{field} must be a non-empty explanation.")
    if set(by_id) != REQUIRED_CAPABILITIES:
        raise CapabilityCatalogError("Capability catalog IDs do not match the reviewed Android capability set.")

    features = profile.get("features")
    if not isinstance(features, dict):
        raise CapabilityCatalogError("Pinned Ghif profile is missing its features object.")
    if by_id["ghifIdentityDevice"]["profileField"] != "features.identityDevice":
        raise CapabilityCatalogError("Identity capability profile field does not match ghif.brand-profile/v1.")
    if by_id["telemetry"]["profileField"] != "features.telemetry":
        raise CapabilityCatalogError("Telemetry capability profile field does not match ghif.brand-profile/v1.")
    if by_id["push"]["profileField"] != "features.push":
        raise CapabilityCatalogError("Push capability profile field does not match ghif.brand-profile/v1.")
    if by_id["remoteVault"]["profileField"] != "features.remoteVault.enabled":
        raise CapabilityCatalogError("Remote Vault capability profile field does not match ghif.brand-profile/v1.")
    if features.get("telemetry") is True or features.get("push") is True:
        raise CapabilityCatalogError("Unsupported telemetry and push capabilities must fail closed.")
    remote_vault = features.get("remoteVault")
    if not isinstance(remote_vault, dict) or remote_vault.get("enabled") is not False:
        raise CapabilityCatalogError("Unsupported Remote Vault capability must remain disabled.")
    if by_id["telemetry"]["default"] is not False or by_id["push"]["default"] is not False or by_id["remoteVault"]["default"] is not False:
        raise CapabilityCatalogError("Unsupported capabilities must default to disabled.")
    if by_id["shizukuIntegration"]["profileField"] != "capabilities.shizuku.packaged":
        raise CapabilityCatalogError("Shizuku packaging must bind to the Android capability companion profile.")
    shizuku_profile = android_capability_profile.get("capabilities", {}).get("shizuku")
    if not isinstance(shizuku_profile, dict) or type(shizuku_profile.get("packaged")) is not bool:
        raise CapabilityCatalogError("The pinned Android capability profile must declare a boolean Shizuku packaging selection.")
    if shizuku_profile.get("runtimeOptInRequired") is not True:
        raise CapabilityCatalogError("Shizuku runtime authorization must remain an explicit user opt-in.")
    if shizuku_profile["packaged"] is not True:
        raise CapabilityCatalogError("The current Ghif host UI requires Shizuku packaging; unsupported false selection must fail closed.")

    variants = catalog.get("variantMatrix")
    if not isinstance(variants, list):
        raise CapabilityCatalogError("Capability catalog variantMatrix must be an array.")
    variant_ids = {row.get("variant") for row in variants if isinstance(row, dict)}
    if variant_ids != {"standalone", "ghif", "ghifLocal"} or len(variants) != 3:
        raise CapabilityCatalogError("Supported Android variants must be standalone, ghif and ghifLocal only.")
    standalone = next(row for row in variants if row["variant"] == "standalone")
    local = next(row for row in variants if row["variant"] == "ghifLocal")
    if "com.mojtaba.simcallrecorder" not in standalone.get("applicationIdentity", ""):
        raise CapabilityCatalogError("Standalone application identity must remain canonical and unchanged.")
    if "Debug only" not in local.get("releaseAvailability", ""):
        raise CapabilityCatalogError("ghifLocal must remain debug-only.")
    return catalog, raw
