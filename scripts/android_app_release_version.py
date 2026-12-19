#!/usr/bin/env python3
"""Validate immutable standalone debug APK release tags and versionCode ordering."""

from __future__ import annotations

import argparse
import json
import re
import subprocess
import sys


SEMVER = r"(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\+[0-9A-Za-z.-]+)?"
TAG = re.compile(rf"^app-debug-v(?P<version>{SEMVER})-code\.(?P<code>[1-9][0-9]*)$")


def parse_app_debug_tag(tag: str) -> tuple[str, int]:
    match = TAG.fullmatch(tag) if isinstance(tag, str) else None
    if not match:
        raise ValueError("Standalone debug tags must use app-debug-v<semver>-code.<positive-versionCode>.")
    version = match.group("version")
    code = int(match.group("code"))
    if code <= 2:
        raise ValueError("Published standalone debug versionCode must be greater than the existing internal baseline 2.")
    if code > 2_100_000_000:
        raise ValueError("Android versionCode must not exceed 2100000000.")
    prerelease = version.split("-", 1)[1].split("+", 1)[0] if "-" in version else ""
    build = version.split("+", 1)[1] if "+" in version else ""
    if prerelease and any(not part for part in prerelease.split(".")):
        raise ValueError("SemVer prerelease identifiers must not be empty.")
    if any(part.isdigit() and len(part) > 1 and part.startswith("0") for part in prerelease.split(".")):
        raise ValueError("Numeric SemVer prerelease identifiers must not contain leading zeroes.")
    if build and any(not part for part in build.split(".")):
        raise ValueError("SemVer build identifiers must not be empty.")
    return version, code


def validate_monotonic_code(tag: str, existing_tags: list[str]) -> tuple[str, int]:
    version, code = parse_app_debug_tag(tag)
    prior_codes = []
    for existing in existing_tags:
        if existing == tag:
            continue
        if existing.startswith("app-debug-v"):
            _, prior_code = parse_app_debug_tag(existing)
            prior_codes.append(prior_code)
    if prior_codes and code <= max(prior_codes):
        raise ValueError(f"versionCode {code} must be greater than every previously published standalone debug versionCode (max {max(prior_codes)}).")
    return version, code


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("tag")
    parser.add_argument("--check-existing-tags", action="store_true")
    args = parser.parse_args()
    try:
        existing = []
        if args.check_existing_tags:
            existing = subprocess.run(
                ["git", "tag", "--list", "app-debug-v*-code.*"],
                check=True,
                capture_output=True,
                text=True,
            ).stdout.splitlines()
        version, code = validate_monotonic_code(args.tag, existing)
    except (ValueError, subprocess.CalledProcessError) as error:
        print(str(error), file=sys.stderr)
        return 2
    print(json.dumps({"version_name": version, "version_code": code}, sort_keys=True))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
