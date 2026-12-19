#!/usr/bin/env python3
"""Build the Ghif Android flavor from one immutable ghif.brand-profile/v1 revision.

The profile and Android ZIP archive are fetched from the same exact Git commit.
No credentials, signing inputs, branch names, or moving refs are accepted.
"""

from __future__ import annotations

import argparse
import hashlib
import hmac
import io
import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

import ghif_provenance
from android_capability_catalog import CapabilityCatalogError, load_capability_catalog


STANDALONE_APPLICATION_ID = "com.mojtaba.simcallrecorder"
MAX_PROFILE_BYTES = 1_000_000
MAX_ARCHIVE_BYTES = 10_000_000
MAX_ARCHIVE_ENTRIES = 256
MAX_ENTRY_BYTES = 5_000_000
MAX_EXPANDED_BYTES = 20_000_000
MAX_XML_BYTES = 256_000
ALLOWED_RAW_HOSTS = {"raw.githubusercontent.com", "githubusercontent.com"}


class ProfileError(ValueError):
    """A public profile or archive does not satisfy the published contract."""


def _object(value: object, field: str, required: set[str], optional: set[str] | None = None) -> dict:
    optional = optional or set()
    if not isinstance(value, dict):
        raise ProfileError(f"{field} must be a JSON object.")
    missing = required - value.keys()
    extra = value.keys() - required - optional
    if missing:
        raise ProfileError(f"{field} is missing required fields: {', '.join(sorted(missing))}.")
    if extra:
        raise ProfileError(f"{field} contains unsupported fields: {', '.join(sorted(extra))}.")
    return value


def _string(value: object, field: str) -> str:
    if not isinstance(value, str) or not value or value != value.strip():
        raise ProfileError(f"{field} must be a non-empty string without surrounding whitespace.")
    if "\x00" in value:
        raise ProfileError(f"{field} contains a NUL character.")
    return value


def _relative_path(value: object, field: str, suffix: str | None = None) -> str:
    value = _string(value, field)
    if value.startswith("/") or value.startswith("\\") or "\\" in value:
        raise ProfileError(f"{field} must be a relative POSIX path.")
    if re.match(r"^[A-Za-z]:", value):
        raise ProfileError(f"{field} must not be drive-qualified.")
    parts = value.split("/")
    if any(part in {"", ".", ".."} for part in parts):
        raise ProfileError(f"{field} contains an empty, dot, or traversal path segment.")
    for part in parts:
        if (
            part.endswith((" ", "."))
            or any(char in '<>:"|?*' for char in part)
            or re.fullmatch(r"(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?", part, re.IGNORECASE)
        ):
            raise ProfileError(f"{field} contains a path segment that is not portable across build hosts.")
    if suffix is not None and not value.endswith(suffix):
        raise ProfileError(f"{field} must end with {suffix}.")
    return value


def _validate_https_url(value: object, field: str) -> str:
    value = _string(value, field)
    if any(char.isspace() or ord(char) < 32 for char in value):
        raise ProfileError(f"{field} must not contain whitespace or control characters.")
    try:
        parsed = urllib.parse.urlsplit(value)
        _ = parsed.port
    except ValueError as exc:
        raise ProfileError(f"{field} is not a valid HTTPS URL.") from exc
    if (
        parsed.scheme != "https"
        or not parsed.hostname
        or parsed.username is not None
        or parsed.password is not None
        or parsed.query
        or parsed.fragment
    ):
        raise ProfileError(f"{field} must be HTTPS without credentials, query, or fragment.")
    return value


def _reject_duplicate_keys(pairs: list[tuple[str, object]]) -> dict:
    result = {}
    for key, value in pairs:
        if key in result:
            raise ProfileError(f"The profile contains a duplicate JSON key: {key}.")
        result[key] = value
    return result


def _reject_non_finite(value: str) -> None:
    raise ProfileError(f"The profile contains a non-finite JSON number: {value}.")


def parse_profile(profile_bytes: bytes) -> dict:
    if len(profile_bytes) > MAX_PROFILE_BYTES:
        raise ProfileError("The pinned profile exceeds the 1 MB size limit.")
    try:
        text = profile_bytes.decode("utf-8")
        profile = json.loads(
            text,
            object_pairs_hook=_reject_duplicate_keys,
            parse_constant=_reject_non_finite,
        )
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ProfileError("The pinned profile is not valid UTF-8 JSON.") from exc
    return validate_profile(profile)


