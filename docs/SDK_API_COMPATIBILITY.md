# SDK API and ABI compatibility

## Public ABI ownership

The core Release ABI is tracked at `callrecorder-sdk/api/callrecorder-sdk.api`. It contains only
the SDK-owned `com.mojtaba.simcallrecorder.sdk` public contract. App-domain models, Room entities,
telephony implementation DTOs, Hilt bindings, services and recording internals are excluded.

The optional Shizuku Release ABI is independently tracked at
`callrecorder-sdk-shizuku/api/callrecorder-sdk-shizuku.api`. It contains only
`com.mojtaba.simcallrecorder.sdk.shizuku` controls. No Shizuku control type or implementation
dependency is exported by the core ABI.

The [public API inventory](SDK_PUBLIC_API_INVENTORY.md) maps every exported type to its owner and
privacy boundary. The [migration guide](SDK_PUBLIC_API_MIGRATION.md) maps the former app-domain
surface to the current SDK-owned contracts.

## Compatibility policy

- The SDK is pre-1.0. No binary compatibility promise is made between 0.x releases.
- Public API changes must update the owning module's generated Release ABI baseline in the same PR.
- Core and optional Shizuku artifacts have independent ABI baselines even when released together.
- A core-only consumer must not resolve Shizuku runtime dependencies or declare its manifest provider.
- The optional Shizuku contract is available only when the host explicitly adds the optional artifact.
- New public types must be added to the API inventory with an owner and privacy classification.
- Do not expose app-layer models, phone numbers, subscription IDs, SIM-slot indexes, absolute paths,
  raw platform audio-route objects, Shizuku implementation types or provider payloads.

## Baseline update procedure

The Android CI workflow generates candidate ABI dumps only on the dedicated public-contract migration
PR. It uploads both generated files and emits their contents for review. After reviewing the diff:

1. Commit the generated core and optional Shizuku `.api` files.
2. Run both `releaseApiCheck` tasks on the exact candidate SHA.
3. Verify that the negative-drift probes fail when an unapproved public symbol is appended.
4. Run `scripts/verify_sdk_public_api.py` to enforce package ownership and inventory completeness.
5. Keep API changes, migration notes and consumer-fixture changes in the same reviewed PR.

For an intentional public API change after this migration, regenerate only the affected module baseline
with its `releaseApiDump` task, inspect the diff, and commit it with the code change. Never update a
baseline merely to silence a check.

## Verification boundary

The ABI baseline proves the exported Kotlin/JVM surface, not runtime compatibility, device audio
capability or two-way call intelligibility. The independent consumer fixture and AAR package checks
prove binary integration and dependency isolation only.
