# R&D Agent Task Contract

Version: 1.0.0
Schema: [task.schema.json](../agent-system/contracts/task.schema.json)  
Specialist roles: [specialist-roles.v1.json](../agent-system/contracts/specialist-roles.v1.json)
Charter: [R&D Agent System Charter](RD_AGENT_CHARTER.md)
Last reviewed: 2026-11-30

## Purpose

Every agent session receives one explicit, versioned task envelope. The envelope prevents stale repository context, ambiguous authority, untestable acceptance criteria, and unsupported completion claims. It is runtime-neutral: an orchestrator may be implemented in Python, TypeScript, or another approved runtime, but it must validate inputs and outputs against the same schema.

## Required input

- GitHub issue reference and repository identity.
- Fresh context snapshot: capture time, exact branch/base SHA, active PR, and relevant Actions run IDs with tested SHAs and states.
- One observable objective, scope, non-goals, risk classification, and issue dependencies.
- Acceptance criteria with stable IDs and a verification method.
- Explicit tool grants and forbidden actions. Missing grants mean denied.
- Approval gates for owner-controlled operations.
- Session-sized plan with per-step estimates and dependencies.
- Positive checks, negative/failure cases, and privacy review requirement.

## State transitions

Allowed lifecycle:

```text
discovered -> triaged -> ready -> in_progress -> validation -> pr_review -> done
      |          |         |          |             |           |
      +----------+---------+----------+-------------+----------> blocked
```

Rules:
- A task may move to blocked from any non-terminal state when a dependency, approval, device, permission, or evidence gate prevents safe progress.
- A blocked task resumes at its recorded safe state after the blocker is resolved; it must refresh repository context before continuing.
- done is terminal and requires all mandatory acceptance criteria to be met with evidence tied to the relevant SHA or device record.
- failed validation returns the task to in_progress only after a root-cause note and a revised verification plan are recorded.
- Never mark done because a commit exists, a PR is open, or a workflow is merely queued/in progress.

## Tool permission model

Tool grants are allow-lists, not suggestions. The runtime must check the requested action against the task's grants before dispatch. A grant does not override the charter's forbidden actions or owner-approval gates.

The live connector-to-semantic mapping is maintained in [the GitHub tool capability inventory](../agent-system/tooling/GITHUB_TOOL_CAPABILITY_INVENTORY.md) and [its machine-readable map](../agent-system/tooling/github-capability-map.v1.json). At session start, refresh the runtime tool catalog and compare it with that inventory. New or changed tools default to deny until reviewed. A semantic grant (for example, `write_feature_branch`) must be mapped to exact tool names, argument constraints, repository, branch, and expected SHA; it is not blanket permission to invoke every mutation exposed by the connector.

Mandatory argument constraints include:
- File writes always name a non-default branch; updates also include the current blob SHA.
- Issue/PR state changes are separate high-risk operations, not implied by permission to update progress text.
- Review submission never permits self-approval.
- Ref movement, deletion, merge, auto-merge, ruleset/permission changes, release, and publishing remain denied unless a distinct approval gate explicitly authorizes the exact operation.
- Rate-limit headers and Retry-After are not exposed by the current connector wrappers; 403/429 and secondary-limit errors require stop-and-classify behavior, not blind retries.


Default profiles:

| Role | Grants | Explicit exclusions |
|---|---|---|
| Research | read_repository, read_issues, read_official_web_sources | all write operations, secrets, merge/release |
| Architecture / platform review | read_repository, read_issues, read_official_web_sources, read_actions, read_logs | code writes, issue closure, merge/release |
| Implementer | read_repository, read_issues, write_issue_progress, create_branch, write_feature_branch, create_pull_request, run_tests, read_actions, read_logs | default-branch writes, merge, ruleset changes, release/tag/publish |
| Test / CI analyst | read_repository, read_issues, run_tests, read_actions, read_logs, read_artifacts | code writes unless separately granted; merge/release |
| Security / privacy | read_repository, read_issues, read_actions, read_logs, read_official_web_sources | policy changes, permission grants, secrets, merge/release |
| Documentation | read_repository, read_issues, write_issue_progress, create_branch, write_feature_branch, create_pull_request, read_actions | product behavior changes, merge/release |

## Evidence requirements

Evidence records must identify the evidence type, stable reference, exact head SHA when applicable, and the specific claim supported. Workflow evidence must refer to the tested SHA, not merely the PR number. Physical-device evidence must identify the tested device/build/API/carrier/SIM/route and separately assess near-end and far-end intelligibility without uploading call audio or personal identifiers.

Evidence is not transferable across different SHAs unless the claim is independent of the changed content and that independence is explained. A cancelled or stale workflow is not a successful check.

## Failure and handoff