def validate_profile(profile: object) -> dict:
    profile = _object(
        profile,
        "profile",
        {"schemaVersion", "profileRevision", "brandId", "displayName", "platforms", "palette", "assets", "features"},
        {"runtime"},
    )
    if profile["schemaVersion"] != "ghif.brand-profile/v1":
        raise ProfileError("schemaVersion must be ghif.brand-profile/v1.")
    revision = _string(profile["profileRevision"], "profileRevision")
    if not re.fullmatch(r"[0-9]{4}\.[0-9]{2}\.[0-9]+", revision):
        raise ProfileError("profileRevision must use YYYY.MM.N format.")
    if profile["brandId"] != "ghif":
        raise ProfileError("brandId must be ghif.")
    display_name = _string(profile["displayName"], "displayName")
    if len(display_name) > 30 or any(ord(char) < 32 or ord(char) == 127 for char in display_name):
        raise ProfileError("displayName must contain 1–30 printable characters.")

    platforms = _object(profile["platforms"], "platforms", {"android", "ios"})
    android = _object(platforms["android"], "platforms.android", {"applicationId"})
    application_id = _string(android["applicationId"], "platforms.android.applicationId")
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(\.[A-Za-z][A-Za-z0-9_]*)+", application_id):
        raise ProfileError("platforms.android.applicationId is not a valid Android application ID.")
    if application_id == STANDALONE_APPLICATION_ID:
        raise ProfileError("The Ghif application ID must differ from the standalone application ID.")

    ios = _object(
        platforms["ios"],
        "platforms.ios",
        {"bundleIdentifier", "appGroupIdentifier", "keychainService", "backgroundSessionIdentifier"},
    )
    ios_patterns = {
        "bundleIdentifier": r"[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+",
        "appGroupIdentifier": r"group\.[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+",
        "keychainService": r"[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+",
        "backgroundSessionIdentifier": r"[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+",
    }
    for key, pattern in ios_patterns.items():
        value = _string(ios[key], f"platforms.ios.{key}")
        if not re.fullmatch(pattern, value):
            raise ProfileError(f"platforms.ios.{key} does not match the published identifier format.")

    palette = _object(profile["palette"], "palette", {"primary", "onPrimary", "secondary"})
    for key, value in palette.items():
        value = _string(value, f"palette.{key}")
        if not re.fullmatch(r"#[0-9A-Fa-f]{6}", value):
            raise ProfileError(f"palette.{key} must be an opaque #RRGGBB color.")

    assets = _object(profile["assets"], "assets", {"android", "ios"})
    android_assets = _object(
        assets["android"],
        "assets.android",
        {"archivePath", "resourceDirectory", "sha256"},
    )
    ios_assets = _object(
        assets["ios"],
        "assets.ios",
        {"archivePath", "assetCatalogPath", "sha256"},
    )
    for platform, item, resource_key in (
        ("android", android_assets, "resourceDirectory"),
        ("ios", ios_assets, "assetCatalogPath"),
    ):
        archive_path = _relative_path(item["archivePath"], f"assets.{platform}.archivePath", ".zip")
        if not re.fullmatch(r"[A-Za-z0-9._/-]+\.zip", archive_path):
            raise ProfileError(f"assets.{platform}.archivePath contains unsupported characters.")
        _relative_path(item[resource_key], f"assets.{platform}.{resource_key}")
        digest = _string(item["sha256"], f"assets.{platform}.sha256")
        if not re.fullmatch(r"[a-f0-9]{64}", digest):
            raise ProfileError(f"assets.{platform}.sha256 must be 64 lowercase hexadecimal characters.")

    runtime = profile.get("runtime", {})
    runtime = _object(runtime, "runtime", set(), {"ghifApiBaseUrl", "ghifClientId"})
    runtime_keys = runtime.keys()
    if runtime_keys and runtime_keys != {"ghifApiBaseUrl", "ghifClientId"}:
        raise ProfileError("runtime.ghifApiBaseUrl and runtime.ghifClientId must be supplied together.")
    if runtime_keys:
        _validate_https_url(runtime["ghifApiBaseUrl"], "runtime.ghifApiBaseUrl")
        client_id = _string(runtime["ghifClientId"], "runtime.ghifClientId")
        if not re.fullmatch(r"[A-Za-z0-9._:-]{1,128}", client_id):
            raise ProfileError("runtime.ghifClientId must be 1–128 safe public identifier characters.")

    features = _object(
        profile["features"],
        "features",
        {"identityDevice", "telemetry", "push", "remoteVault"},
    )
    for key in ("identityDevice", "telemetry", "push"):
        if type(features[key]) is not bool:
            raise ProfileError(f"features.{key} must be a boolean.")
    remote_vault = _object(features["remoteVault"], "features.remoteVault", {"enabled"}, {"baseUrl", "contractVersion"})
    if type(remote_vault["enabled"]) is not bool:
        raise ProfileError("features.remoteVault.enabled must be a boolean.")
    if "baseUrl" in remote_vault:
        _validate_https_url(remote_vault["baseUrl"], "features.remoteVault.baseUrl")
    if "contractVersion" in remote_vault:
        _string(remote_vault["contractVersion"], "features.remoteVault.contractVersion")
    if remote_vault["enabled"] and not {"baseUrl", "contractVersion"} <= remote_vault.keys():
        raise ProfileError("Enabled Remote Vault requires baseUrl and contractVersion.")

    if features["identityDevice"] and not runtime_keys:
        raise ProfileError("Enabled identityDevice requires runtime.ghifApiBaseUrl and runtime.ghifClientId.")
    if not features["identityDevice"] and runtime_keys:
        raise ProfileError("Disabled identityDevice must not include Ghif runtime configuration.")

    unsupported = []
    if features["telemetry"]:
        unsupported.append("telemetry (production activation requires deployment-managed operator key/configuration)")
    if features["push"]:
        unsupported.append("push (the host app has no FCM token acquisition/refresh integration or notification handling; the stable API client only exposes token lifecycle methods)")
    if remote_vault["enabled"]:
        unsupported.append("remoteVault (the Android client remains deferred)")
    if unsupported:
        raise ProfileError("This Android consumer cannot activate: " + "; ".join(unsupported) + ".")

    return profile


