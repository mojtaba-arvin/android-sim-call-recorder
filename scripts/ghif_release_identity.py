#!/usr/bin/env python3
"""Validate a Ghif Android release tag and bind it to exact APK provenance."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys
from pathlib import Path


REVISION = r"[0-9]{4}\.[0-9]{2}\.[0-9]+"
SEMVER = r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?"
TAG = re.compile(
    rf"^ghif-android-v(?P<version>{SEMVER})-brand\.(?P<brand>{REVISION})"
    rf"-caps\.(?P<caps>{REVISION})-a(?P<android>[0-9a-f]{{40}})"
    rf"-g(?P<ghif>[0-9a-f]{{40}})-code\.(?P<code>[1-9][0-9]*)$"
)


def parse_tag(tag: str) -> dict:
    match = TAG.fullmatch(tag) if isinstance(tag, str) else None
    if not match:
        raise ValueError(
            "Ghif Android release tags must bind app SemVer, brand/capability revisions, "
            "full Android/Ghif SHAs and a positive versionCode."
        )
    code = int(match.group("code"))
    if code <= 2:
        raise ValueError("Published Ghif versionCode must be greater than the existing internal baseline 2.")
    if code > 2_100_000_000:
        raise ValueError("Android versionCode must not exceed 2100000000.")
    version = match.group("version")
    prerelease = version.split("-", 1)[1] if "-" in version else ""
    if prerelease and any(not part for part in prerelease.split(".")):
        raise ValueError("SemVer prerelease identifiers must not be empty.")
    if any(part.isdigit() and len(part) > 1 and part.startswith("0") for part in prerelease.split(".")):
        raise ValueError("Numeric SemVer prerelease identifiers must not contain leading zeroes.")
    return {
        "app_version": version,
        "brand_revision": match.group("brand"),
        "capability_revision": match.group("caps"),
        "android_sha": match.group("android"),
        "ghif_sha": match.group("ghif"),
        "version_code": code,
    }


def validate_monotonic_code(tag: str, existing_tags: list[str]) -> dict:
    identity = parse_tag(tag)
    prior_codes = []
    for existing in existing_tags:
        if existing == tag:
            continue
        if existing.startswith("ghif-android-v"):
            prior_codes.append(parse_tag(existing)["version_code"])
    if prior_codes and identity["version_code"] <= max(prior_codes):
        raise ValueError(
            f"Ghif versionCode {identity['version_code']} must exceed the previous maximum {max(prior_codes)}."
        )
    return identity


def verify_manifest(tag: str, manifest: dict) -> dict:
    identity = parse_tag(tag)
    build = manifest.get("buildIdentity", {})
    ghif = manifest.get("ghifSource", {})
    capability = ghif.get("androidCapabilityProfile", {})
    checks = {
        "android source SHA": (manifest.get("androidSource", {}).get("commit"), identity["android_sha"]),
        "Ghif commit": (ghif.get("commit"), identity["ghif_sha"]),
        "brand profile revision": (ghif.get("profileRevision"), identity["brand_revision"]),
        "capability profile revision": (capability.get("capabilityRevision"), identity["capability_revision"]),
        "versionCode": (manifest.get("versionCode"), identity["version_code"]),
        "build identity Android SHA": (build.get("androidSourceSha"), identity["android_sha"]),
        "build identity Ghif SHA": (build.get("ghifCommit"), identity["ghif_sha"]),
    }
    for name, (actual, expected) in checks.items():
        if actual != expected:
            raise ValueError(f"Ghif release tag does not match provenance {name}.")
    expected_version_name = (
        f"{identity['app_version']}-ghif.{identity['brand_revision']}.caps."
        f"{identity['capability_revision']}.a{identity['android_sha'][:12]}.g{identity['ghif_sha'][:12]}"
    )
    if manifest.get("versionName") != expected_version_name or build.get("versionName") != expected_version_name:
        raise ValueError("Ghif APK versionName does not match the composite release identity.")
    return identity


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("tag")
    parser.add_argument("--check-existing-tags", action="store_true")
    parser.add_argument("--manifest")
    args = parser.parse_args()
    try:
        existing = []
        if args.check_existing_tags:
            existing = subprocess.run(
                ["git", "tag", "--list", "ghif-android-v*"],
                check=True,
                capture_output=True,
                text=True,
            ).stdout.splitlines()
        identity = validate_monotonic_code(args.tag, existing)
        if args.manifest:
            manifest = json.loads(Path(args.manifest).read_text(encoding="utf-8"))
            verify_manifest(args.tag, manifest)
    except (OSError, ValueError, json.JSONDecodeError, subprocess.CalledProcessError) as error:
        print(str(error), file=sys.stderr)
        return 2
    print(json.dumps(identity, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
