# Orchestrator runtime primitives

This package provides four deterministic primitives for the repository-local R&D runtime:

- `state_machine.py` enforces the task lifecycle from the versioned contract. Blocked tasks retain their safe resume state and require refreshed repository context before resuming. Validation failures require a root-cause note and revised verification plan. Completion is possible only from PR review after every acceptance criterion has evidence.
- `execution_ledger.py` appends JSONL events with a SHA-256 hash chain, serializes concurrent writers, verifies the existing chain before every append, and redacts sensitive fields before persistence.
- `github_sync.py` synchronizes issues, PRs, branch SHAs, and the exact required check context through a narrow GitHub REST port. Reads require explicit read grants. Progress comments require `write_issue_progress`, carry deterministic idempotency markers, and never duplicate after an interrupted session. Issue closure requires `write_issue_metadata`, an explicit approved `close_issue` gate, evidence mapped to every acceptance criterion, current SHA provenance, merged linked PRs, and successful exact-head required checks. Stale SHAs, cancelled checks, missing evidence, rate limits, and unauthorized writes fail closed.
- `planner.py` builds deterministic dependency-aware waves. It orders by numeric priority (lower is higher), separates overlapping file scopes, detects missing dependencies and cycles, and emits contract-shaped tasks whose individual steps fit 5–120 minute sessions.\n- `ci_feedback.py` inspects check runs, workflow runs, jobs, bounded job logs, and artifact metadata for one exact branch SHA. It classifies only explicit transient dependency/runner signatures as retry-eligible; source/test/policy/unknown/cancelled/stale results are never retried. A retry re-reads the branch SHA and reruns only the selected failed job.

## Authority boundary

The GitHub REST port defaults to an empty grant set. The caller must pass exact task grants; no environment token is read implicitly. The runtime has no merge, auto-merge, branch deletion, force-push, release, tag, publication, workflow-dispatch/cancel, repository-permission, or branch-protection operation. The only implemented write operations are idempotent issue progress comments and evidence-gated issue closure. Closing an issue is never automatic.

The live connector catalog was revalidated on 2026-11-30 with exact 89/89 name parity. This confirms names, not a blanket grant; task-relevant schemas and repository permissions must still be checked for each session. The active Protect main ruleset requires `Android CI / Required checks`, zero approvals, and resolved review threads. The local orchestrator does not mutate that ruleset.

Run the unit tests from the repository root:

```bash
python -m unittest discover -s agent-system/tests -p 'test_*.py' -v
```

The ledger is tamper-evident, not cryptographically signed. Its hash chain detects accidental or unauthorized modification when the trusted head hash is retained separately; it does not prevent an actor with write access from rewriting the entire file and recomputing the chain. Do not store raw tool arguments, secret values, phone numbers, call audio, transcripts, or subscription identifiers in events.