def parse_android_capability_profile(capability_profile_bytes: bytes, brand_profile: dict) -> dict:
    if len(capability_profile_bytes) > MAX_PROFILE_BYTES:
        raise ProfileError("The pinned Android capability profile exceeds the 1 MB size limit.")
    try:
        text = capability_profile_bytes.decode("utf-8")
        capability_profile = json.loads(
            text,
            object_pairs_hook=_reject_duplicate_keys,
            parse_constant=_reject_non_finite,
        )
    except (UnicodeDecodeError, json.JSONDecodeError) as exc:
        raise ProfileError("The pinned Android capability profile is not valid UTF-8 JSON.") from exc
    capability_profile = _object(
        capability_profile,
        "Android capability profile",
        {"schemaVersion", "capabilityRevision", "brandProfileRevision", "brandId", "capabilities"},
    )
    if capability_profile["schemaVersion"] != "ghif.android-capabilities/v1":
        raise ProfileError("Android capability schemaVersion must be ghif.android-capabilities/v1.")
    for key in ("capabilityRevision", "brandProfileRevision"):
        value = _string(capability_profile[key], key)
        if not re.fullmatch(r"[0-9]{4}\.[0-9]{2}\.[0-9]+", value):
            raise ProfileError(f"{key} must use YYYY.MM.N format.")
    if capability_profile["brandProfileRevision"] != brand_profile["profileRevision"]:
        raise ProfileError("Android capability profile revision does not match the pinned brand profile revision.")
    if capability_profile["brandId"] != "ghif":
        raise ProfileError("Android capability profile brandId must be ghif.")
    capabilities = _object(capability_profile["capabilities"], "capabilities", {"shizuku"})
    shizuku = _object(
        capabilities["shizuku"],
        "capabilities.shizuku",
        {"packaged", "runtimeOptInRequired"},
    )
    if type(shizuku["packaged"]) is not bool:
        raise ProfileError("capabilities.shizuku.packaged must be a boolean.")
    if shizuku["runtimeOptInRequired"] is not True:
        raise ProfileError("capabilities.shizuku.runtimeOptInRequired must remain true.")
    if shizuku["packaged"] is not True:
        raise ProfileError(
            "GHIF_SHIZUKU_PACKAGING_UNSUPPORTED: the current Ghif host UI requires the optional Shizuku artifact; "
            "a false profile selection must fail closed until the UI and dependency are fully optional."
        )
    return capability_profile


def validate_repository(repository: str) -> str:
    if not re.fullmatch(r"[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+", repository):
        raise ProfileError("--repository must be an explicit owner/repository pair.")
    return repository


def validate_commit(commit: str) -> str:
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise ProfileError("--commit must be a full lowercase immutable 40-character Git SHA, not a branch or tag.")
    return commit


def raw_url(repository: str, commit: str, path: str) -> str:
    return (
        "https://raw.githubusercontent.com/"
        + repository
        + "/"
        + commit
        + "/"
        + urllib.parse.quote(path, safe="/")
    )


def fetch_pinned_file(url: str, limit: int, description: str) -> bytes:
    request = urllib.request.Request(
        url,
        headers={"User-Agent": "android-sim-call-recorder-ghif-profile/1", "Accept": "application/octet-stream"},
    )
    try:
        with urllib.request.urlopen(request, timeout=30) as response:
            final = urllib.parse.urlsplit(response.geturl())
            if final.scheme != "https" or final.hostname not in ALLOWED_RAW_HOSTS:
                raise ProfileError(f"The pinned {description} resolved outside the approved GitHub raw-content hosts.")
            content = response.read(limit + 1)
    except urllib.error.HTTPError as exc:
        raise ProfileError(f"Unable to fetch the pinned {description} (HTTP {exc.code}).") from exc
    except urllib.error.URLError as exc:
        raise ProfileError(f"Unable to fetch the pinned {description} (network error).") from exc
    if len(content) > limit:
        raise ProfileError(f"The pinned {description} exceeds its {limit}-byte size limit.")
    return content


