# Commit message policy

## Scope and merge behavior

This is the single normative source for commit subjects and pull-request titles. It applies prospectively to new commits and PR updates; it does not retroactively invalidate or rewrite existing history.

The repository permits merge, squash, and rebase merges. The default engineering workflow prefers merge commits to preserve reviewable commit history. Therefore:
- every commit subject in a PR is validated;
- every PR title is validated because squash merge may use it as the resulting commit subject;
- GitHub-generated merge subjects are allowed only through the narrow patterns implemented by the validator;
- rebased commits retain their original subjects and are validated like every other commit.

## Header contract

Use:

```text
<type>(<optional-kebab-case-scope>)!: <lowercase action-oriented summary>
```

Examples:

```text
feat(sdk): expose capture status to host applications
fix(recording): preserve cleanup ownership after cancellation
test(audio): cover AudioRecord initialization failure
docs(compat): clarify the experimental API floor\ndeprecate(sdk): mark the legacy facade deprecated
ci(android): validate every PR commit subject
build(deps): update Android Gradle Plugin
chore(git): document commit message policy
```

Rules:
- Type is lowercase and must be one of: `build`, `chore`, `ci`, `compat`, `db`, `docs`, `feat`, `fix`, `deprecate`, `perf`, `probe`, `refactor`, `release`, `revert`, `security`, `style`, `test`, `ui`.
- Scope is optional. When present it must be lowercase kebab-case; do not invent a scope just to fill the parentheses.
- Summary is required, begins with a lowercase letter or digit, and must not end in a period.
- Maximum subject length is 100 characters, including type and scope.
- No leading/trailing whitespace, tabs, or repeated spaces in the subject.
- Prefer imperative, specific summaries. Imperative quality and whether a change is sufficiently atomic remain editorial review responsibilities, not regex claims.
- Breaking changes use `!` immediately before the colon and require a non-empty `BREAKING CHANGE: ...` footer in the full commit message. A PR title containing `!` requires at least one full PR commit message to carry a non-empty `BREAKING CHANGE:` footer. Each commit subject that itself contains `!` must also carry its own footer.
- Do not use vague subjects such as `updates`, `work`, `misc`, `fix stuff`, or `WIP`.

## Exceptions

Only GitHub-generated merge subjects matching the validator's explicit merge-message patterns are exempt. Bot-authored commits are not exempt; Dependabot subjects must follow the same header contract. Revert commits use the `revert` type and should identify the reverted change in the summary/body.

## Validation

Run one message:

```sh
python3 scripts/validate_commit_message.py --message "fix(recording): preserve cleanup ownership"
```

Validate a commit-msg file:

```sh
python3 scripts/validate_commit_message.py --message-file .git/COMMIT_EDITMSG
```

Install the advisory local hook for this clone:

```sh
sh scripts/install-commit-hook.sh
```

The installer sets the hook executable and configures this clone's local `core.hooksPath`. The hook is local feedback and can be bypassed or omitted. CI independently validates the PR title and every commit in the PR through the GitHub API. API pagination, malformed responses, missing commit data, and validation failures fail closed. CI is a PR-time control, not a branch-creation hook.

## Legacy transition

The main history contains legacy subjects that predate this policy, including imperative sentence-case subjects and generated merge commits. They remain unchanged. Shared/open PR history is never rewritten merely to satisfy the new prospective policy. New commits and PR titles must comply. A legacy open PR may require a new compliant commit/PR or a scoped migration that preserves all original history and review metadata.

## Ownership

Keep the type list, grammar, validator, tests, local hook, and CI behavior synchronized. Other contributor/agent documents must link here instead of duplicating a second contract.
