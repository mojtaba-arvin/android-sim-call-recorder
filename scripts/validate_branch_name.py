#!/usr/bin/env python3
"""Validate the canonical human-authored Git branch naming contract."""
from __future__ import annotations

import argparse
import re
import sys

BRANCH_PATTERN = re.compile(
    r"^(main|(feat|fix|test|docs|refactor|perf|ci|build|chore|audit|quality)"
    r"/issue-[0-9]+-[a-z0-9]+(-[a-z0-9]+)*)$"
)
REQUIRED_FORMAT = (
    "main or <feat|fix|test|docs|refactor|perf|ci|build|chore|audit|quality>"
    "/issue-<number>-<lowercase-kebab-case-slug>"
)


def is_valid_branch_name(branch: str) -> bool:
    """Return whether branch is exactly main or matches the issue-linked contract."""
    return isinstance(branch, str) and BRANCH_PATTERN.fullmatch(branch) is not None


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--branch", required=True, help="exact Git branch name to validate")
    args = parser.parse_args(argv)
    if is_valid_branch_name(args.branch):
        print(f"Valid branch name: {args.branch}")
        return 0
    print(
        f"Invalid branch name {args.branch!r}. Required format: {REQUIRED_FORMAT}",
        file=sys.stderr,
    )
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