def _zip_path(name: str) -> tuple[str, bool]:
    if not name or name.startswith("/") or "\\" in name or "\x00" in name or re.match(r"^[A-Za-z]:", name):
        raise ProfileError("The Android archive contains an absolute, drive-qualified, or invalid path.")
    is_directory = name.endswith("/")
    normalized = name[:-1] if is_directory else name
    parts = normalized.split("/")
    if not normalized or any(part in {"", ".", ".."} for part in parts):
        raise ProfileError("The Android archive contains an unsafe or traversal path.")
    for part in parts:
        if (
            part.endswith((" ", "."))
            or any(char in '<>:"|?*' for char in part)
            or re.fullmatch(r"(?:CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?", part, re.IGNORECASE)
        ):
            raise ProfileError("The Android archive contains a path that is not portable across build hosts.")
    return normalized, is_directory


def _parse_android_xml(path: Path, description: str) -> ET.Element:
    if path.stat().st_size > MAX_XML_BYTES:
        raise ProfileError(f"{description} exceeds the 256 KB XML size limit.")
    try:
        return ET.fromstring(path.read_bytes())
    except (OSError, ET.ParseError) as exc:
        raise ProfileError(f"{description} is not valid Android XML.") from exc


def _has_color_resource(resource_root: Path, name: str) -> bool:
    for directory in resource_root.iterdir():
        if not directory.is_dir() or not directory.name.startswith("values"):
            continue
        for xml_path in directory.rglob("*.xml"):
            root = _parse_android_xml(xml_path, "Android values resource")
            for element in root.iter():
                tag = element.tag.rsplit("}", 1)[-1]
                if tag == "color" and element.attrib.get("name") == name:
                    return True
                if tag == "item" and element.attrib.get("type") == "color" and element.attrib.get("name") == name:
                    return True
    return False


def _has_file_resource(resource_root: Path, kind: str, name: str) -> bool:
    allowed_suffixes = {".xml", ".png", ".webp", ".jpg", ".jpeg"}
    for candidate in resource_root.rglob("*"):
        if not candidate.is_file() or candidate.stem != name or candidate.suffix.lower() not in allowed_suffixes:
            continue
        directory = candidate.parent.name
        if directory == kind or directory.startswith(kind + "-"):
            return True
    return False


def _validate_adaptive_icon_resources(resource_root: Path) -> None:
    adaptive_icon = resource_root / "mipmap-anydpi-v26" / "ic_launcher.xml"
    root = _parse_android_xml(adaptive_icon, "Android adaptive launcher icon")
    if root.tag.rsplit("}", 1)[-1] != "adaptive-icon":
        raise ProfileError("The Android adaptive launcher XML root must be adaptive-icon.")
    android_drawable = "{http://schemas.android.com/apk/res/android}drawable"
    for role in ("background", "foreground"):
        elements = [child for child in root if child.tag.rsplit("}", 1)[-1] == role]
        if len(elements) != 1:
            raise ProfileError(f"The Android adaptive launcher icon must define exactly one {role} resource.")
        reference = elements[0].attrib.get(android_drawable, "")
        match = re.fullmatch(r"@(color|drawable|mipmap)/([a-z][a-z0-9_]*)", reference)
        if not match:
            raise ProfileError(f"The Android adaptive launcher {role} must reference a local color/drawable/mipmap resource.")
        kind, name = match.groups()
        exists = _has_color_resource(resource_root, name) if kind == "color" else _has_file_resource(resource_root, kind, name)
        if not exists:
            raise ProfileError(f"The Android adaptive launcher {role} reference {reference} does not resolve inside the archive.")


