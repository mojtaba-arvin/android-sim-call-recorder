# SDK API and versioning policy

**Status:** policy defined; the first public SDK prerelease [`sdk-v0.1.0-beta.1`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1) was published on 2026-12-22. No Maven repository or coordinates are published.

## Public API boundary

The supported consumer surface is the `com.mojtaba.simcallrecorder.sdk` API package and the documented SDK entry point/contract types. Consumers must not import implementation packages such as `recording`, `data`, `domain.repository`, `domain.usecase`, `di`, or internal Shizuku/AIDL classes.

The sample app is the reference consumer. `scripts/verify-sdk-boundary.sh` checks that app production/test code does not import the SDK's implementation packages. SDK implementation changes are free to refactor behind the public facade unless they change a documented public contract.

## Independent version streams

The SDK and Android application are separate products with separate version identities.

- **SDK version:** the immutable Git tag in this repository, using the dedicated `sdk-vMAJOR.MINOR.PATCH` namespace for stable releases and `sdk-vMAJOR.MINOR.PATCH-alpha.N`, `-beta.N`, or `-rc.N` for pre-releases.
- **Android app version:** the app module's `versionName` and monotonically increasing integer `versionCode` in `app/build.gradle.kts` (or explicit app build properties). The current build defaults are `0.1.0-beta.1` and `2`; these are build metadata, not evidence of a published APK.
- An SDK tag or AAR build must never overwrite or derive the app's `versionName` or `versionCode`. App version changes belong to an independently authorized app release preparation.

## SDK AAR publication

The SDK release workflow derives the SDK version only from the existing `sdk-v` tag and publishes two separately named assets: `callrecorder-sdk-VERSION.aar` (core) and `callrecorder-sdk-shizuku-VERSION.aar` (optional Shizuku). `SDK-ARTIFACTS.json` records the source SHA, minSdk, tested toolchain, artifact roles, and explicit runtime dependencies; `SHA256SUMS.txt` covers both AARs and the metadata file. The release verifier rejects missing, extra, renamed, mismatched or tampered assets. All assets are attached to a GitHub Release whose `name` must exactly equal `tag_name`.

The immutable `sdk-v...` Git tag remains the sole authoritative SDK version identity. `callrecorder-sdk/VERSION` is a mirrored SemVer marker used by Gateway GH-008 to verify that the exact tag commit carries the same version; it is not a second version stream. `callrecorder-sdk/CHANGELOG.md` contains the dated versioned release notes, and the publication workflow extracts exactly one section matching the tag version for the GitHub Release body so Gateway can verify the exact changelog heading during publication read-back.

The workflow does **not** publish Maven repository coordinates. Consumers currently integrate the AAR as a downloaded artifact or use the source project module. A successful build artifact upload is not a GitHub Release publication; the release job requires explicit `confirm_publish=true` and a read-back verification.

The optional Shizuku provider remains a separate AAR and is not folded into the core artifact. Core-only consumers must not resolve Shizuku runtime dependencies or manifest components; consumers opting into Shizuku add the second AAR and its declared runtime dependencies. The JSON metadata is dependency guidance, not Maven module metadata; no Maven repository or coordinates are published.

## Android APK distribution

The app's release signing path is independent of SDK AAR publication. The production signing workflow is owner-triggered and produces a short-retention internal Actions artifact after exact-main CI, Environment protection, keystore, and certificate-fingerprint checks. It does not create an app version tag, GitHub Release, public download, or Play Store publication.

The standalone debug/test APK has its own `app-debug-v<semver>-code.<versionCode>` release channel and is explicitly debug-signed; it is not production distribution and must not be presented as production-ready. A production APK remains a separate owner-controlled channel requiring the signing/device-evidence gates in [Production APK signing and distribution](PRODUCTION_APK_SIGNING.md). Never imply that a debug/test APK or an internal Actions artifact is production-signed.

## Optional integrations

Shizuku is not a core SDK runtime dependency. Consumers that need the Shizuku provider must add
the separate :callrecorder-sdk-shizuku artifact and use its ShizukuProviderControl surface.
The legacy app-domain SHIZUKU_VOICE_CALL enum remains in the migration surface, but the SDK facade exposes the provider-neutral PRIVILEGED_CALL_AUDIO value. Shizuku-prefixed SimCallRecorderSdk control members have been removed; consumers use ShizukuProviderControl from the optional artifact.
The optional artifact owns its own manifest provider, AIDL/UserService implementation, and
Shizuku runtime dependencies.

## Semantic compatibility rules

- **MAJOR:** removal/renaming of public types or members; incompatible parameter/return-type changes; changed threading, lifecycle, permission, consent, storage, or callback semantics; changed minimum supported Android API.
- **MINOR:** additive public APIs, optional configuration, new observable diagnostics, or new compatible capture capabilities.
- **PATCH:** backward-compatible bug fixes, internal refactors, documentation corrections, and test-only changes.
- **Pre-release:** API and behavior may change before the first stable major release. Mark the release as a GitHub pre-release.

Do not use implementation package names as a workaround for missing public API. Add or extend the facade and its contract types instead.

## Deprecation and migration

1. Mark a public member deprecated before removing it from a stable major line.
2. Provide a replacement API and a short migration example in the SDK integration guide.
3. Keep the deprecated API through at least one subsequent minor release where practical.
4. Remove it only in a major release, with the migration noted in release notes.

## Release gate

A release candidate must satisfy all of the following:

- Changes are merged into `main`; release tags must point to a commit reachable from `main`.
- The SDK/app unit tests, lint, SDK Release AAR assembly, and required CI checks pass on the exact tagged SHA.
- The public API diff is reviewed against the previous released API surface. Until an automated binary-compatibility baseline is introduced, this review is a required human release checklist item.
- The AAR is accompanied by a SHA-256 checksum.
- Release workflow dispatch occurs from `main`, uses an existing tag, and requires explicit `confirm_publish=true`.
- The GitHub Release `name` equals its version `tag_name` exactly.
- No APK release is implied by an SDK AAR release. APK signing and physical-device acceptance remain separate gates.

## First stable release preparation

Before `1.0.0`:

- Freeze the initial public API inventory and add a checked-in API signature baseline or binary compatibility validator.
- Test consumption from a clean, independent Android application using only the documented public facade.
- Document minSdk, required permissions, Shizuku setup, supported/experimental capture modes, consent requirements, and known device/OEM limitations.
- Do not describe a device as two-way compatible without physical-device evidence for its exact build/route/SIM configuration.