On a tool error, timeout, rate limit, cancelled workflow, or process interruption:
1. Preserve the last known state and evidence references.
2. Refresh GitHub state; do not assume the last mutation succeeded.
3. Classify the failure as product/source, test/fixture, build/toolchain, CI runner/environment, GitHub/API permission/rate-limit, or unknown.
4. Retry only idempotent operations or confirmed transient failures.
5. If human action is required, record the exact action, reason, options/consequences, evidence, and safe resume point.

## Output contract

At session completion, the agent reports:
- Outcome and state (complete, partial, blocked, failed).
- Exact branch and commit SHA; PR URL if created.
- Acceptance criteria met, unmet, and blocked by stable ID.
- Tests/checks, exact SHA, workflow run/job URLs, and relevant artifact references.
- Files and docs changed, security/privacy/licensing review status, and remaining limitations.
- Next unblocked task or the specific owner/device/permission decision required.

## Validation

The orchestrator must validate task envelopes before execution and validate completion reports before changing issue state. Invalid, incomplete, stale, or unauthorized contracts fail closed. Contract changes require a schema version change and benchmark updates.

See [AGENTS.md](../AGENTS.md) for repository workflow rules and [the GitHub agent workflow](../.github/AGENT_GITHUB_WORKFLOW.md) for GitHub-specific operating procedures.


## GitHub synchronization and planning

- `GitHubRESTPort` uses the standard-library HTTP transport with an injected token and an empty grant set by default. Reads require `read_issues`, `read_repository`, and/or `read_actions`; progress comments require `write_issue_progress`; closure requires `write_issue_metadata` plus an approved `close_issue` gate. The adapter does not read tokens from the environment or persist them.
- Progress comments include a deterministic marker. If a process stops after the remote comment succeeds but before the ledger records it, the next run finds the marker and does not post a duplicate.
- Issue closure requires every acceptance criterion to be met, evidence mapped to every criterion, exact SHA evidence (or a physical-device record with no source-code SHA), no unresolved issue dependencies, all linked PRs merged, and the exact required check successful. A cancelled, skipped, pending, stale, or missing required check is not success. The issue's `updated_at` is rechecked immediately before closure.
- The local orchestrator cannot merge PRs, enable auto-merge, delete branches, force-push, release, tag, publish, dispatch/cancel workflows, change permissions, or change branch protection. Those operations are not implemented, even if a caller attempts to request them.
- The REST adapter can inspect `Retry-After` and performs only bounded retries for HTTP 429 responses that provide it and transient 5xx responses. The connected GitHub tool wrappers do not expose rate-limit headers; their 403/429 responses must still be classified rather than blindly retried.
- The planner orders unblocked issues by numeric priority (lower values first), forms independent waves, separates overlapping file scopes, detects missing dependencies/cycles, and emits task-contract-shaped envelopes. Each plan step is constrained to 5–120 minutes and includes explicit acceptance criteria, verification, tool grants, and forbidden actions.

The GitHub tool inventory was revalidated on 2026-11-30 with exact 89/89 name parity. Current repository metadata reports admin permission and the active `Protect main` ruleset (ID `27531148`); the only required check context is `Android CI / Required checks`. This is an observation, not permission for the local orchestrator to mutate repository protection.


### Exact GitHub REST grant mapping

The local adapter maps semantic task grants to only these endpoints:

| Grant | Allowed operation |
|---|---|
| `read_issues` | `GET /issues`, `GET /pulls`, `GET /issues/{number}`, `GET /issues/{number}/comments` |
| `read_repository` | `GET /git/ref/heads/{branch}` |
| `read_actions` | `GET /commits/{sha}/check-runs` |
| `write_issue_progress` | `POST /issues/{number}/comments`, only after exact-head validation and idempotency lookup |
| `write_issue_metadata` | `PATCH /issues/{number}` with only `state=closed`, only after the explicit approved `close_issue` gate and evidence checks |

The adapter has no endpoint for PR merge, branch deletion, force-push, release/tag, publication, workflow dispatch/cancel, repository permission changes, or ruleset changes. It requires the caller to inject a token and an explicit grant list; it never reads a token implicitly from the environment. The default grant list is empty (deny all). The GitHub connector inventory is separately revalidated by exact 89/89 name parity; the REST mapping above is a local adapter contract, not an expansion of connector permissions.



## Specialist interface contracts

The role registry defines seven specialist IDs, each with a closed input JSON Schema bound to its role ID, a closed role-specific output JSON Schema, a task-grant ceiling, forbidden high-risk actions, and explicit handoff conditions. A role ceiling is not a task grant: the task envelope must still provide the exact grants for the current session. The validator rejects missing/duplicate roles, unknown grants/actions, write access for read-only specialists, merge/release authority, open-ended schemas, and incomplete evidence/handoff outputs.
