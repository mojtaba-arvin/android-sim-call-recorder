# Gateway capability status

Last reviewed: 2026-12-18

## Target repository

- Repository: `mojtaba-arvin/android-sim-call-recorder`
- Repository ID: `1461659929`
- Visibility: `public`
- Default branch: `main`
- Exact main SHA at this review: `b09c5f1dfe931fd71974899b39a1d15942ff1189`

## Configured Gateway instance

- Repository: `mojtaba-arvin/github-agent-gateway`
- Repository ID: `1485549376`
- Visibility: `public`
- GitHub App ID: `6081322`
- Immutable source commit: `f0449ac02c74de7bf2c195b63e70a8198f842d97`
- Skill version at that commit: `0.1.0-rc.2`
- Consumer config and Skill lock agree on repository, SHA and version.

## Registered operations relevant to current work

- **GH-020 — `rest.pull_requests.update_branch`**
  - Registry state at the exact pinned Gateway commit: `live_verified`.
  - Required permissions: `pull_requests:write` and `contents:write` on the exact head repository.
  - Semantics: merge the current base into the PR head (not a rebase); submit the expected head SHA; verify the refreshed head is no longer behind the current base.
- **GH-005 — `rest.refs.delete`**
  - Registry state at the exact pinned Gateway commit: `live_e2e_verified_with_non_atomic_delete_limit`.
  - Required permissions: `contents:write`, `administration:read`, `pull_requests:read`, `issues:read`, and `actions:read`.
  - Safety: checks default/protected status, active rulesets, open PR references, linked Issue work, and active workflows. Requires exact branch/default SHAs and either verified archive proof or explicit `DISCARD` confirmation for unique tree content.
  - Limitation: GitHub's delete-ref endpoint has no conditional SHA parameter. The expected-SHA check is a precondition, not an atomic compare-and-delete; the Gateway verifies absence after deletion.
- **GH-022 — `gateway.instance.qualify`**
  - Registry state at the exact pinned Gateway commit: `live_e2e_verified`.
  - Read-only qualification of the configured Gateway, exact target identity, App installation, repository scope, and explicit minimum permission grant.

## Live qualification state

<badge>GATEWAY_INSTANCE_QUALIFIED</badge>

GH-022 completed successfully for this target on 2026-12-18.

- Gateway Inbox Issue: [#9008](https://github.com/mojtaba-arvin/github-agent-gateway/issues/9008)
- Request ID: `android-sim-call-recorder-gh022-20261218-02`
- Preview run: [#50353444379](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50353444379)
- Queue run: [#50353573293](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50353573293)
- Terminal qualification run: [#50353642156](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50353642156)
- Terminal result: `status=ok`, `GATEWAY_INSTANCE_QUALIFIED`
- Qualification attestation SHA-256: `02ae2f1ceffe3caf9efac409e4bff5bbc3b92f6cd6fd7d94ead57943bb983c23`
- Verified target: repository ID `1461659929`, public visibility.
- Verified installation: App ID `6081322`, installation ID `189590100`.
- Verified granted permissions: `metadata:read`, `contents:write`, `administration:read`, `pull_requests:read`, `issues:read`, `actions:read`.

Qualification is read-only and is not authorization for an unrelated future mutation. Each privileged operation still requires its own explicit user intent, exact preflight, and post-operation read-back.

## Pending branch lifecycle operation

- Gateway Inbox Issue: [#9009](https://github.com/mojtaba-arvin/github-agent-gateway/issues/9009)
- Request ID: `android-sim-call-recorder-retire-old-338-branch-20261218-01`
- Operation: `rest.refs.delete` (GH-005)
- Ref: `heads/feat/issue-338-sdk-public-contract-v2`
- Expected branch SHA: `d0a1b83a1c0b046e04d0dbb217f43dbc659ef5d4`
- Expected default-branch SHA: `b09c5f1dfe931fd71974899b39a1d15942ff1189`
- Disposition: explicit `DISCARD` of superseded old blob versions after PR #357 merged and PR #354 closed.
- Status: `PENDING`; do not claim deletion until the terminal Gateway result and an independent target ref read-back both confirm absence.
- The replacement PR #357 is merged; its branch was automatically deleted. PR #354 is closed as superseded. No open PR or active workflow references the old branch at submission time.

## Task-v1 is separate

- `.github/agent-policy.json` currently has an empty `trusted_actor_ids` list.
- That list governs target-local read-only task-v1 (`inspect`, `test`, `build`) actor validation only.
- It is not evidence for or against central Gateway Inbox actor authorization and must not be used as a substitute for GH-022 qualification.

## Target commit-identity compatibility

- The pinned Gateway's GH-020 live acceptance evidence records update-branch commit `d68f5ec3ae7a6708d01f57cf0f6317e1b0128c0e` authored by `mojtaba-repository-automation[bot]`.
- This target's `scripts/check_commit_identity.py` allows only `github-actions[bot]` and `dependabot[bot]` automation authors, with the explicit `allow-automation-commits` label. The Gateway automation identity is not in that allowlist, and the label does not authorize it.
- Therefore GH-020's App-authored merge commit is not currently compatible with this target's required PR identity check. Do not use GH-020 to update this target's PR branches unless the target-owned identity contract is explicitly and safely changed. Do not weaken the validator to make the Gateway commit pass.
- For maintainer-owned PRs, use an ordinary, non-force, maintainer-authored merge commit from the current `main` into the PR head when an update is required; retain both parents and rerun the exact-head required checks.