def verify_and_extract_archive(
    archive_bytes: bytes,
    expected_sha256: str,
    resource_directory: str,
    destination: Path,
) -> Path:
    if len(archive_bytes) > MAX_ARCHIVE_BYTES:
        raise ProfileError("The Android ZIP archive exceeds the 10 MB compressed-size limit.")
    if not re.fullmatch(r"[a-f0-9]{64}", expected_sha256):
        raise ProfileError("The Android archive digest is not a lowercase SHA-256 value.")
    actual_sha256 = hashlib.sha256(archive_bytes).hexdigest()
    if not hmac.compare_digest(actual_sha256, expected_sha256):
        raise ProfileError("The Android ZIP bytes do not match assets.android.sha256.")

    resource_directory = _relative_path(resource_directory, "assets.android.resourceDirectory")
    try:
        archive = zipfile.ZipFile(io.BytesIO(archive_bytes), "r")
    except zipfile.BadZipFile as exc:
        raise ProfileError("The pinned Android asset is not a valid ZIP archive.") from exc

    with archive:
        if archive.comment:
            raise ProfileError("The Android ZIP archive must not contain an archive comment.")
        infos = archive.infolist()
        if not infos or len(infos) > MAX_ARCHIVE_ENTRIES:
            raise ProfileError("The Android ZIP archive must contain 1–256 entries.")
        names = [info.filename for info in infos]
        if names != sorted(names, key=lambda name: name.encode("utf-8")):
            raise ProfileError("The Android ZIP entries are not sorted by UTF-8 path bytes.")

        seen: dict[str, bool] = {}
        total_expanded = 0
        normalized_entries = []
        for info in infos:
            normalized, is_directory = _zip_path(info.filename)
            if info.is_dir() != is_directory:
                raise ProfileError("The Android ZIP contains an inconsistent directory entry.")
            if normalized in seen:
                raise ProfileError("The Android ZIP contains duplicate normalized paths.")
            seen[normalized] = is_directory
            if info.flag_bits & 0x1:
                raise ProfileError("The Android ZIP contains an encrypted entry.")
            if info.compress_type not in {zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED} or (
                not is_directory and info.compress_type != zipfile.ZIP_DEFLATED
            ):
                raise ProfileError("Android ZIP files must use DEFLATE compression; other methods are unsupported.")
            if info.comment or info.extra:
                raise ProfileError("The Android ZIP contains non-canonical entry comments or extra fields.")
            if info.date_time != (1980, 1, 1, 0, 0, 0):
                raise ProfileError("The Android ZIP entry timestamp is not the canonical 1980-01-01 value.")
            if info.file_size < 0 or info.compress_size < 0:
                raise ProfileError("The Android ZIP contains invalid entry sizes.")
            if info.file_size > MAX_ENTRY_BYTES or info.compress_size > MAX_ENTRY_BYTES:
                raise ProfileError("The Android ZIP contains an entry larger than 5 MB.")
            mode = (info.external_attr >> 16) & 0xFFFF
            file_type = stat.S_IFMT(mode)
            expected_type = stat.S_IFDIR if is_directory else stat.S_IFREG
            if info.create_system != 3 or file_type != expected_type:
                raise ProfileError("The Android ZIP contains a non-POSIX, symlink, or special filesystem entry.")
            if stat.S_IMODE(mode) != (0o755 if is_directory else 0o644):
                raise ProfileError("The Android ZIP entry does not use the canonical Unix permissions.")
            if is_directory and info.file_size != 0:
                raise ProfileError("The Android ZIP contains a directory entry with file content.")
            if not is_directory:
                total_expanded += info.file_size
            normalized_entries.append((info, normalized, is_directory))

        if total_expanded > MAX_EXPANDED_BYTES:
            raise ProfileError("The Android ZIP expanded contents exceed 20 MB.")
        resource_prefix = resource_directory + "/"
        resource_parts = resource_directory.split("/")
        allowed_parent_directories = {
            "/".join(resource_parts[:index]) for index in range(1, len(resource_parts))
        }
        for path, is_directory in seen.items():
            if path in allowed_parent_directories and is_directory:
                continue
            if path == resource_directory and is_directory:
                continue
            if path.startswith(resource_prefix):
                continue
            raise ProfileError("The Android ZIP contains unrelated content outside assets.android.resourceDirectory.")
        for path, is_directory in seen.items():
            parts = path.split("/")
            for index in range(1, len(parts)):
                parent = "/".join(parts[:index])
                if parent in seen and not seen[parent]:
                    raise ProfileError("The Android ZIP contains a file used as a parent directory.")

        destination.mkdir(parents=True, exist_ok=False)
        root = destination.resolve()
        actual_expanded = 0
        for info, normalized, is_directory in normalized_entries:
            target = root.joinpath(*normalized.split("/"))
            resolved_target = target.resolve()
            try:
                if os.path.commonpath((str(root), str(resolved_target))) != str(root):
                    raise ProfileError("The Android ZIP extraction escaped its destination.")
            except ValueError as exc:
                raise ProfileError("The Android ZIP extraction escaped its destination.") from exc
            if is_directory:
                target.mkdir(parents=True, exist_ok=True)
                continue
            target.parent.mkdir(parents=True, exist_ok=True)
            written = 0
            try:
                with archive.open(info, "r") as source, target.open("xb") as output:
                    while True:
                        chunk = source.read(64 * 1024)
                        if not chunk:
                            break
                        written += len(chunk)
                        actual_expanded += len(chunk)
                        if written > MAX_ENTRY_BYTES or actual_expanded > MAX_EXPANDED_BYTES:
                            raise ProfileError("The Android ZIP expanded beyond its declared size limits.")
                        output.write(chunk)
            except (OSError, zipfile.BadZipFile, RuntimeError) as exc:
                raise ProfileError("The Android ZIP could not be safely extracted.") from exc
            if written != info.file_size:
                raise ProfileError("An Android ZIP entry size did not match its directory metadata.")

    resource_root = destination.joinpath(*resource_directory.split("/"))
    if not resource_root.is_dir():
        raise ProfileError("assets.android.resourceDirectory is absent from the verified ZIP archive.")
    adaptive_icon = resource_root / "mipmap-anydpi-v26" / "ic_launcher.xml"
    if not adaptive_icon.is_file():
        raise ProfileError("The Android archive is missing mipmap-anydpi-v26/ic_launcher.xml.")
    _validate_adaptive_icon_resources(resource_root)
    legacy_icon_exists = any(
        candidate.is_file()
        and candidate.stem == "ic_launcher"
        and candidate.suffix.lower() in {".xml", ".png", ".webp"}
        for directory in resource_root.iterdir()
        if directory.is_dir() and directory.name.startswith("mipmap-") and directory.name != "mipmap-anydpi-v26"
        for candidate in directory.iterdir()
    )
    if not legacy_icon_exists:
        raise ProfileError("The Android archive is missing a density-specific mipmap/ic_launcher fallback.")
    return resource_root


