# Android capability profile contract

The machine-readable source of truth is [android-capability-matrix.json](../config/android-capability-matrix.json). The Android consumer validates this catalog before Gradle packaging; the catalog is also bound into the Ghif APK provenance manifest.

## Ownership and versioning

- Ghif owns the canonical `ghif.brand-profile/v1` document and its brand assets.
- This repository owns the Android capability catalog, Android variant/dependency mapping, fail-closed validation and APK provenance.
- The current Android consumer accepts only `ghif.brand-profile/v1`. Unknown schema versions and unknown profile fields are rejected before packaging.
- Any change to Ghif's canonical profile schema must be proposed in the Ghif repository through its normal reviewed PR path. This repository must not silently invent fields.

## Capability semantics

Build-time packaging and runtime enablement are separate decisions. A module may be present in an APK while the capability remains unavailable until runtime consent, Android permissions, foreground-service eligibility and provider readiness are satisfied.

| Capability | Current packaging | Profile behavior |
|---|---|---|
| Core recording | Required in all host variants | Runtime capture requires authorization, participant consent, permissions and a ready provider. |
| Shizuku integration | Present in this repository's sample host; optional for external SDK consumers | Not a `ghif.brand-profile/v1` switch. Core-only external consumers must not resolve the optional artifact. |
| Ghif identity/device | Ghif host adapter | Enabled only with `features.identityDevice=true` and the paired public runtime URL/client ID. |
| Telemetry | Adapter code may be present | Production activation is rejected until deployment-managed configuration and owner authorization exist. |
| Push | No complete FCM delivery component | Activation is rejected until token lifecycle, notification UX and delivery handling exist end-to-end. |
| Remote Vault | Not packaged | Activation is rejected until the Android client and contract are implemented. |

## Variant invariants

- `standalone` keeps the canonical standalone application ID, branding and offline behavior regardless of Ghif profile inputs.
- `ghif` consumes profile identity/assets and only the explicitly supported public runtime configuration.
- `ghifLocal` is a local development variant and remains debug-only.
- No profile may grant Android runtime permissions, bypass participant consent, bypass foreground-service restrictions or silently select a different capture provider.

## Verification

Run the Android capability catalog and variant tests with:

```sh
python3 -m unittest discover -s scripts/tests -p 'test_android_capability_*.py' -v
```

The CI build additionally validates the pinned profile, assembles the actual Ghif debug APK, inspects package identity/label/version metadata, and uploads the APK with its provenance manifest and checksum. A successful build is not evidence of physical cellular call-audio compatibility.
