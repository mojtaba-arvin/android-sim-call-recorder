# Human approval handoffs

The versioned contract is `approval-handoff.schema.json`; deterministic validation is implemented in `agent-system/orchestrator/approval_handoff.py`.

## Reserved operations

The envelope is for owner-reserved actions: production signing, privileged Android permissions, material dependency/license acceptance, ruleset/repository-permission changes, release tags/publication, APK publication, and physical-device acceptance. A valid envelope is a request record, not an execution capability.

## Exact-action approval binding

Each request contains a source commit SHA and an action descriptor with a target and SHA-256 digest of the canonical arguments. The approval binding hashes the request ID, source SHA, required permission, and complete action descriptor. Changing the target, argument digest, permission, or source SHA invalidates the approval. Approval expires; stale, changed, or replayed requests fail closed.

Never put raw secret values, signing keys, passwords, phone numbers, ICCIDs, subscription IDs, device serials, or call audio into the envelope. Store only an argument digest and safe rationale. Approval identity is recorded as a real GitHub login supplied by the approval system; this validator does not independently authenticate that identity.

## State model

- `pending`: request awaits owner action; no approval object exists.
- `approved`: exact request scope and source SHA were approved before expiry.
- `rejected`: rejection actor, timestamp, and reason are retained.
- `expired`: expiry time has elapsed; it cannot be used for execution.
- `executed`: approval and a source-bound execution evidence link are both present.

No automatic approval, simulated reviewer, or execution tool is provided. The schema and validator only validate the handoff contract. A downstream executor must independently re-read current state and obtain the owner's actual approval before any reserved operation.

Run the contract tests with:
```bash
python -m unittest discover -s agent-system/tests -p 'test_approval_handoff.py' -v
```
