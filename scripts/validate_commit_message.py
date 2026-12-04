#!/usr/bin/env python3
"""Validate repository commit subjects and complete pull-request commit history."""

from __future__ import annotations

import argparse
import json
import os
import re
import sys
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any

ALLOWED_TYPES = {
    "build", "chore", "ci", "compat", "db", "docs", "feat", "fix", "deprecate",
    "perf", "probe", "refactor", "release", "revert", "security",
    "style", "test", "ui",
}
HEADER = re.compile(
    r"^(?P<type>[a-z][a-z0-9-]*)(?:\((?P<scope>[a-z0-9]+(?:-[a-z0-9]+)*)\))?"
    r"(?P<breaking>!)?: (?P<summary>[^\s].*)$"
)
GENERATED_MERGE = re.compile(
    r"^Merge (?:pull request #[0-9]+ from [A-Za-z0-9_.-]+/[A-Za-z0-9._/-]+|"
    r"branch ['\"][^'\"]+['\"](?: into .+)?|"
    r"remote-tracking branch ['\"][^'\"]+['\"](?: into .+)?)$"
)


class ValidationError(ValueError):
    pass


def validate_message(
    message: str,
    *,
    allow_generated_merge: bool = True,
    require_breaking_footer: bool = True,
) -> None:
    if not isinstance(message, str) or not message.strip():
        raise ValidationError("commit message is empty")
    if "\r" in message or "\x00" in message:
        raise ValidationError("commit message contains a forbidden control character")

    lines = message.splitlines()
    subject = lines[0]
    if subject != subject.strip() or "\t" in subject or "  " in subject:
        raise ValidationError("subject has leading/trailing whitespace, tabs, or repeated spaces")
    if len(subject) > 100:
        raise ValidationError(f"subject is {len(subject)} characters; maximum is 100")
    if allow_generated_merge and GENERATED_MERGE.fullmatch(subject):
        return

    match = HEADER.fullmatch(subject)
    if not match:
        raise ValidationError("subject must use '<type>(optional-scope)!: lowercase summary'")
    commit_type = match.group("type")
    if commit_type not in ALLOWED_TYPES:
        raise ValidationError(f"unsupported type '{commit_type}'")
    summary = match.group("summary")
    if summary.endswith("."):
        raise ValidationError("subject must not end with a period")
    if not summary[0].islower() and not summary[0].isdigit():
        raise ValidationError("summary must begin with a lowercase letter or digit")
    if summary != summary.strip():
        raise ValidationError("summary has leading or trailing whitespace")

    if match.group("breaking") and require_breaking_footer:
        footer = re.search(r"(?m)^BREAKING CHANGE: \S.*$", message)
        if footer is None:
            raise ValidationError("a '!' breaking marker requires a non-empty BREAKING CHANGE: footer")


def _link_targets(link_header: str) -> dict[str, str]:
    targets: dict[str, str] = {}
    for part in link_header.split(","):
        match = re.match(r'\s*<([^>]+)>\s*;\s*rel="([^"]+)"', part)
        if match:
            targets[match.group(2)] = match.group(1)
    return targets


