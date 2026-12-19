#!/usr/bin/env python3
"""Validate the SDK-only immutable release tag namespace and print its SemVer."""

from __future__ import annotations

import re
import subprocess
import sys


SEMVER = re.compile(
    r"^(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)\.(0|[1-9][0-9]*)"
    r"(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$"
)


def _semver_precedence(version: str) -> tuple[int, int, int, tuple[str, ...]]:
    match = SEMVER.fullmatch(version)
    if not match:
        raise ValueError("Invalid SDK SemVer version.")
    prerelease = tuple(match.group(4).split(".")) if match.group(4) else ()
    return int(match.group(1)), int(match.group(2)), int(match.group(3)), prerelease


def _compare_precedence(left: str, right: str) -> int:
    left_major, left_minor, left_patch, left_pre = _semver_precedence(left)
    right_major, right_minor, right_patch, right_pre = _semver_precedence(right)
    left_core = (left_major, left_minor, left_patch)
    right_core = (right_major, right_minor, right_patch)
    if left_core != right_core:
        return (left_core > right_core) - (left_core < right_core)
    if not left_pre and right_pre:
        return 1
    if left_pre and not right_pre:
        return -1
    for left_id, right_id in zip(left_pre, right_pre):
        if left_id == right_id:
            continue
        left_numeric, right_numeric = left_id.isdigit(), right_id.isdigit()
        if left_numeric and right_numeric:
            return (int(left_id) > int(right_id)) - (int(left_id) < int(right_id))
        if left_numeric != right_numeric:
            return -1 if left_numeric else 1
        return (left_id > right_id) - (left_id < right_id)
    return (len(left_pre) > len(right_pre)) - (len(left_pre) < len(right_pre))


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


def validate_monotonic_sdk_tag(tag: str, existing_tags: list[str]) -> str:
    version = validate_sdk_tag(tag)
    prior_versions = []
    for existing in existing_tags:
        if existing == tag:
            continue
        if not existing.startswith("sdk-v"):
            continue
        prior_versions.append(validate_sdk_tag(existing))
    if prior_versions:
        latest = prior_versions[0]
        for candidate in prior_versions[1:]:
            if _compare_precedence(candidate, latest) > 0:
                latest = candidate
        if _compare_precedence(version, latest) <= 0:
            raise ValueError(f"SDK version {version} must be newer than the latest published SDK version {latest}.")
    return version


if __name__ == "__main__":
    try:
        tag = sys.argv[1]
        if "--check-existing-tags" in sys.argv[2:]:
            existing = subprocess.run(
                ["git", "tag", "--list", "sdk-v*"],
                check=True,
                capture_output=True,
                text=True,
            ).stdout.splitlines()
            version = validate_monotonic_sdk_tag(tag, existing)
        else:
            version = validate_sdk_tag(tag)
        print(version)
    except (IndexError, ValueError, subprocess.CalledProcessError) as error:
        print(str(error), file=sys.stderr)
        raise SystemExit(2)
