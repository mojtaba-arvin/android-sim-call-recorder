# Remote Vault Contract v1 (draft)

**Status:** proposal only — not a stable contract or a production server compatibility claim.  
**Contract version:** 1.0.0-draft.1  
**Parent client issue:** #144  
**Contract work:** #182

This directory is intentionally independent of Android implementation and of any one server.
A compatible implementation may be written in any language and deployed by any operator.

## Normative boundary

- The HTTP API is rooted at /v1; breaking wire changes require a new major path.
- Access tokens are issued by an external identity authority. This contract does not prescribe login,
  password storage, OAuth provider, or token issuance.
- Requests use TLS. Authenticated requests carry a bearer access token with the required scopes.
- Mutating requests require an Idempotency-Key scoped to subject, method and path. Servers retain
  keys for at least 24 hours. Replaying the same key and request returns the original logical result;
  reusing a key with a different request returns 409.
- Uploads are resumable by byte offset. Content-Range uses inclusive byte bounds, Content-Digest carries
  the RFC 9530 SHA-256 digest of that chunk, and Upload-Offset reports the next expected byte.
  Chunks cannot exceed the session chunkSizeBytes; the final chunk may be smaller. Completion
  verifies the declared whole-object length and SHA-256 before the recording is committed. A
  digest/length mismatch returns 422 and leaves the upload open for explicit retry or cancellation.
- A successful upload is not inferred from a timeout, connection close, or ambiguous response.
  A client may delete local media only after receiving and validating a committed recording response.
- Deletes are idempotent. Repeated deletion of an already deleted resource returns success;
  404 means the resource is unknown or not visible to the authenticated subject. Retention expiry
  and deletion state are visible in metadata; the server applies policy and returns expiresAt.
- Errors use RFC 9457 Problem Details with a stable machine-readable code and retryable flag.

## Resumable upload recovery

Clients persist the upload ID, each in-flight chunk's Idempotency-Key, byte range and digest until
the server confirms the chunk. After a timeout or lost response, the client first reads
`GET /uploads/{uploadId}`:

- If `nextOffset` equals the end of the attempted chunk plus one, the chunk was accepted.
- If `nextOffset` equals the attempted chunk's start, retry the exact same bytes, range, digest and
  Idempotency-Key.
- Any other offset is a conflict. Stop and reconcile; never skip bytes or overwrite accepted bytes.

The server accepts a chunk only when its start equals the current `nextOffset`. Revoking a device
prevents that device from creating new uploads. Server retention expiry or remote deletion never
deletes the local copy; local cleanup is a separate user action.

## Privacy and data minimization

The contract deliberately excludes phone numbers, call participant identities, ICCIDs, IMSIs,
subscriber IDs, SIM-slot identifiers, IMEI/serial/Android hardware IDs, contacts, and call content
from metadata. Device IDs are random client-generated installation identifiers or opaque server
IDs, not hardware identifiers. Audio bytes are uploaded only after explicit user opt-in and are
never included in diagnostic logs or error payloads.

A recording's source is a coarse user-visible category (MICROPHONE, PRIVILEGED_CALL, or IMPORT).
It is not a claim that two-sided cellular audio was captured or verified.

## Authorization scopes

- `vault:read`: inspect session identity, list/get recordings and devices, inspect upload state,
  and download recording content.
- `vault:write`: create uploads, append chunks, complete/cancel uploads, and request recording
  deletion.
- `devices:manage`: register, list and revoke app installations.

Servers must enforce subject ownership on every resource lookup. An opaque ID is not authorization.

## Main resources

| Resource | Purpose |
| --- | --- |
| GET /whoami | Validate the current access token and return its subject/scopes/expiry |
| /devices | Register, list and revoke app installations without hardware identifiers |
| /uploads | Create, resume, inspect, complete or cancel a resumable upload |
| /recordings | List and inspect committed recording metadata |
| /recordings/{id}/content | Download verified content, including byte-range reads |
| DELETE /recordings/{id} | Idempotently request deletion |

See openapi.json and the reusable JSON Schemas under schemas/.

## Compatibility rules

- Additive optional response fields are compatible. Clients ignore unknown response fields.
- Existing required fields, enum meanings, error codes, idempotency rules and integrity semantics
  cannot change within v1.
- New required request fields, removed fields, changed enum meanings, or changed upload/delete
  semantics require a new major version.
- The versioned path is authoritative. Servers SHOULD return Remote-Vault-Version: 1;
  clients reject unsupported major versions rather than guessing.
- Pagination cursors are opaque and bound to the authenticated subject.
- All timestamps are RFC 3339 UTC. Durations and offsets are integer milliseconds/bytes.

## Validate and run conformance

The validator and mock conformance suite use only Python's standard library:

```sh
python3 scripts/validate_remote_vault_contract.py
python3 -m unittest discover -s scripts/tests -p 'test_remote_vault_*.py' -v
```

By default, the HTTP conformance suite runs against an in-memory reference server. To run the same
suite against a compatible disposable test server, set both
`REMOTE_VAULT_CONFORMANCE_BASE_URL` (the server's `/v1` base URL) and
`REMOTE_VAULT_CONFORMANCE_TOKEN` (a test token with the documented scopes). The suite creates and
deletes test devices, uploads and recordings; never point it at production data.

## Conformance status

The in-memory reference server and reusable conformance tests are implemented in this repository.
They must pass, and the wire semantics must be reviewed, before #182 can close and v1 can be
published as a stable contract specification. A real server-side compatibility run is a separate
prerequisite for #144's Android client; it is not required to close the contract-definition issue.
Do not describe this draft as compatible with any production server until a real compatible server
passes the same conformance suite.
