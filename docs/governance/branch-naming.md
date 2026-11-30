# Branch naming policy

## Canonical human-authored contract

Every new human-authored task branch must match this exact full-string pattern:

```regex
^(main|(feat|fix|test|docs|refactor|perf|ci|build|chore|audit|quality)/issue-[0-9]+-[a-z0-9]+(-[a-z0-9]+)*)$
```

Allowed type prefixes are exactly: `feat`, `fix`, `test`, `docs`, `refactor`, `perf`, `ci`, `build`, `chore`, `audit`, and `quality`. `main` is the only human-authored exception and must remain the repository default branch.

Examples:
- `feat/issue-123-add-audio-ingestion`
- `fix/issue-124-handle-empty-transcript`
- `test/issue-125-cover-service-recovery`
- `docs/issue-126-update-contributor-guide`
- `chore/issue-127-refresh-ci-cache`

Names such as `feature/foo`, `agent/foo`, `work/123-task`, `feat/foo`, `release/1.0`, `dependabot/*`, uppercase, underscores, whitespace, and additional path segments are invalid for human-authored branches.

## Issue linkage and slug

Before creating a human task branch, find or create one real, relevant, open Issue in this repository. Use its actual numeric issue number in `issue-<number>`; never invent a number or substitute a command/session/agent identifier. The slug must be concise lowercase ASCII kebab-case describing the work. Do not include agent identity, command/session IDs, dates, or opaque run identifiers.

Validate before branch creation where practical and always before pushing:

```sh
python scripts/validate_branch_name.py --branch feat/issue-123-add-audio-ingestion
```

A valid name exits zero. An invalid name prints the required format and exits non-zero.

## CI enforcement boundary

The existing `.github/workflows/android-ci.yml` workflow validates the actual `github.head_ref` in its `changes` job for every pull request targeting a supported base branch. The stable `Android CI / Required checks` aggregator fails closed when branch validation fails, reusing the repository's already-required check context. It is a PR-time gate after a ref exists; it does not prevent arbitrary Git ref creation. Do not claim that this workflow enforces names at branch creation. No bot exemption is configured: the repository's current branch inventory does not require one, and bot refs remain invalid in the validator.

## Legacy transition

The policy applies immediately to all newly created human-authored branches and PR heads. Existing refs are not silently reclassified as compliant and are not mass-renamed or deleted.

The following open PR heads were present at rollout and are preserved unchanged to avoid disrupting active work, CI, or review history:

| PR | Existing head | Head SHA | Status |
|---|---|---|---|
| [#76](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/76) | `feat/agent-state-machine-ledger` | `2ac22a993254dd7996c0c8b124db9443f2a2a213` | Legacy nonconforming open PR; preserve pending lossless migration |
| [#77](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/77) | `test/service-start-strategy-revalidation` | `8d9eb29782a26417a8de8ed3c376b6b768cb762c` | Legacy nonconforming open PR; preserve pending lossless migration |
| [#79](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/79) | `docs/issue-78-issue-title-contract` | `f67cca3d0bd17a931182c31c33c331324d6cc009` | Pre-existing open PR; name conforms to the canonical pattern |
| [#81](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/81) | `chore/issue-80-commit-identity-policy` | `e8cec5b7f13c71bbf5e61c68cd68cccddc302fbf` | Pre-existing open PR; name conforms to the canonical pattern |

Only #76 and #77 are naming violations. The #79 and #81 heads already satisfy the exact regex and link to real Issues #78 and #80; their pre-policy creation dates do not make their names nonconforming. A future migration of #76 or #77 must preserve each exact commit history and PR discussion: capture PR metadata/reviews/checks, create a compliant replacement branch/PR from the preserved commits, cross-link old and new PRs, and verify no work is lost. Do not rename an active head casually because GitHub may close the original PR. No active branch is renamed or deleted as part of this rollout.

Historical branches without open PRs are retained unless a separate audit proves deletion safe or a user-authorized migration is performed.

## Ownership and changes

This document and `scripts/validate_branch_name.py` define the policy. Keep the regex, tests, workflow, and examples synchronized. A future policy change requires a focused Issue and PR; do not introduce target-specific human exceptions.
