# Gateway capability status

Last reviewed: 2026-12-22

## Current consumer pin and qualification state

**UNQUALIFIED — consumer pin updated; exact-source qualification pending.** The consumer config and Skill lock now point to the same immutable Gateway v0.2.1 source. No operation is authorized by the historical GH-022 attestation until a fresh qualification is terminal and read back.

- Consumer config: `.github/agent-gateway.json` pins `mojtaba-arvin/github-agent-gateway@ae2c2dc23f7056016981f232f52e8bf6d718bd50`, Gateway Skill `0.2.1`.
- Consumer Skill lock: `.github/agent-gateway-skill.json` pins the same exact ref and version `0.2.1`.
- Gateway `VERSION` and `skills/github-agent-gateway/SKILL.md` were read at that exact immutable commit; `VERSION` is `0.2.1`. The executable registry and capability catalog were also inspected at the same SHA.

## Historical GH-022 permission evidence — 2026-12-21

Gateway Inbox Issue [#11524](https://github.com/mojtaba-arvin/github-agent-gateway/issues/11524), request `android-sim-call-recorder-gh022-release-permissions-20261221-05`, returned `GATEWAY_INSTANCE_QUALIFIED` with terminal run [#50795574764](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/50795574764). Its attestation digest is `b21aed3f85727741c246c59c7b49665094752685739ff28f47b40774c7ddeb66`.

**Important source binding:** this attestation records Gateway ref `f0449ac02c74de7bf2c195b63e70a8198f842d97`, Skill `0.1.0-rc.2`, and the following target App installation permissions at qualification time:

- Target repository ID: `1461659929` (public)
- GitHub App ID: `6081322`
- Installation ID: `189590100`
- Granted: `actions:write`, `contents:write`, `administration:read`, `issues:read`, `metadata:read`, `pull_requests:read`

This is historical installation/permission evidence only. It does **not** qualify the current consumer pin `3a4c4339...` / Skill `0.2.0`, nor the later live Gateway v0.2.1 source. Do not copy the old attestation's `GATEWAY_INSTANCE_QUALIFIED` result to either newer source. Issue [#423](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/423) owns the consumer source reconciliation and fresh exact-source GH-022 qualification.

## Operation-specific evidence and boundaries

- **GH-001 — workflow dispatch:** exact target workflow run [#50813043146](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/50813043146) succeeded for the owner-authorized standalone Debug/Test release workflow.
- **GH-007 — annotated archive tag:** Gateway request [#11874](https://github.com/mojtaba-arvin/github-agent-gateway/issues/11874) created and independently read back the archive-proof tag and tag-object SHA. This is branch-lifecycle evidence only, not the SDK publication tag.
- **GH-005 — branch deletion:** historical attestation #11524 recorded `contents:write`, `administration:read`, `pull_requests:read`, `issues:read`, and `actions:write` (which includes read). This is permission evidence for the old `f0449...` source only; it is not current-pin qualification. Each future deletion still requires exact-source qualification, request-specific lifecycle evidence and exact-ref read-back. The PR #463 branch disappeared automatically after merge; no GH-005 deletion is claimed for it.
- **GH-020 — guarded PR branch update:** current Gateway main v0.2.1's executable contract requests `pull_requests:write`, `contents:write`, and `workflows:write`; the permission reference explains the workflow scope for PR diffs containing workflow files, while the catalog lists the base PR/contents grants. The historical GH-022 attestation contains only `pull_requests:read`; it does not authorize GH-020. Do not use GH-020 until a fresh exact-source GH-022 confirms the required installation grants and the target consumer Skill/catalog are aligned. The current v0.2.1 source requires `pull_requests:write`, `contents:write`, and `workflows:write` for this operation; the old attestation does not authorize it. No direct branch-ref mutation is attempted; stale Dependabot PR branch #466 remains pending a qualified Gateway update or a separately tracked fresh-branch replacement; PR #467 has since rebased to the current main base.
- **GH-008 — SDK publication:** not qualified/completed for this Android target. The current v0.2.1 `publish_from_workflow` path requires `actions:write` and `contents:write`; no `administration:write` is required. No SDK tag or GitHub Release is created. Fresh GH-022 for the exact v0.2.1 pin, operation-specific qualification, owner authorization and exact artifact/tag/read-back gates tracked under #423 must all complete first.
- The public standalone Debug/Test APK beta.3 is already published and verified. It is debug-signed and explicitly not for production. No SDK tag/Release, Maven publication, production-signed APK or Play Store release is claimed.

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
