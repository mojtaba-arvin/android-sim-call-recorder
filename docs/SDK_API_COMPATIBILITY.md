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

The committed Release ABI files are authoritative and are checked on every Android CI run. CI must
never overwrite a committed baseline before checking it.

For an intentional public API change:

1. Run the affected module's `releaseApiDump` task against the exact candidate SHA.
2. Review the complete generated diff and verify that it contains only the owning SDK package.
3. Commit the generated core and/or optional Shizuku `.api` file in the same PR as the API change.
4. Run both affected `releaseApiCheck` tasks on the exact candidate SHA.
5. Verify that the negative-drift probes fail when an unapproved public symbol is appended.
6. Run `scripts/verify_sdk_public_api.py` to enforce package ownership and inventory completeness.
7. Update migration notes and consumer-fixture coverage in the same reviewed change.

For a core-only change, do not modify the optional Shizuku baseline. For an optional-provider change,
update only the optional baseline unless the core contract also changes. Never regenerate a baseline
merely to silence a check or accept a generated diff without reviewing every changed signature.

## Verification boundary

The ABI baseline proves the exported Kotlin/JVM surface, not runtime compatibility, device audio
capability or two-way call intelligibility. The independent consumer fixture and AAR package checks
prove binary integration and dependency isolation only.
