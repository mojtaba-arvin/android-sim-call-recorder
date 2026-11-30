#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

git -C "$tmp" init -q
git -C "$tmp" config user.name "Commit Hook Test"
git -C "$tmp" config user.email "hook-test@example.invalid"
mkdir -p "$tmp/.githooks" "$tmp/scripts"
cp "$repo_root/.githooks/commit-msg" "$tmp/.githooks/commit-msg"
cp "$repo_root/scripts/validate_commit_message.py" "$tmp/scripts/validate_commit_message.py"
cp "$repo_root/scripts/install-commit-hook.sh" "$tmp/scripts/install-commit-hook.sh"

sh "$tmp/scripts/install-commit-hook.sh"
test "$(git -C "$tmp" config --local core.hooksPath)" = ".githooks"
printf 'fixture\n' > "$tmp/file"
git -C "$tmp" add file
git -C "$tmp" -c user.name="Commit Hook Test" -c user.email="hook-test@example.invalid" commit -m "test(git): verify local hook" >/dev/null

printf 'invalid\n' > "$tmp/file"
git -C "$tmp" add file
if git -C "$tmp" -c user.name="Commit Hook Test" -c user.email="hook-test@example.invalid" commit -m "WIP" >/dev/null 2>&1; then
  echo "Invalid commit unexpectedly passed the local hook." >&2
  exit 1
fi

echo "Local commit-msg hook accepts a valid subject and rejects an invalid subject."
