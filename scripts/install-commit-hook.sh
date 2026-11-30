#!/bin/sh
set -eu
repo_root="$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)"
chmod +x "$repo_root/.githooks/commit-msg"
git -C "$repo_root" config --local core.hooksPath .githooks
printf '%s\n' "Installed .githooks/commit-msg for this clone."
