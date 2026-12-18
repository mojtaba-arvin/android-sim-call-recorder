# Android capability catalog and variant matrix

This file is the Android consumer's capability contract for Ghif `ghif.brand-profile/v1`. The machine-readable source is [`config/android-capability-matrix.json`](../config/android-capability-matrix.json); CI validates that catalog against the Gradle module and profile validator. Ghif remains the owner of the canonical cross-platform profile schema. This repository does not add or mutate Ghif profile fields.

## Ownership and packaging

| Capability | Owner / module | Profile field | Packaging and runtime rule |
|---|---|---|---|
| Core recording | Android SDK, `:callrecorder-sdk` | None | Always packaged. Runtime capture still requires authorization, participant consent, permissions, foreground-service eligibility, and a ready provider. |
| Shizuku capture | Android SDK, `:callrecorder-sdk-shizuku` | None | Separate optional AAR for external consumers. The sample app currently includes it unconditionally in all three flavors; it is not optional within this app's present Gradle variants. Runtime use requires explicit Shizuku authorization and provider readiness. |
| Ghif identity/device | Ghif host adapter | `features.identityDevice` | Ghif adapter is packaged only in the Ghif host flavor. Enabling requires both public runtime URL and client ID. The core SDK remains network- and Ghif-neutral. |
| Telemetry | Ghif host adapter | `features.telemetry` | Adapter code is packaged in Ghif; runtime activation remains disabled. Profile-driven activation is rejected until deployment-managed operator configuration is available. |
| Push | Ghif host adapter | `features.push` | Push-token API lifecycle code exists, but FCM acquisition/refresh and notification delivery are not an enabled end-to-end host capability. Activation is rejected. |
| Remote Vault | Separate contract | `features.remoteVault.enabled` | Not packaged. Activation is rejected until the Android client and contract exist. |

**Important distinction:** packaged code, profile selection, and runtime enablement are separate states. A build flag never grants recording consent, Android permissions, Shizuku authorization, or permission to send telemetry.

## Supported variants

| Variant | Identity | Branding/configuration | Release policy |
|---|---|---|---|
| `standalone` | `com.mojtaba.simcallrecorder` | No Ghif runtime or brand inputs; must remain invariant. | Debug and Release configured; production signing is owner-controlled. |
| `ghif` | Required from the pinned Ghif profile | Profile and Android asset archive are fetched from the same immutable commit and digest-verified. | Debug and Release configured; production signing is owner-controlled. |
| `ghifLocal` | Standalone ID plus `.ghiflocal` | Emulator-only `10.0.2.2:8080` runtime and local identity; no production profile. | Debug only; `ghifLocalRelease` is disabled. |

## Validation and fail-closed behavior

- Unknown profile fields and schema versions are rejected.
- `identityDevice` requires `runtime.ghifApiBaseUrl` and `runtime.ghifClientId` together.
- `telemetry`, `push`, and `remoteVault` activation is rejected by the Android profile validator until the missing owner-managed or host capabilities are implemented.
- Core SDK dependencies do not include Ghif or Shizuku implementation dependencies.
- The Shizuku artifact contributes its own provider and manifest component; core-only SDK consumers do not resolve it.
- A successful APK build or emulator test does not prove cellular call-audio capture or two-sided intelligibility.

## Source and verification

The machine-readable catalog and its consistency tests are executed in Android CI by `scripts/tests/test_android_capability_matrix.py`. The canonical Ghif profile and asset archive remain pinned to one immutable Ghif commit by `scripts/build_ghif_from_profile.py`.
