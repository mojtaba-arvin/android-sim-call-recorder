# Gateway capability status

Last reviewed: 2026-12-18

## Target repository

- Repository: `mojtaba-arvin/android-sim-call-recorder`
- Repository ID: `1461659929`
- Visibility: `public`
- Default branch: `main`
- Exact main SHA at this review: `f71644e0601639cf638a2ef765e0facd05dd1c4a`

## Configured Gateway instance

- Repository: `mojtaba-arvin/github-agent-gateway`
- Repository ID: `1485549376`
- Visibility: `public`
- GitHub App ID: `6081322`
- Immutable source commit: `f0449ac02c74de7bf2c195b63e70a8198f842d97`
- Skill version at that commit: `0.1.0-rc.2`
- Consumer config and Skill lock agree on repository, SHA and version.

## Registered operation relevant to current work

- Capability: `GH-020`
- Operation: `rest.pull_requests.update_branch`
- Registry state at the exact pinned Gateway commit: `live_verified`
- API: GitHub REST `PUT /repos/{owner}/{repo}/pulls/{pull_number}/update-branch`
- Required permissions: `pull_requests:write` and `contents:write` on the exact head repository.
- Semantics: merge the current base into the PR head (not a rebase); submit the expected head SHA; verify the refreshed head is no longer behind the current base.

## Live qualification state

**UNVERIFIED**

- GH-022 `gateway.instance.qualify` has not yet been executed for this target and operation.
- Target App installation, effective permission grants, Gateway actor authorization and operation-specific target eligibility have not been independently verified in this session.
- No Gateway Inbox mutation has been submitted.
- Do not infer successful Gateway availability from the presence of the lock/config or the registry's historical live-verification evidence.

## Task-v1 is separate

- `.github/agent-policy.json` currently has an empty `trusted_actor_ids` list.
- That list governs target-local read-only task-v1 (`inspect`, `test`, `build`) actor validation only.
- It is not evidence for or against central Gateway Inbox actor authorization and must not be used as a substitute for GH-022 qualification.

## Qualification evidence

- Status: `NOT_PERFORMED`
- Request ID: none
- Workflow run ID: none
- Requested target SHA: none
- Terminal result/read-back: none

Update this section only from the exact terminal GH-022 result and subsequent operation read-back. Never add credentials, tokens, private keys or secret values.

## Target commit-identity compatibility

- The pinned Gateway's GH-020 live acceptance evidence records update-branch commit `d68f5ec3ae7a6708d01f57cf0f6317e1b0128c0e` authored by `mojtaba-repository-automation[bot]`.
- This target's `scripts/check_commit_identity.py` allows only `github-actions[bot]` and `dependabot[bot]` automation authors, with the explicit `allow-automation-commits` label. The Gateway automation identity is not in that allowlist, and the label does not authorize it.
- Therefore GH-020's App-authored merge commit is not currently compatible with this target's required PR identity check. Do not use GH-020 to update this target's PR branches unless the target-owned identity contract is explicitly and safely changed. Do not weaken the validator to make the Gateway commit pass.
- For the current maintainer-owned PRs, use an ordinary, non-force, maintainer-authored merge commit from the current `main` into the PR head when an update is required; retain both parents and rerun the exact-head required checks.
