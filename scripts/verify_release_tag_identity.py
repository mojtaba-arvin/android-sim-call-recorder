#!/usr/bin/env python3
"""Fail closed when a release tag no longer identifies its verified source."""

from __future__ import annotations

import argparse
import hmac
import re


SHA40 = re.compile(r"^[0-9a-f]{40}$")


def verify_release_tag_identity(tag_commit_sha: str, source_sha: str) -> None:
    if not SHA40.fullmatch(tag_commit_sha) or not SHA40.fullmatch(source_sha):
        raise ValueError("Release tag and artifact source must be full lowercase Git commit SHAs.")
    if not hmac.compare_digest(tag_commit_sha, source_sha):
        raise ValueError(
            "RELEASE_TAG_SOURCE_MISMATCH: the release tag no longer resolves to the exact commit used to build the artifacts."
        )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag-commit-sha", required=True)
    parser.add_argument("--source-sha", required=True)
    args = parser.parse_args()
    try:
        verify_release_tag_identity(args.tag_commit_sha, args.source_sha)
    except ValueError as exc:
        parser.error(str(exc))
    print(f"Verified release tag target equals artifact source SHA: {args.source_sha}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
