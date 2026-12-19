# Android capability profile contract

The machine-readable source of truth is [android-capability-matrix.json](../config/android-capability-matrix.json). The pinned Ghif Android capability companion is fetched from the same immutable commit as the brand profile and its revision/digest are included in APK provenance. The Android consumer validates this catalog before Gradle packaging; the catalog is also bound into the Ghif APK provenance manifest.

## Ownership and versioning

- Ghif owns the canonical `ghif.brand-profile/v1` document and its brand assets.
- This repository owns the Android capability catalog, Android variant/dependency mapping, fail-closed validation and APK provenance.
- The Android consumer accepts `ghif.brand-profile/v1` plus the pinned `ghif.android-capabilities/v1` companion profile. Both files must come from the same immutable Ghif commit; the companion's `brandProfileRevision` must match the canonical profile. Unknown schema versions and unknown fields are rejected before packaging.
- Any change to Ghif's canonical profile schema must be proposed in the Ghif repository through its normal reviewed PR path. This repository must not silently invent fields.

## Ghif APK version identity

The Android consumer derives the Ghif APK `versionName` from the independent Android app base version, canonical brand-profile revision, Android capability-profile revision, and the first 12 hexadecimal characters of each immutable Android/Ghif source SHA. The full values remain in the provenance manifest under `buildIdentity`, `androidSource` and `ghifSource`; the shortened suffix is only a package-visible discriminator.

A public/test release tag additionally binds the full Android and Ghif commit SHAs, both profile revisions and an owner-assigned monotonically increasing Android `versionCode`. The release workflow verifies the tag against the checked-out Android commit and generated APK provenance before allowing publication. A profile-only change and an Android-source-only change therefore produce different package versions and release identities.

The Ghif APK uses the same canonical application ID for upgrades within the Ghif channel. Its versionCode sequence is independent of the standalone app's sequence. Never install a Ghif APK as an update to the standalone package or vice versa. Debug/test signing remains separate from production signing.

## Capability semantics

Build-time packaging and runtime enablement are separate decisions. A module may be present in an APK while the capability remains unavailable until runtime consent, Android permissions, foreground-service eligibility and provider readiness are satisfied.

| Capability | Current packaging | Profile behavior |
|---|---|---|
| Core recording | Required in all host variants | Runtime capture requires authorization, participant consent, permissions and a ready provider. |
| Shizuku integration | Optional artifact; current Ghif profile explicitly selects packaging, while core-only external consumers omit it | Selected through `android-capability-profile.json` at the pinned Ghif commit. Runtime authorization and user initiation remain mandatory. |
| Ghif identity/device | Ghif host adapter | Enabled only with `features.identityDevice=true` and the paired public runtime URL/client ID. |
| Telemetry | Adapter code may be present | Production activation is rejected until deployment-managed configuration and owner authorization exist. |
| Push | No complete FCM delivery component | Activation is rejected until token lifecycle, notification UX and delivery handling exist end-to-end. |
| Remote Vault | Not packaged | Activation is rejected until the Android client and contract are implemented. |

## Variant invariants

- `standalone` keeps the canonical standalone application ID, branding and offline behavior regardless of Ghif profile inputs.
- `ghif` consumes profile identity/assets and the Android companion capability profile. The current host source requires the companion to select Shizuku packaging; a false selection fails closed until the Shizuku UI and dependency are fully optional.
- `ghifLocal` is a local development variant and remains debug-only.
- No profile may grant Android runtime permissions, bypass participant consent, bypass foreground-service restrictions or silently select a different capture provider.

## Verification

Run the Android capability catalog and variant tests with:

```sh
python3 -m unittest discover -s scripts/tests -p 'test_android_capability_*.py' -v
```

The CI build additionally validates the pinned profile, assembles the actual Ghif debug APK, inspects package identity/label/version metadata, and uploads the APK with its provenance manifest and checksum. A successful build is not evidence of physical cellular call-audio compatibility.

## Immutable Ghif release tags

A Ghif debug/test release tag binds the app SemVer, canonical brand-profile revision, Android capability-profile revision, full Android source SHA, full Ghif source SHA and monotonic Ghif versionCode. The release verifier compares every tag field with the generated provenance manifest and APK metadata. A profile-only update and an Android-source-only update must each change the release identity. The dedicated workflow builds from the immutable Ghif commit and publishes only the exact verified debug/test APK candidate after explicit owner approval.
