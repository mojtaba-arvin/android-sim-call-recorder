# Gateway capability status

Last reviewed: 2026-12-26

## Current consumer pin and qualification state

**GATEWAY_INSTANCE_QUALIFIED — Gateway v0.3.7 at immutable source `10e7da0acfaeb97cfb211df63517dc7183ba522a` is qualified for this public target's GH-005 branch lifecycle and GH-008 release publication permission sets.**

- Consumer config and Skill lock are upgraded together to the exact Gateway repository, immutable source SHA, and Skill version `0.3.7`.
- Target repository ID: `1461659929` (public); GitHub App ID: `6081322`; installation ID: `189590100`.
- Gateway repository ID: `1485549376` (public). The qualified deployed executor SHA observed in both requests is the same immutable `10e7da0acfaeb97cfb211df63517dc7183ba522a`.
- GH-022 qualification is permission-set-specific. Do not combine the two attestations into one broader grant.

### GH-022 — GH-005 branch deletion qualification

Gateway Inbox Issue [#14299](https://github.com/mojtaba-arvin/github-agent-gateway/issues/14299), request `android-beta4-gh022-gh005-20261224-01`, completed with terminal `status=ok` / `GATEWAY_INSTANCE_QUALIFIED` in run [#51444623189](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51444623189).

- Attestation SHA-256: `54ead333e125a531718b228f5aa411069f293f7b8db10896998fea3d233a868d`.
- Exact Gateway source: `10e7da0acfaeb97cfb211df63517dc7183ba522a`, Skill `0.3.7`.
- Verified permission subset: `actions:read`, `administration:read`, `contents:write`, `issues:read`, `metadata:read`, `pull_requests:read`.

### GH-022 — GH-008 standalone release publication qualification

Gateway Inbox Issue [#14296](https://github.com/mojtaba-arvin/github-agent-gateway/issues/14296), request `android-beta4-gh022-gh008-20261224-01`, completed with terminal `status=ok` / `GATEWAY_INSTANCE_QUALIFIED` in run [#51444304324](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51444304324).

- Attestation SHA-256: `d94d26f01926a52f048cacb519e4c778da56f7101577b9dc6b8866fa1ed23caf`.
- Exact Gateway source: `10e7da0acfaeb97cfb211df63517dc7183ba522a`, Skill `0.3.7`.
- Verified permission subset: `actions:read`, `contents:write`, `metadata:read`.

### GH-022 — GH-001 workflow dispatch qualification

Gateway Inbox Issue [#17385](https://github.com/mojtaba-arvin/github-agent-gateway/issues/17385), request `android-beta4-gh022-actions-write-20261226-01`, completed with terminal `status=ok` / `GATEWAY_INSTANCE_QUALIFIED` in run [#51963678695](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51963678695).

- Attestation SHA-256: `9d5f855b82435b929445e02e3868c7d38cf750f0ebb7011a8ccc8c50ec6b6dcf`.
- Exact Gateway source: `10e7da0acfaeb97cfb211df63517dc7183ba522a`, Skill `0.3.7`.
- Verified permission subset: `actions:write`, `contents:write`, `metadata:read`.

### GH-008 — beta.4 publication result

- The Gateway v0.3.7 registry exposes `rest.releases.publish_bundle` with `actions:read` and `contents:write`, matching the GH-022 permission qualification above. It supports the optional `workflow_binding` needed to bind the workflow source SHA separately from the immutable release-tag source SHA.
- Android candidate run [#51433651298](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51433651298) completed successfully from main workflow SHA `4c2c5ba24afba92f34a066ae79b1637099eeb789`, building immutable tag `app-debug-v0.1.0-beta.4-code.6` at source SHA `9cd680e3bfd71de09c70b60523bd69e6a319b6af`.
- Candidate artifact [#17705974180](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51433651298) is present and unexpired: `standalone-debug-candidate-app-debug-v0.1.0-beta.4-code.6`.
- The annotated tag object is `78ffaea7f4f994b508fb03fce3c6628ded2247e9`; it targets the immutable source SHA above.
- Android candidate run [#51433651298](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51433651298) first established the beta.4 immutable tag at source SHA `9cd680e3bfd71de09c70b60523bd69e6a319b6af`. The current publication workflow run [#51964163651](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51964163651) rebuilt from that exact tag using current main workflow SHA `e97084aec21dafbb68e27c4fb19ef742db0573fa`; build, API 24 install/launch smoke, candidate upload, and publish/read-back jobs all succeeded.
- Candidate artifact [#17918293648](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51964163651) is `standalone-debug-candidate-app-debug-v0.1.0-beta.4-code.6`, SHA-256 `45da548d059f9d18d1c1a83e983915b298b838015c42e36a9cd4e18628fd01e7`. All five payload files independently passed `sha256sum --check --strict`.
- Public GitHub prerelease [`app-debug-v0.1.0-beta.4-code.6`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6) (Release ID `498537698`) was published at `2026-12-26T15:06:20Z`. The Release is non-draft and prerelease; GitHub read-back verified exactly five uploaded assets:
  - APK: `008ed3b808e34ae771282cc333589671826442ea485c84c0c6bfb9382d132683`
  - provenance: `3b9f63ba449d316ae7309b52832053c6049e59461ff580ecc17de209c5350ed6`
  - release manifest: `fad3d46a1fe4b002dd8ab3057dae5c3ccacf3728c7aeca19052d6eeb18ec9874` 
  - release notes: `cac77c0eb6cda41d7e67d38474ff945318605777d31674b57d72429ba0238f2d`
  - SHA256SUMS: `3aa90863e4c02ac6d5ab7125ac8ca906c9ccb4d5398aeebacb12d74d5a146569`
- The direct GH-008 `rest.releases.publish_bundle` attempt (#17378) returned HTTP 403 before any Release mutation. The authorized fallback used Gateway GH-001 request [#17400](https://github.com/mojtaba-arvin/github-agent-gateway/issues/17400), dispatching the protected-main workflow with `confirm_publish=true`; its scoped `GITHUB_TOKEN` publish job and exact Release read-back succeeded. Do not replay the failed direct mutation.
- Owner authorization for public standalone `0.1.0-beta.4` / versionCode `6` as DEBUG / TEST prerelease only is recorded in Android Issue #494. Production signing, Play Store distribution, and physical-device/two-way compatibility claims remain excluded.

### Branch lifecycle — 2026-12-26

- Gateway GH-005 request [#17426](https://github.com/mojtaba-arvin/github-agent-gateway/issues/17426) completed with terminal `status=ok` in Apply run [#51966952479](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51966952479). It deleted `heads/chore/issue-494-gateway-pin-beta4-release` at expected SHA `ab0fcf47e1cf70375d4e90140f857b07a188a7d7` with HTTP 204 and exact-ref read-back HTTP 404.
- Gateway recorded `unique_content_discarded=false` and `merged_pr_content_preserved=true`. The three changed files were preserved by merged replacement PR #510 at head `fc555a17934eb34bebaeb1365c4ea33f1f901d8c` / merge commit `e97084aec21dafbb68e27c4fb19ef742db0573fa`.
- PR #507 is closed/superseded; PR #510 and PR #511 are merged. PR #512 is the only open PR and its documentation branch will be removed after merge. No stale product branches remain; only protected `main` and the temporary PR #512 branch exist at capture.
- Issue #494 is closed. Issue #454 remains the machine-maintained `bootstrap:state` index and is excluded from product issue cleanup.

---

## Historical qualification snapshot — Gateway v0.2.1 (2026-12-23)

## Current consumer pin and qualification state

**GATEWAY_INSTANCE_QUALIFIED — the exact Gateway v0.2.1 consumer pin is qualified for GH-005 branch deletion and GH-008 SDK publication.**

- Consumer config: `.github/agent-gateway.json` pins `mojtaba-arvin/github-agent-gateway@ae2c2dc23f7056016981f232f52e8bf6d718bd50`, Gateway Skill `0.2.1`.
- Consumer Skill lock: `.github/agent-gateway-skill.json` pins the same immutable ref and version `0.2.1`.
- Gateway `VERSION`, canonical Skill, executable operation registry, routing document, and capability catalog were inspected at the exact pinned source.
- Target repository ID: `1461659929` (public); GitHub App ID: `6081322`; installation ID: `189590100`.
- The consumer-pinned Gateway source is `ae2c2dc23f7056016981f232f52e8bf6d718bd50`. The Gateway Inbox executor used runtime source `567653cad71752ba2421d62181814c87a7a18c23`; do not conflate the pinned Skill ref with the current central executor runtime.

### GH-022 — GH-005 branch deletion permission qualification

Gateway Inbox Issue [#12468](https://github.com/mojtaba-arvin/github-agent-gateway/issues/12468), request `androidsim-gh022-branch-delete-20261222-2350`, completed with `GATEWAY_INSTANCE_QUALIFIED` in terminal run [#51155163753](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51155163753).

- Attestation SHA-256: `a7c436c632f87b4173b32764cecd5b7b3ef86b4286a0c65518c8f727551c7f63`.
- Exact source: Gateway `ae2c2dc23f7056016981f232f52e8bf6d718bd50`, Skill `0.2.1`.
- Verified permission subset: `actions:read`, `administration:read`, `contents:write`, `issues:read`, `metadata:read`, `pull_requests:read`.

### GH-022 — GH-008 SDK publication permission qualification

Gateway Inbox Issue [#12471](https://github.com/mojtaba-arvin/github-agent-gateway/issues/12471), request `androidsim-gh022-sdk-publish-20261222-2355`, completed with `GATEWAY_INSTANCE_QUALIFIED` in terminal run [#51156367689](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51156367689).

- Attestation SHA-256: `7649a1607420243f02f147128f3ea4bcd24c8f918bc01127ff97ca4584f011ff`.
- Exact source: Gateway `ae2c2dc23f7056016981f232f52e8bf6d718bd50`, Skill `0.2.1`.
- Verified permission subset: `actions:write`, `contents:write`, `metadata:read`.
- The two GH-022 attestations qualify separate minimum permission sets; neither should be represented as a single attestation granting every permission.

### GH-005 — terminal branch lifecycle evidence

Both obsolete issue branches were retired through Gateway GH-005 under the Gateway runtime's owner-standing branch lifecycle policy. The policy digest is `fe68d4effbaa3894a5158c68016cc60942232b9153069a086361d654756f626b`; owner ID `6056661`; target owner `mojtaba-arvin`. GitHub's delete-ref endpoint has no conditional SHA parameter, so the Gateway recorded `expected_sha_guard=true`, `atomic_sha_guard=false`, and performed exact-ref read-back.

- Gateway request [#12495](https://github.com/mojtaba-arvin/github-agent-gateway/issues/12495), run [#51158848850](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51158848850): deleted `heads/docs/issue-464-capability-roadmap-status` at expected SHA `e09821b17d820c1d1293d368f4498dd347c95fc6`, with expected main `a4d240e575567ce0e98da15524b74024cc1f510e`. Disposition `DISCARD`; only obsolete unique path `.github/agent-capability-status.md` was discarded. Exact-ref read-back returned HTTP 404 / `not_found`.
- Gateway request [#12501](https://github.com/mojtaba-arvin/github-agent-gateway/issues/12501), run [#51159170100](https://github.com/mojtaba-arvin/github-agent-gateway/actions/runs/51159170100): deleted `heads/chore/issue-423-gateway-consumer-pin-v0.2.1` at expected SHA `add50cc91dd9d1015c28b55f43c29b6186815435`, with expected main `a4d240e575567ce0e98da15524b74024cc1f510e`. Disposition `DISCARD`; only obsolete unique path `.github/agent-capability-status.md` was discarded. Exact-ref read-back returned HTTP 404 / `not_found`.
- The consumer pin and Skill lock are preserved in merged PR #476. No application implementation was discarded.

### GH-008 — owner-authorized SDK publication

- The owner-authorized first candidate remains `sdk-v0.1.0-beta.1`; authorization is recorded in Android Issue #373.
- Public prerelease [`sdk-v0.1.0-beta.1`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1) was published on 2026-12-22. Its annotated tag object `e9c02df2d873c58c6b0e85be5c16b3077b567bc3` points to exact source commit `fe9d61d2ec09180180220420f8def049c49d72b6`.
- The corrected SDK workflow was dispatched from protected `main` and completed successfully in run [#51176660951](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51176660951), on main SHA `bba5c7d753eee968272a7c64017a471c6e90da17`. Both `Test and assemble SDK AAR` and `Publish SDK AAR` jobs succeeded; the build job ran unit tests, lint, API checks, AAR assembly and the independent external consumer verification.
- The published Release contains `callrecorder-sdk-0.1.0-beta.1.aar` (SHA-256 `e6099080928168554b132782ad4266c324038a9aed92d0dc8c55f9b648008ee1`), `callrecorder-sdk-shizuku-0.1.0-beta.1.aar` (SHA-256 `f7b61278b970b890133cf86b7339cbbf60389d395d7ca4797b9bda3278bfe62b`), `SDK-ARTIFACTS.json`, `release-manifest.json`, and `SHA256SUMS.txt`; GitHub asset digests were independently read back.
- The earlier GH-008 request #12552 was not retried after its typed `RESULT_UNCONFIRMED`; the immutable tag was preserved and the corrected main-ref workflow was dispatched through the qualified Gateway path. No Maven repository or coordinates are published.

### Other operation boundaries

- **GH-001 — workflow dispatch:** standalone Debug/Test release workflow run [#50813043146](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/50813043146) succeeded. SDK publication will use GH-008's single-request orchestration instead of a separate GH-001 dispatch.
- **GH-007 — annotated tag:** Gateway archive-proof request [#11874](https://github.com/mojtaba-arvin/github-agent-gateway/issues/11874) created and independently read back an archive tag/tag-object SHA. This is branch-lifecycle evidence only, not the SDK release tag.
- **GH-020 — guarded PR branch update:** do not use. The current target-owned commit identity contract does not permit `mojtaba-repository-automation[bot]` commits, and no exact GH-022 qualification for `pull_requests:write` / `workflows:write` exists. Dependabot branch refresh continues through native Dependabot rebase requests; no direct branch-ref mutation is attempted.
- The public standalone Debug/Test APK beta.3 is already published and verified. It is debug-signed and explicitly not for production.
- No SDK Maven publication, production-signed APK, Play Store release, or physical-device/two-way cellular compatibility claim is made. Emulator CI does not establish far-end call audio.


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