def fetch_pr_commits(api_url: str, token: str, opener=urllib.request.urlopen) -> list[dict[str, Any]]:
    """Fetch every commit page; fail closed if pagination cannot be proven complete."""
    base_url = f"{api_url.rstrip('/')}/commits"
    page_number = 1
    url = f"{base_url}?per_page=100&page={page_number}"
    visited: set[str] = set()
    commits: list[dict[str, Any]] = []
    while url:
        if url in visited:
            raise ValidationError("GitHub API pagination repeated a page URL")
        visited.add(url)
        request = urllib.request.Request(
            url,
            headers={
                "Accept": "application/vnd.github+json",
                "Authorization": f"Bearer {token}",
                "X-GitHub-Api-Version": "2022-11-28",
            },
        )
        try:
            with opener(request, timeout=30) as response:
                payload = json.loads(response.read().decode("utf-8"))
                links = _link_targets(response.headers.get("Link", ""))
        except (urllib.error.URLError, TimeoutError, ValueError, UnicodeDecodeError) as exc:
            raise ValidationError(f"could not completely enumerate PR commits: {exc}") from exc
        if not isinstance(payload, list):
            raise ValidationError("GitHub PR commits response is not a JSON array")
        for item in payload:
            if not isinstance(item, dict) or not isinstance(item.get("commit"), dict):
                raise ValidationError("GitHub returned malformed commit data")
            sha = item.get("sha")
            if not isinstance(sha, str) or not re.fullmatch(r"[0-9a-f]{40}", sha):
                raise ValidationError("GitHub returned a commit without a valid full SHA")
            message = item["commit"].get("message")
            if not isinstance(message, str) or not message:
                raise ValidationError("GitHub returned a commit without a message")
        commits.extend(payload)
        next_url = links.get("next")
        if next_url:
            page_number += 1
            url = next_url
        elif len(payload) == 100:
            # GitHub may omit rel="next" when the result count is exactly one
            # full page. Probe the next page explicitly; only an empty terminal
            # page proves that all commits were enumerated.
            page_number += 1
            url = f"{base_url}?per_page=100&page={page_number}"
        else:
            url = ""
    if not commits:
        raise ValidationError("GitHub returned no commits for this pull request")
    return commits


def validate_pull_request(
    event: dict[str, Any],
    token: str,
    api_url: str = "https://api.github.com",
    opener=urllib.request.urlopen,
) -> list[str]:
    pr = event.get("pull_request")
    repository = event.get("repository")
    if not isinstance(pr, dict) or not isinstance(repository, dict):
        raise ValidationError("event payload lacks pull_request or repository metadata")
    number = pr.get("number")
    title = pr.get("title")
    full_name = repository.get("full_name")
    if not isinstance(number, int) or number < 1 or not isinstance(title, str) or not isinstance(full_name, str):
        raise ValidationError("event payload contains malformed PR metadata")
    errors: list[str] = []
    try:
        validate_message(title, allow_generated_merge=False, require_breaking_footer=False)
    except ValidationError as exc:
        errors.append(f"PR title: {exc}")
    commits = fetch_pr_commits(f"{api_url.rstrip('/')}/repos/{full_name}/pulls/{number}", token, opener)
    title_match = HEADER.fullmatch(title)
    if title_match and title_match.group("breaking"):
        has_breaking_footer = any(
            re.search(r"(?m)^BREAKING CHANGE: \S.*$", item["commit"]["message"])
            for item in commits
        )
        if not has_breaking_footer:
            errors.append(
                "PR title: a '!' breaking marker requires a non-empty "
                "BREAKING CHANGE: footer in a PR commit message"
            )
    for index, item in enumerate(commits, start=1):
        message = item["commit"]["message"]
        sha = item.get("sha", "unknown")
        try:
            validate_message(message)
        except ValidationError as exc:
            errors.append(f"commit {index} ({sha}): {exc}; subject={message.splitlines()[0]!r}")
    if not commits:
        errors.append("PR commit enumeration was empty")
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--message-file", type=Path)
    source.add_argument("--message")
    source.add_argument("--pull-request-event", type=Path)
    args = parser.parse_args(argv)
    try:
        if args.message_file is not None:
            validate_message(args.message_file.read_text(encoding="utf-8"))
        elif args.message is not None:
            validate_message(args.message)
        else:
            token = os.environ.get("GITHUB_TOKEN")
            if not token:
                raise ValidationError("GITHUB_TOKEN is required for pull-request validation")
            event = json.loads(args.pull_request_event.read_text(encoding="utf-8"))
            errors = validate_pull_request(event, token)
            if errors:
                for error in errors:
                    print(f"ERROR: {error}", file=sys.stderr)
                return 1
            print(f"Validated PR title and all commits for PR #{event['pull_request']['number']}.")
            return 0
    except (OSError, json.JSONDecodeError, ValidationError) as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1
    print("Valid commit message.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