def gradle_properties(
    profile: dict, archive_path: Path, resource_root: Path, capability_profile: dict,
    android_source_sha: str = "0" * 40, ghif_commit: str = "0" * 40,
    app_version: str = "0.1.0-beta.1", ghif_version_code: int | None = None,
) -> dict[str, str]:
    android = profile["platforms"]["android"]
    palette = profile["palette"]
    assets = profile["assets"]["android"]
    properties = {
        "ghifApplicationId": android["applicationId"],
        "ghifAppName": profile["displayName"],
        "ghifBrandPrimary": palette["primary"],
        "ghifBrandOnPrimary": palette["onPrimary"],
        "ghifBrandSecondary": palette["secondary"],
        "ghifBrandArchive": str(archive_path.resolve()),
        "ghifBrandSha256": assets["sha256"],
        "ghifBrandResourceDirectory": assets["resourceDirectory"],
        "ghifBrandResDir": str(resource_root.resolve()),
        "ghifShizukuPackaged": str(capability_profile["capabilities"]["shizuku"]["packaged"]).lower(),
    }
    if not re.fullmatch(r"[0-9a-f]{40}", android_source_sha) or not re.fullmatch(r"[0-9a-f]{40}", ghif_commit):
        raise ProfileError("Android and Ghif source identities must be full immutable Git SHAs.")
    if not re.fullmatch(r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?", app_version):
        raise ProfileError("The Ghif Android app version must be a SemVer-like versionName without build metadata.")
    version_name = (
        f"{app_version}-ghif.{profile['profileRevision']}.caps."
        f"{capability_profile['capabilityRevision']}.a{android_source_sha[:12]}.g{ghif_commit[:12]}"
    )
    properties["ghifVersionName"] = version_name
    if ghif_version_code is not None:
        if not isinstance(ghif_version_code, int) or ghif_version_code <= 0 or ghif_version_code > 2_100_000_000:
            raise ProfileError("Ghif versionCode must be between 1 and 2100000000.")
        properties["ghifVersionCode"] = str(ghif_version_code)
    runtime = profile.get("runtime", {})
    if runtime:
        properties["ghifApiBaseUrl"] = runtime["ghifApiBaseUrl"]
        properties["ghifClientId"] = runtime["ghifClientId"]
    return properties


def gradle_clean_command(repository_root: Path) -> list[str]:
    if os.name == "nt":
        wrapper = repository_root / "gradlew.bat"
        command = ["cmd.exe", "/c", str(wrapper)]
    else:
        wrapper = repository_root / "gradlew"
        command = [str(wrapper)]
    if not wrapper.is_file():
        raise ProfileError("The checked-in Gradle Wrapper was not found.")
    return [*command, "--no-daemon", "--console=plain", "clean"]


def gradle_command(repository_root: Path, properties: dict[str, str]) -> list[str]:
    if os.name == "nt":
        wrapper = repository_root / "gradlew.bat"
        command = ["cmd.exe", "/c", str(wrapper)]
    else:
        wrapper = repository_root / "gradlew"
        command = [str(wrapper)]
    if not wrapper.is_file():
        raise ProfileError("The checked-in Gradle Wrapper was not found.")
    command.extend(["--no-daemon", "--no-build-cache", "--console=plain"])
    command.extend(f"-P{key}={value}" for key, value in properties.items())
    command.extend([":app:testGhifDebugUnitTest", ":app:assembleGhifDebug"])
    return command


def apk_difference_summary(first_bytes: bytes, second_bytes: bytes) -> str:
    try:
        with zipfile.ZipFile(io.BytesIO(first_bytes)) as first_archive, zipfile.ZipFile(io.BytesIO(second_bytes)) as second_archive:
            first_names = first_archive.namelist()
            second_names = second_archive.namelist()
            first_set, second_set = set(first_names), set(second_names)
            differences: list[str] = []
            for name in sorted(first_set - second_set):
                differences.append(f"entry removed: {name}")
            for name in sorted(second_set - first_set):
                differences.append(f"entry added: {name}")
            for name in sorted(first_set & second_set):
                first_payload = first_archive.read(name)
                second_payload = second_archive.read(name)
                if first_payload != second_payload:
                    differences.append(
                        f"entry payload differs: {name} "
                        f"({hashlib.sha256(first_payload).hexdigest()} vs {hashlib.sha256(second_payload).hexdigest()})"
                    )
                    continue
                first_info = first_archive.getinfo(name)
                second_info = second_archive.getinfo(name)
                metadata_fields = (
                    "date_time", "compress_type", "external_attr", "create_system",
                    "flag_bits", "extra", "comment", "compress_size", "file_size",
                )
                changed = [
                    field for field in metadata_fields
                    if getattr(first_info, field) != getattr(second_info, field)
                ]
                if changed:
                    differences.append(f"ZIP metadata differs for {name}: {', '.join(changed)}")
            if first_names != second_names:
                differences.append("ZIP entry order differs")
            return "; ".join(differences[:20]) if differences else "archive-level ZIP bytes differ outside comparable entries"
    except (OSError, zipfile.BadZipFile):
        return "APK ZIP structure could not be inspected"


def verify_reproducible_apk(
    command: list[str],
    repository_root: Path,
    apk_path: Path,
) -> str:
    if not apk_path.is_file() or apk_path.stat().st_size == 0:
        raise ProfileError("The first Ghif build did not produce a non-empty APK for reproducibility verification.")
    first_bytes = apk_path.read_bytes()
    first_digest = hashlib.sha256(first_bytes).hexdigest()
    with tempfile.TemporaryDirectory(prefix="ghif-apk-repro-") as temporary:
        first_snapshot = Path(temporary) / "first-build.apk"
        first_snapshot.write_bytes(first_bytes)
        print("Cleaning Gradle outputs before the repeated pinned Ghif build.")
        clean = subprocess.run(gradle_clean_command(repository_root), cwd=repository_root, check=False)
        if clean.returncode != 0:
            raise ProfileError(f"The clean before the repeated Ghif build failed with exit code {clean.returncode}.")
        repeated_command = list(command)
        if "--no-build-cache" not in repeated_command:
            repeated_command.append("--no-build-cache")
        if "--rerun-tasks" not in repeated_command:
            repeated_command.append("--rerun-tasks")
        print("Repeating the exact pinned Ghif build inputs from clean Gradle outputs.")
        repeated = subprocess.run(repeated_command, cwd=repository_root, check=False)
        if repeated.returncode != 0:
            raise ProfileError(f"The repeated Ghif build failed with exit code {repeated.returncode}.")
        if not apk_path.is_file() or apk_path.stat().st_size == 0:
            raise ProfileError("The repeated Ghif build did not produce a non-empty APK.")
        second_bytes = apk_path.read_bytes()
        second_digest = hashlib.sha256(second_bytes).hexdigest()
        if not hmac.compare_digest(first_digest, second_digest):
            difference = apk_difference_summary(first_snapshot.read_bytes(), second_bytes)
            raise ProfileError(
                "GHIF_APK_NON_REPRODUCIBLE: identical pinned inputs produced different APK SHA-256 values "
                f"({first_digest} versus {second_digest}); differing content: {difference}."
            )
    print(f"Verified byte-identical repeated clean Ghif APK builds: {first_digest}.")
    return first_digest


def emit_ghif_provenance(
    repository_root: Path,
    ghif_repository: str,
    ghif_commit: str,
    profile_path: str,
    profile_bytes: bytes,
    profile: dict,
    archive_bytes: bytes,
    capability_catalog_bytes: bytes,
    capability_profile_path: str,
    capability_profile_bytes: bytes,
    capability_profile: dict,
) -> Path:
    source_commit = subprocess.run(
        ["git", "rev-parse", "HEAD"],
        cwd=repository_root,
        check=True,
        capture_output=True,
        text=True,
    ).stdout.strip()
    apk_path = repository_root / "app/build/outputs/apk/ghif/debug/app-ghif-debug.apk"
    output_metadata_path = repository_root / "app/build/outputs/apk/ghif/debug/output-metadata.json"
    manifest = ghif_provenance.build_manifest(
        android_source_commit=source_commit,
        ghif_repository=ghif_repository,
        ghif_commit=ghif_commit,
        profile_path=profile_path,
        profile_bytes=profile_bytes,
        profile=profile,
        archive_bytes=archive_bytes,
        apk_path=apk_path,
        output_metadata_path=output_metadata_path,
        toolchain=ghif_provenance.read_toolchain(repository_root),
        capability_catalog_bytes=capability_catalog_bytes,
        capability_profile_path=capability_profile_path,
        capability_profile_bytes=capability_profile_bytes,
        capability_profile=capability_profile,
    )
    output = ghif_provenance.write_artifacts(repository_root, apk_path, manifest)
    print(
        f"Created Ghif APK provenance for {source_commit}; "
        f"APK SHA-256 {manifest['apk']['sha256']}; output {output.relative_to(repository_root)}."
    )
    return output


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(
        description="Fetch immutable Ghif brand and Android capability profiles from one commit, then build Ghif debug.",
    )
    parser.add_argument("--repository", required=True, help="Public Ghif repository in owner/name form.")
    parser.add_argument("--commit", required=True, help="Full immutable 40-character Git commit SHA.")
    parser.add_argument("--profile-path", required=True, help="Repository-relative JSON profile path at that commit.")
    parser.add_argument("--capability-profile-path", default="docs/white-label/android-capability-profile.json", help="Repository-relative Android capability profile path at the same commit.")
    parser.add_argument("--app-version", default="0.1.0-beta.1", help="Independent Android app version used as the Ghif build version base.")
    parser.add_argument("--version-code", type=int, help="Optional owner-assigned monotonic Ghif APK versionCode for a release build.")
    parser.add_argument(
        "--verify-reproducibility",
        action="store_true",
        help="Repeat the exact pinned build and require a byte-identical APK SHA-256.",
    )
    args = parser.parse_args(argv)

    try:
        repository = validate_repository(args.repository)
        commit = validate_commit(args.commit)
        profile_path = _relative_path(args.profile_path, "--profile-path", ".json")
        if not re.fullmatch(r"[A-Za-z0-9._/-]+\.json", profile_path):
            raise ProfileError("--profile-path contains unsupported characters.")
        profile_bytes = fetch_pinned_file(
            raw_url(repository, commit, profile_path),
            MAX_PROFILE_BYTES,
            "brand profile",
        )
        profile = parse_profile(profile_bytes)
        capability_profile_path = _relative_path(args.capability_profile_path, "--capability-profile-path", ".json")
        if not re.fullmatch(r"[A-Za-z0-9._/-]+\.json", capability_profile_path):
            raise ProfileError("--capability-profile-path contains unsupported characters.")
        capability_profile_bytes = fetch_pinned_file(
            raw_url(repository, commit, capability_profile_path),
            MAX_PROFILE_BYTES,
            "Android capability profile",
        )
        capability_profile = parse_android_capability_profile(capability_profile_bytes, profile)
        android_assets = profile["assets"]["android"]
        archive_bytes = fetch_pinned_file(
            raw_url(repository, commit, android_assets["archivePath"]),
            MAX_ARCHIVE_BYTES,
            "Android brand archive",
        )

        repository_root = Path(__file__).resolve().parents[1]
        catalog, catalog_bytes = load_capability_catalog(
            repository_root / "config/android-capability-matrix.json",
            profile,
            capability_profile,
        )
        print(
            f"Validated Android capability catalog {catalog['schemaVersion']} "
            f"({len(catalog['capabilities'])} capabilities; "
            f"{len(catalog['variantMatrix'])} variants)."
        )
        with tempfile.TemporaryDirectory(prefix="ghif-brand-profile-") as temporary:
            temporary_root = Path(temporary)
            archive_file = temporary_root / "android-brand-assets.zip"
            archive_file.write_bytes(archive_bytes)
            resource_root = verify_and_extract_archive(
                archive_bytes,
                android_assets["sha256"],
                android_assets["resourceDirectory"],
                temporary_root / "extracted",
            )
            android_source_sha = subprocess.run(
                ["git", "rev-parse", "HEAD"], cwd=repository_root, check=True, capture_output=True, text=True
            ).stdout.strip()
            properties = gradle_properties(
                profile, archive_file, resource_root, capability_profile,
                android_source_sha=android_source_sha, ghif_commit=commit,
                app_version=args.app_version, ghif_version_code=args.version_code,
            )
            command = gradle_command(repository_root, properties)
            print(
                f"Verified Ghif profile {profile['profileRevision']} from "
                f"{repository}/{commit}; Android archive SHA-256 "
                f"{android_assets['sha256']}."
            )
            print("Cleaning Gradle outputs before the first pinned Ghif build.")
            initial_clean = subprocess.run(gradle_clean_command(repository_root), cwd=repository_root, check=False)
            if initial_clean.returncode != 0:
                raise ProfileError(f"The initial clean before the Ghif build failed with exit code {initial_clean.returncode}.")
            print("Running Ghif debug unit tests and APK assembly; production signing is not invoked.")
            result = subprocess.run(command, cwd=repository_root, check=False)
            if result.returncode != 0:
                return result.returncode
            if args.verify_reproducibility:
                verify_reproducible_apk(
                    command,
                    repository_root,
                    repository_root / "app/build/outputs/apk/ghif/debug/app-ghif-debug.apk",
                )
            emit_ghif_provenance(
                repository_root,
                repository,
                commit,
                profile_path,
                profile_bytes,
                profile,
                archive_bytes,
                catalog_bytes,
                capability_profile_path,
                capability_profile_bytes,
                capability_profile,
            )
            return 0
    except CapabilityCatalogError as exc:
        print(f"GHIF_CAPABILITY_CATALOG_INVALID: {exc}", file=sys.stderr)
        return 2
    except ghif_provenance.ProvenanceError as exc:
        print(f"GHIF_PROVENANCE_INVALID: {exc}", file=sys.stderr)
        return 2
    except ProfileError as exc:
        print(f"GHIF_PROFILE_INVALID: {exc}", file=sys.stderr)
        return 2
    except (OSError, zipfile.BadZipFile) as exc:
        print(f"GHIF_PROFILE_PREPARATION_FAILED: {type(exc).__name__}.", file=sys.stderr)
        return 2


if __name__ == "__main__":
    raise SystemExit(main())
