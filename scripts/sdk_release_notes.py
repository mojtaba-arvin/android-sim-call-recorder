#!/usr/bin/env python3
"""Extract the exact SDK changelog section for an immutable SDK Release."""

from __future__ import annotations

import argparse
from pathlib import Path
import re


VERSION_PATTERN = re.compile(
    r"^(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)(?:-[0-9A-Za-z.-]+)?(?:\\+[0-9A-Za-z.-]+)?$"
)


def extract_release_notes(version: str, changelog_text: str) -> str:
    if not isinstance(version, str) or not VERSION_PATTERN.fullmatch(version):
        raise ValueError("SDK release notes require a valid semantic version.")
    heading = re.compile(r"(?m)^## \\[" + re.escape(version) + r"\\](?:\\s+.*)?$")
    matches = list(heading.finditer(changelog_text))
    if len(matches) != 1:
        raise ValueError("SDK changelog must contain exactly one heading for the requested version.")
    match = matches[0]
    following = re.search(r"(?m)^## \\[", changelog_text[match.end():])
    end = match.end() + following.start() if following else len(changelog_text)
    section = changelog_text[match.start():end].strip()
    if not re.search(r"(?m)^### (?:Added|Changed|Fixed|Deprecated|Removed|Security|Known limitations)\\b", section):
        raise ValueError("SDK changelog section must contain at least one categorized release note.")
    return section + "\\n"


def build_release_notes(version: str, version_file: Path, changelog_file: Path) -> str:
    marker = version_file.read_text(encoding="utf-8").strip()
    if marker != version:
        raise ValueError("SDK VERSION marker must exactly match the version derived from the immutable sdk-v tag.")
    return extract_release_notes(version, changelog_file.read_text(encoding="utf-8"))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True)
    parser.add_argument("--version-file", type=Path, required=True)
    parser.add_argument("--changelog", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    try:
        notes = build_release_notes(args.version, args.version_file, args.changelog)
        args.output.write_text(notes, encoding="utf-8")
    except (OSError, ValueError) as error:
        parser.error(str(error))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
