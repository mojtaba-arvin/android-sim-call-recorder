# Gateway capability status

Last reviewed: 2026-12-21

## Current GH-022 qualification — 2026-12-21

**GATEWAY_INSTANCE_QUALIFIED** for the exact target repository and configured Gateway App installation.

- Gateway Inbox Issue: [#11524](https://github.com/mojtaba-arvin/github-agent-gateway/issues/11524)
- Request ID: `android-sim-call-recorder-gh022-release-permissions-20261221-05`
- Preview run: [#50795356499](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50795356499)
- Queue run: [#50795499403](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50795499403)
- Terminal qualification run: [#50795574764](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50795574764)
- Terminal result: `status=ok`, `GATEWAY_INSTANCE_QUALIFIED`
- Qualification attestation SHA-256: `b21aed3f85727741c246c59c7b49665094752685739ff28f47b40774c7ddeb66`
- Gateway pin: `mojtaba-arvin/github-agent-gateway@f0449ac02c74de7bf2c195b63e70a8198f842d97`, skill `0.1.0-rc.2`
- Target: public repository ID `1461659929`.
- Installation: GitHub App ID `6081322`, installation ID `189590100`, verified.
- Granted permissions: `actions:write`, `contents:write`, `administration:read`, `issues:read`, `metadata:read`, `pull_requests:read`.

This supersedes the 2026-12-18 qualification below, which observed only `actions:read`. The current installation now has the Actions write grant required for owner-triggered workflow dispatch. Gateway PR [#11488](https://github.com/mojtaba-arvin/github-agent-gateway/pull/11488) added release publication to the dedicated Release App profile; PR [#11523](https://github.com/mojtaba-arvin/github-agent-gateway/pull/11523) reduced workflow-backed release publication to the minimum `actions:write` + `contents:write` permissions. Both are merged; current Gateway main is `db9331b05f9bc8bb4f7ac50930b9dbe661dba961`.

The qualification proves the App installation and permission map only. It is not authorization for publication; the public debug release still requires the separate explicit owner-triggered Gateway request and exact artifact/read-back verification.

---


Historical qualification snapshot: 2026-12-18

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

**GATEWAY_INSTANCE_QUALIFIED**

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

## Completed branch lifecycle operation

- Gateway Inbox Issue: [#9009](https://github.com/mojtaba-arvin/github-agent-gateway/issues/9009)
- Request ID: `android-sim-call-recorder-retire-old-338-branch-20261218-02`
- Operation: `rest.refs.delete` (GH-005)
- Ref: `heads/feat/issue-338-sdk-public-contract-v2`
- Previous branch SHA: `d0a1b83a1c0b046e04d0dbb217f43dbc659ef5d4`
- Default-branch SHA checked: `b09c5f1dfe931fd71974899b39a1d15942ff1189`
- Disposition: explicit `DISCARD`, authorized by the repository owner.
- Terminal result: `status=ok`, Gateway execution run [#50354467152](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50354467152).
- Preview run: [#50354252513](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50354252513); queue run: [#50354382119](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50354382119).
- Mutation evidence: GitHub DELETE returned HTTP 204. Gateway read-back returned HTTP 404 `not_found`; a separate target ref lookup also returned 404.
- Gateway's bounded tree audit reported five discarded paths: `.github/workflows/android-ci.yml`, `app/src/androidTest/java/com/mojtaba/simcallrecorder/SimCallRecorderSdkIntegrationTest.kt`, `app/src/debug/java/com/mojtaba/simcallrecorder/ProcessDeathHarnessActivity.kt`, `callrecorder-sdk/src/main/java/com/mojtaba/simcallrecorder/sdk/SdkPublicModels.kt`, and `callrecorder-sdk/src/main/java/com/mojtaba/simcallrecorder/sdk/SimCallRecorderSdk.kt`.
- Post-deletion source review against main confirmed the old differences were superseded: the workflow's old branch-specific conditions were replaced by the new PR #357 path; the integration test now covers manual microphone capture and rejects privileged capture without a handle; process-death recovery now removes stale partials while retaining the active capture partial; the SDK model file is text-identical; and the SDK facade now permits a missing handle only for manual speakerphone capture while requiring a live opaque handle for privileged modes.
- Gateway reported `changed_path_count=31`, `ahead_by=4`, `behind_by=19`, `unique_content_discarded=true`, `transferred_to_open_pr=false`, and `merged_pr_content_preserved=false`. No old branch history or content is claimed to have been preserved. The post-deletion review found no remaining unique behavior requiring transfer.
- Replacement PR #357 is merged at `b09c5f1dfe931fd71974899b39a1d15942ff1189`; superseded PR #354 is closed. PR #357's branch was automatically deleted on merge.

## Task-v1 is separate

- `.github/agent-policy.json` currently has an empty `trusted_actor_ids` list.
- That list governs target-local read-only task-v1 (`inspect`, `test`, `build`) actor validation only.
- It is not evidence for or against central Gateway Inbox actor authorization and must not be used as a substitute for GH-022 qualification.

## Target commit-identity compatibility

- The pinned Gateway's GH-020 live acceptance evidence records update-branch commit `d68f5ec3ae7a6708d01f57cf0f6317e1b0128c0e` authored by `mojtaba-repository-automation[bot]`.
- This target's `scripts/check_commit_identity.py` allows only `github-actions[bot]` and `dependabot[bot]` automation authors, with the explicit `allow-automation-commits` label. The Gateway automation identity is not in that allowlist, and the label does not authorize it.
- Therefore GH-020's App-authored merge commit is not currently compatible with this target's required PR identity check. Do not use GH-020 to update this target's PR branches unless the target-owned identity contract is explicitly and safely changed. Do not weaken the validator to make the Gateway commit pass.
- For maintainer-owned PRs, use an ordinary, non-force, maintainer-authored merge commit from the current `main` into the PR head when an update is required; retain both parents and rerun the exact-head required checks.
