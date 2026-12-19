# Android SDK, Host App and Ghif Build Product Boundaries

- Status: Accepted
- Decision date: 2026-12-17
- Decision owner: repository maintainer
- Decision issue: [#328](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/328)
- Related decisions: [#242](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/242), [#243](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/243), [#272](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/272), [#326](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/326)

## Context

The product has three distinct deliverables that must not be conflated:

1. A reusable Android recording SDK that other Android developers can integrate.
2. A complete native Android host application that consumes that SDK and serves as the installable debug, integration and demonstration app.
3. A deterministic Ghif profile-driven build of the host application, with an explicit and validated set of branded and enabled capabilities.

The repository already contains much of the structural foundation. The remaining work is to close the external-consumption, installable test-distribution, capability-profile and artifact-provenance gaps. The existence of Gradle modules or a green build is not equivalent to a published, independently consumable or installable deliverable.

## Decision

### 1. Reusable SDK

- `:callrecorder-sdk` is the provider-neutral core library and owns recording lifecycle, consent enforcement, provider contracts, WAV finalization/recovery and local persistence.
- `:callrecorder-sdk-shizuku` is an independently packaged, opt-in integration. It must not be resolved by a core-only consumer or leak Shizuku implementation types into the core API/ABI.
- The public integration boundary is `SimCallRecorderSdk`, its documented public contracts and generated ABI policy. Internal implementation packages remain private.
- A developer-facing release must provide versioned, checksummed AAR assets for both core and optional Shizuku, with clear dependency instructions and compatibility metadata.
- A clean, independent Android Gradle consumer fixture must prove consumption of the actual AAR files rather than `project(...)` dependencies or repository-local convention plugins.
- The current release design remains GitHub Release AAR assets. Per #272, creating a Maven repository/registry is not part of this scope. Do not invent Maven coordinates or imply Maven Central/GitHub Packages publication.
- SDK versioning remains independent from the host application's versionName/versionCode.

### 2. Native host, integration and debug app

- `:app` is the real Native Kotlin/Jetpack Compose host app and consumes the SDK. It is not a disposable mock UI and must not be replaced by a web runtime.
- The host app owns UI, playback, permission and consent UX, foreground-service interaction, diagnostics presentation and app-level integration.
- `:sdk-consumer-smoke` and `:sdk-consumer-smoke-shizuku` are binary/compile integration fixtures. They are not substitutes for the full host/debug application.
- The standalone debug variant must be built and exposed as a discoverable CI artifact with exact source SHA, variant/version metadata and SHA-256 checksum. This path must not depend on production signing credentials.
- Host integration tests must exercise the real app dependency-injection graph and observable lifecycle behavior, using deterministic test providers where real cellular hardware is unavailable.
- A debug APK is an internal test artifact, not a production-signed release and not evidence of device/carrier support.

### 3. Ghif profile-driven build

- Ghif owns the canonical brand profile, platform identity, brand assets and product-owned remote API contracts. This repository owns the Android consumer, Gradle variants, validation, dependency/manifest mapping, APK packaging and provenance.
- Existing `standalone`, `ghif` and `ghifLocal` variants remain the foundation. Standalone identity and offline recording behavior must remain unchanged.
- The current `ghif.brand-profile/v1` profile provides branding/assets and a limited set of remote integration gates. This is not yet a general product capability-selection system.
- A versioned Android capability catalog must distinguish build-time packaging from runtime enablement/consent. Each capability must declare its module/dependency, permissions and manifest components, configuration, defaults, unsupported combinations and verification evidence. The normative Android consumer contract is documented in [ANDROID_CAPABILITY_PROFILES.md](../ANDROID_CAPABILITY_PROFILES.md) and validated from `config/android-capability-matrix.json` before packaging.
- Unsupported or unimplemented capabilities (currently including production telemetry activation, automatic FCM/push handling and Remote Vault) must fail closed or remain disabled. A profile must never activate them merely by setting a boolean.
- Profile and Android asset archive must continue to be fetched from the same immutable Ghif commit and verified by digest. No branch or floating tag is accepted as a build input.
- Every profile-driven APK must have a machine-readable provenance manifest and checksum binding the Android source SHA, Ghif source SHA, profile/schema revision, asset archive digest, selected capabilities, variant, app identity, toolchain and APK digest. Secrets, private keys, tokens and machine-specific absolute paths are forbidden.

## Lifecycle and acceptance boundaries

Three lifecycle states remain separate:

1. **Software completion:** repository-owned implementation, documentation, reproducible build contracts and feasible automated validation are complete.
2. **Release/publication readiness:** owner-controlled signing, private keys, release tags, publication and distribution are separately authorized operations. They do not become development blockers merely because credentials are not present.
3. **Post-completion real-world compatibility:** physical SIM-call tests on owner devices/carriers are optional post-completion evidence under #3. They are useful for a device support matrix but are not a reason to keep software implementation work open.

A successful APK build, emulator run, Shizuku authorization or non-empty WAV is not proof of intelligible near-end and far-end cellular audio. Never claim universal OEM/carrier support. Preserve recording consent, visible disclosure, foreground notification, app-private storage, privacy minimization and fail-closed provider selection.

Production signing remains owner-controlled under #38 and `docs/PRODUCTION_APK_SIGNING.md`. This decision does not request, create or publish a production signing key or release.

Google AI Studio remains prohibited for repository development/import/build/export under #326 and `docs/architecture/AI_STUDIO_POLICY.md`. The canonical project remains native Android/Kotlin/Gradle.

## Alternatives considered

- **One monolithic Android application without an SDK:** rejected because third-party developers could not consume the recording engine independently.
- **Treat the smoke consumer as the full test app:** rejected because it only validates binary/compile integration and does not provide the real host UI, diagnostics or full app lifecycle.
- **Put Ghif auth/network/branding into the recording SDK:** rejected because it violates provider neutrality and breaks standalone/offline consumers.
- **Per-customer source forks or manual source edits:** rejected because they create drift and make shared fixes/security updates costly.
- **Arbitrary Gradle properties as the feature-selection contract:** rejected because they lack a canonical versioned schema and do not express dependency/permission/runtime-consent constraints.
- **Maven registry publication now:** rejected in #272; keep the versioned downloadable AAR asset path unless the maintainer explicitly revises that decision.
- **Require physical-device evidence or owner signing for software completion:** rejected by #3 and #38; these remain post-completion/owner-controlled activities.

## Delivery issues

### SDK
- [#329 — publish core and optional Shizuku AAR assets together](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/329)
- [#330 — verify AAR consumption from an external Gradle project](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/330)
- [#331 — document versioned AAR integration and API migration](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/331)

### Native host/debug app
- [#332 — retain standalone debug APK for tester installation](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/332)
- [#333 — verify host SDK integration and offline recording lifecycle](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/333)

### Ghif profile-driven builder
- [#334 — define configurable Android capability profile](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/334)
- [#335 — emit reproducible APK provenance manifest](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/335)
- [#336 — validate profile feature and variant compatibility matrix](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/336)

## Consequences and revisit triggers

- The three deliverables have separate artifacts, verification plans and release boundaries.
- The host app and SDK share source but have separate versioning/distribution concerns.
- Ghif profile evolution may require a coordinated schema change in the Ghif repository; Android must not unilaterally redefine Ghif-owned fields.
- Revisit the no-Maven decision only through a new explicit maintainer decision with a concrete distribution requirement.
- Revisit the capability catalog when new Android host capabilities become implemented and independently testable.
- Revisit the physical-device boundary only if the product owner explicitly makes device compatibility a mandatory release or support commitment.

## Validation

This ADR is a planning/architecture decision, not implementation evidence. The linked issues own code, automated tests, artifact inspection and documentation changes. Each implementation claim must be tied to the exact PR head SHA and passing checks.

### Android capability profile companion

The current Ghif build consumes the canonical `ghif.brand-profile/v1` plus a separate `ghif.android-capabilities/v1` companion file from the same immutable Ghif commit. The companion revision must match the brand profile revision and its digest is bound into APK provenance v2. The current host profile explicitly selects Shizuku packaging; runtime authorization and user initiation remain mandatory. A false Shizuku selection fails closed until the host UI and dependency are fully optional.
