# Evidence registries

The registry envelope and category contract live in `registry.schema.json`. The current index is `records.v1.json`; it intentionally contains no evidence records yet. Do not seed it with synthetic entries that could be mistaken for project facts.

## Categories

- `decision`: accepted/rejected/deferred engineering decisions, rationale, alternatives, consequences.
- `experiment`: hypothesis, method, result (including negative/inconclusive/not-run), conclusion.
- `failure`: symptom, root-cause class, reproduction, resolution or safe resume point.
- `api_compatibility`: component, Android API interval, dependency version, and evidence level.
- `device_evidence`: device model/API/backend/route, incoming/outgoing repetition counts, and separate near-/far-end intelligibility.
- `agent_evaluation`: benchmark/dataset/agent/run versions, outcome, and evidence references.

## Provenance and freshness

Every record is bound to this repository, a branch, a full commit SHA, an owner, a source URI, and retrieval time. `created_at` and `updated_at` are timezone-aware. A freshness policy has an explicit `expires_at` and `refresh_trigger`; active records past expiry are stale and must not be used to justify a current decision. Refresh by appending a new record and superseding the old one; preserve the old record and explain why it was superseded.

`status=superseded` requires both `superseded_by` and `supersession_reason`. Other statuses must not set those fields. Duplicate record IDs are invalid. No record may contain phone numbers, ICCIDs, subscription/subscriber IDs, IMEI/IMSI, device serials, secrets/tokens, raw audio, recordings, or call content.

## Physical-device evidence boundary

A device record marked physical must have at least three incoming and three outgoing trials, with both near-end and far-end results assessed. A row is not a universal model/OEM claim: it applies only to its exact recorded device/build/backend/route context. CI/emulator evidence is always `ci_only`, never physical. A passing device evidence record is still not an automatic release approval.

## Write semantics

Treat records as append-only evidence. Never overwrite an earlier decision, failure, experiment, compatibility observation, or evaluation. Add a new record with a new ID and link supersession explicitly. The index may be updated to add records, but prior record payloads must remain byte-for-byte unchanged. Do not store secrets or raw user/device identifiers.

## Validation

The repository validator checks envelope shape, category-specific required fields, source and commit provenance, timestamps, freshness, privacy-sensitive key names, duplicate IDs, supersession links, and physical-device trial requirements. Unit fixtures use synthetic values only; fixtures are not project evidence.

Run:
```bash
python scripts/validate_agent_system.py
python -m unittest discover -s scripts/tests -p 'test_validate_agent_system.py' -v
```
