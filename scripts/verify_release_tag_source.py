#!/usr/bin/env python3
"""Fail closed when a release tag no longer identifies its verified source commit."""

from __future__ import annotations

import argparse
import re


SHA40 = re.compile(r"^[0-9a-f]{40}$")


def verify_tag_source(tag_sha: str, source_sha: str, product: str) -> None:
    if not SHA40.fullmatch(tag_sha or "") or not SHA40.fullmatch(source_sha or ""):
        raise ValueError("Both tag and candidate source identities must be full lowercase 40-character Git SHAs.")
    if tag_sha != source_sha:
        raise ValueError(f"{product} release tag/source mismatch: refusing publication.")


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--product", choices=("android-sdk", "android-standalone-host", "ghif-android"), required=True)
    parser.add_argument("--tag-sha", required=True)
    parser.add_argument("--source-sha", required=True)
    args = parser.parse_args()
    try:
        verify_tag_source(args.tag_sha, args.source_sha, args.product)
    except ValueError as error:
        parser.error(str(error))
    print(f"Verified immutable source identity for {args.product}.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
