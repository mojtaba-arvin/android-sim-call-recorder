#!/usr/bin/env python3
"""Validate the SDK-only immutable release tag namespace and print its SemVer."""

from __future__ import annotations

import re
import sys


SEMVER = re.compile(
    r"^(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)"
    r"(?:-([0-9A-Za-z.-]+))?(?:\\+([0-9A-Za-z.-]+))?$"
)


def validate_sdk_tag(tag: str) -> str:
    if not isinstance(tag, str) or not tag.startswith("sdk-v"):
        raise ValueError("SDK release tags must use the sdk-v<semver> namespace.")
    version = tag.removeprefix("sdk-v")
    match = SEMVER.fullmatch(version)
    if not match:
        raise ValueError("SDK release tag must contain a valid SemVer version.")
    prerelease = match.group(4)
    if prerelease:
        for identifier in prerelease.split("."):
            if not identifier:
                raise ValueError("SemVer prerelease identifiers must not be empty.")
            if identifier.isdigit() and len(identifier) > 1 and identifier.startswith("0"):
                raise ValueError("Numeric SemVer prerelease identifiers must not contain leading zeroes.")
    build = match.group(5)
    if build and any(not identifier for identifier in build.split(".")):
        raise ValueError("SemVer build identifiers must not be empty.")
    return version


if __name__ == "__main__":
    try:
        print(validate_sdk_tag(sys.argv[1]))
    except (IndexError, ValueError) as error:
        print(str(error), file=sys.stderr)
        raise SystemExit(2)
