# Engineering Roadmap

Last reviewed: 2026-12-23

## Product outcome

Deliver a local-first Android recording application and reusable, provider-neutral SDK. Preserve reliable user-owned media workflows and make capture strategies explicit, consented and fail-closed. Cellular two-way capture remains evidence-gated: no selectable backend, emulator result or software test is a promise of universal OEM/carrier support.

A recording is accepted as successful only when the file is finalized, persisted metadata is consistent, and physical-device evidence confirms intelligible audio from both participants. A non-empty WAV, non-zero RMS, an opened AudioRecord, or green emulator CI is not proof of two-way capture.

## Current baseline

- The local app and provider-neutral `:callrecorder-sdk` are integrated, including the public Capture Provider SPI, SDK-owned provider lifecycle, optional `:callrecorder-sdk-shizuku` artifact, core-only and dual-AAR consumer smoke variants, generated Kotlin ABI enforcement, and a privacy-safe typed public facade.
- Offline import, verified SAF WAV export, and recoverable WAV lifecycle are integrated.
- Owner decisions keep physical-device compatibility feedback and production APK signing as optional post-completion actions, not software-development blockers. The deferred benchmark and Remote Vault client remain closed as `not_planned` with explicit reopen triggers.
- Physical cellular two-way evidence remains zero. No production-signed public APK, universal carrier compatibility or real Remote Vault interoperability is claimed.
- The agent workflow is governed by repository-root `AGENTS.md`; detailed process lessons are in [Engineering Execution Policy](ENGINEERING_EXECUTION_POLICY.md).

## Android deliverable completion tracks

The accepted boundaries and lifecycle decisions are defined in [Android SDK, Host App and Ghif Build Product Boundaries](architecture/ANDROID_DELIVERABLES.md). All repository-owned deliverables in the December SDK, host-app and Ghif build tracks are complete and merged. Issues [#329](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/329) through [#338](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/338) are closed; they are not remaining implementation work.

- **Reusable SDK:** [#338](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/338) completed the privacy-safe provider-neutral public facade migration. [#329](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/329) completed the manual release workflow and verification contract for separate core and optional Shizuku AAR artifacts, checksums and metadata. The owner-authorized first candidate `sdk-v0.1.0-beta.1` is now publicly published as a GitHub prerelease at [the SDK Release](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1). Gateway v0.2.1 was qualified for GH-005 and GH-008 through Gateway #12468/#12471. The immutable tag targets `fe9d61d2ec09180180220420f8def049c49d72b6`; workflow run [#51176660951](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51176660951) completed both SDK build/consumer verification and publication jobs successfully, publishing both AARs, artifact metadata, release manifest and checksums.
- **External SDK consumption:** [#330](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/330) and [#331](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/331) completed the independent Gradle consumer fixtures and developer integration/migration documentation. The core-only fixture verifies that Shizuku runtime dependencies and provider manifest components do not leak into the core artifact; the optional consumer validates the separate Shizuku AAR.
- **Native host/debug app:** [#332](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/332) completed the discoverable standalone debug APK CI artifact with checksum/provenance and an install/launch smoke gate. [#333](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/333) completed host-to-SDK lifecycle and offline integration coverage. The latest public Debug/Test release is [beta.4 / versionCode 6](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6); it is debug-signed, explicitly not for production, and does not claim cellular/two-way compatibility.
- **Ghif profile-driven build:** [#334](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/334), [#335](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/335), and [#336](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/336) completed the versioned Android capability-profile consumer, APK provenance manifest/checksum, and supported profile/variant compatibility validation. Unsupported telemetry, push and Remote Vault activation remain fail-closed pending their separate prerequisites.
- **Architecture boundary:** [#337](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/337) recorded the ownership and artifact boundaries among the provider-neutral SDK, native host app and Ghif profile-driven build.

The current repository-owned software foundation is complete. Continue routine maintenance and address newly evidenced defects through focused Issues/PRs; do not reopen these completed tracks or create speculative work to keep branches active. Maven registry creation remains out of scope under #272. Owner-controlled production signing/publication remains separate under #38, and physical-device compatibility feedback remains optional post-completion under #3. Neither may be reintroduced as an implicit software-completion blocker.

## Automatic-recording onboarding status — 2026-12-22

Issue [#460](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/460) is complete through merged PR [#463](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/463), merge commit `8618ea932ae5a4d5fc16480ed1643bf0d2c05954`. The default Recordings screen exposes a compact Automatic recording setup card with mode-specific consent, explicit user-triggered permissions, safe existing arm/disarm paths, and an Advanced link to Diagnostics. Android CI passed on the exact PR head, including Compose UI emulator tests on API 24, 26 and 35. This verifies onboarding UI behavior only; physical-device two-way cellular audio remains unverified and is not claimed.

## Release/versioning lifecycle status — 2026-12-22

The normative policy is [Android deliverable versioning and release policy](ANDROID_DELIVERABLE_VERSIONING.md). It keeps the reusable SDK, standalone host app and Ghif profile-driven APK in independent version namespaces and separates CI artifacts, public debug/test releases, public SDK releases and owner-controlled production distribution. The shared `android.release-manifest/v1` schema, product integrations and immutable tag/source revalidation are implemented.

- **Reusable SDK (#373):** implementation, release manifest, exact-source validation, ABI checks and independent consumer verification are complete. The owner-authorized first candidate is `sdk-v0.1.0-beta.1`; The public prerelease [`sdk-v0.1.0-beta.1`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1) is published. The Android consumer pins Gateway v0.2.1 at `ae2c2dc23f7056016981f232f52e8bf6d718bd50`, with exact-source GH-022 qualification for GH-005 (#12468) and GH-008 (#12471). The annotated tag targets `fe9d61d2ec09180180220420f8def049c49d72b6`; workflow run [#51176660951](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51176660951) passed both build and publish jobs and the public Release read-back contains Core/Shizuku AARs, SDK artifact metadata, release manifest and SHA-256 checksums.
- **Standalone host/debug app (#374):** core implementation and install/upgrade/downgrade evidence are complete. PR [#432](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/432) merged to main as `777acc7d9f8c96d1ddd5b8933c757631f3f7712b`; exact-head Android CI [#50721333475](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/50721333475) passed SDK/app checks, lint, AAR/APK and emulator API 24/26/35. The public Debug/Test release channel introduced by PR [#444](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/444) has now published [`app-debug-v0.1.0-beta.3-code.5`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.3-code.5) from exact source SHA `047bd31520d196fe08a8890b27957cf7efc1c4df`. Target workflow run [#50813043146](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/50813043146) succeeded. The public Release contains the standalone APK, provenance, release manifest, release notes and SHA-256 checksums; it is debug-signed and explicitly not for production. No cellular/two-way compatibility is claimed. Issue #443 is complete.
- **Ghif profile-driven APK (#375):** complete. The profile-driven build identity, immutable provenance, capability gates and owner-triggered internal candidate path are merged; PR #434 is merged; exact-head Ghif E2E #50638585359 and Android CI/Required checks #50638585383 passed, completing #421. No debug-signed Ghif APK is a public release asset.
- **Shared release architecture:** #380, #382, #383, #384 and #396 are complete. Product version identities remain separate. The public standalone debug/test APK beta.3 and SDK/AAR beta.1 are published; production-signed APK distribution remains a separate owner-controlled path.

The owner-authorized SDK beta.1 prerelease and standalone debug/test APK beta.3 are both publicly available through their separate versioned release channels. SDK publication was verified by successful build/publish workflow run #51176660951, exact annotated tag target, five uploaded release assets and their SHA-256 digests. No Maven repository or coordinates are published. Production APK distribution remains a separate production-signing, artifact-inspection and owner-approval path under #38. Physical-device compatibility evidence remains separately gated under #3; emulator CI does not establish cellular two-way audio support.

## Standalone Debug/Test beta.4 release — 2026-12-26

- Android Issue [#494](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/494) completed its owner-authorized public Debug/Test release.
- The latest standalone host APK is [`0.1.0-beta.4` / versionCode 6](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6), published as a GitHub prerelease from immutable tag `app-debug-v0.1.0-beta.4-code.6` at source SHA `9cd680e3bfd71de09c70b60523bd69e6a319b6af`.
- Protected-main workflow run [#51964163651](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51964163651) used workflow source at main SHA `e97084aec21dafbb68e27c4fb19ef742db0573fa`. Tag ancestry/version checks, standalone debug tests and assembly, release packaging/provenance/checksum validation, and installation/launch of the exact packaged APK on Emulator API 24 all passed.
- The public Release contains the standalone APK, provenance, release manifest, release notes, and SHA-256 checksums. The APK digest is `008ed3b808e34ae771282cc333589671826442ea485c84c0c6bfb9382d132683`; the release manifest records minSdk 24 and the `standaloneDebug` variant.
- This remains a debug-signed test release, not a production-signed APK or Play Store distribution. Emulator/UI success does not establish physical-device cellular two-way audio intelligibility or universal OEM/carrier compatibility.

## Current integration tracks

### Ghif white-label host app (#242)

The reusable `standalone` and `ghif` Gradle variants are implemented and merged in PR #262. They belong to the Android host app, not the provider-neutral recording SDK. The build preserves standalone identity and behavior, validates the distinct Ghif application ID/display name/palette/adaptive and legacy launcher resources, and fails closed for missing or invalid inputs. The Android archive gate verifies the exact ZIP-byte SHA-256 and exact file/content correspondence between the declared archive resource directory and the extracted Gradle resources. Android now has a profile-driven build helper that reads the complete `ghif.brand-profile/v1` JSON contract, fetches the profile and Android archive from the same immutable Ghif commit, verifies exact archive bytes and safely extracts the assets before mapping canonical values into Gradle. Synthetic fixtures test this ingestion; they are not product branding. Ghif #208 published profile revision `2026.12.1`, the Android and iOS archives, and candidate platform identifiers in immutable commit `4eb74d58a70a7996153b8bffe8316c5f9430c0a7`. Android CI builds the real `Ghif` debug variant from that pinned profile using `scripts/build_ghif_from_profile.py`; exact-head CI passed in PRs [#262](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/262) and [#268](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/268), satisfying Issue #242's repository-owned consumer acceptance criteria. Store registration, signing and publication remain separate owner-controlled actions.

### Optional Ghif adapters (#243)

Ghif integrations remain host-app-only. The provider-neutral `:callrecorder-sdk`, local media workflows and standalone flavor do not depend on Ghif identity, telemetry, push, Remote Vault or network availability.

- **Auth/device:** Ghif Mobile Client API `1.0.0` is published at immutable commit `bd7773158754db477eca896da1f47b0eb8ffbf02`. Android PR #294 pins the exact shared contract/fixture blobs; the Keystore-backed session store, stable app-installation identity, OTP/account UI, device lifecycle and account-switch/logout cleanup are merged. These integrations remain in the Ghif host flavor.
- **Recording upload/results:** Android PR [#303](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/303) merged the native WAV upload and transcript-result UI at `16d86c3079ee74e172f22faccb0c342bf450020a`. The client uses only Ghif's versioned API, resumable upload state, idempotency keys and server part receipts; VoxPipe is an internal backend dependency and is never called by Android.
- **Native product acceptance:** Android PR [#307](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/307) adds an API 35 Emulator workflow using a WAV generated by the local VoxPipe worker, disposable local Ghif OTP, the native Ghif upload client, transcript projection and app-recreation restoration. Exact-head product E2E [run #49611417152](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/49611417152) passed and uploaded artifact ID `16913133888` (SHA-256 `4b9383af33e1549dbc400e4d31f263fb2cb56172c6b22a9f36e621d12c7880b9`). Android CI [run #49611434967](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/49611434967) passed the required-check aggregator and applicable lanes on the same head. This proves app-layer upload/transcript behavior against the disposable local stack, not production deployment or physical SIM/two-way cellular capture. PR #307 is merged. Its exact-head native product E2E and required-check evidence are recorded in Issue #243; this acceptance proves local app-layer upload/transcript behavior only, not production deployment or physical SIM/two-way cellular capture.
- **Telemetry:** Ghif PR #337 published stable telemetry OpenAPI/schema v1.0.0 at immutable commit `80f78050beb83106b81dbf93b3643e326742db3c`. Android PR #312 pins the exact OpenAPI/schema/canonical-fixture blobs and adds 14 schema-backed `GhifTelemetryTest` cases. PR #296 adds the explicit Ghif-only consent preference and session/account lifecycle cleanup. Android PR #313 has merged the stable-contract gate update. The contract-stable gate is true. Ghif #175 is closed as completed after Android PR #312 and iOS PR #291 passed exact-version consumer conformance and disposable local Compose deployment qualification passed in run [#49718962424](https://github.com/mojtaba-arvin/ghif/actions/runs/49718962424). `GHIF_TELEMETRY_DEPLOYMENT_QUALIFIED=false` remains deliberately false for production until an operator supplies deployment-managed configuration and the operator key; the preference stays disabled and foreground flush performs no session inspection, queueing or network activity. No WorkManager/background scheduler or production telemetry activation is enabled.
- **Push:** Android PR #319 consumes Ghif Mobile Client API v1.0.0 for explicit FCM token registration/rotation, metadata-only listing, and best-effort revocation on sign-out; the immutable API pin is `921f02006ec1e5730683227733542734528f793c`. The matching backend contract and implementation merged in Ghif PR #356 under [Ghif #353](https://github.com/mojtaba-arvin/ghif/issues/353). The Android host currently exposes token-lifecycle adapter methods only: it has no Firebase Messaging dependency or automatic token acquisition/refresh listener, notification handler, APNs client, notification submission, provider delivery, or authoritative delivery receipts. The API remains optional and disabled by default pending owner-managed deployment/configuration; `push_permission_changed` remains separate OS-permission telemetry.
- **Remote Vault:** remains a separate optional contract at `1.0.0-draft.7`; it is not a Ghif identity or telemetry dependency and the Android client remains deferred.

The profile-driven build helper accepts `identityDevice=true` only with both public runtime fields, rejects telemetry until operator-managed production configuration/key is supplied (Ghif #175 local qualification is complete), and keeps push optional until its owner-managed API deployment/configuration is enabled; it continues to reject Remote Vault activation. Owner-approved production branding/profile/archive inputs remain tracked by Ghif #208; Android #242 is complete because the repository-owned build/ingestion mechanism is merged. No optional integration may add Ghif dependencies to the recording SDK or block standalone recording, consent, local storage, playback, export or deletion.


## Execution plan and acceptance gates

### P0 — Make CI trustworthy and economical

1. **Implemented:** the checked-in Gradle Wrapper is the supported clean-checkout build entry point.
2. **Implemented:** a single required-check aggregator gates Android CI; exact-head results are mandatory and cancelled/superseded runs never count as passes.
3. **Implemented:** API 24, API 26 and API 35 software compatibility lanes, SDK/app tests, lint and AAR consumer smoke are part of the Android pipeline.
4. **Implemented:** Shizuku-sensitive paths trigger the API 36 audio-permission probe; it validates the emulator permission assumption only, not physical cellular audio.
5. **Integrated:** both the core-only SDK consumer and the consumer of core plus optional Shizuku AARs are built and tested; the optional artifact owns Shizuku runtime dependencies and ShizukuProvider manifest contribution.
6. Keep dependency and action versions pinned or managed by Dependabot, retain test/lint/emulator diagnostics on failure, and rerun required checks after any source/build/workflow change.

**Exit criteria:** current exact-head required-check aggregator is green; all applicable API lanes pass; both AAR consumer paths compile; core dependency/manifest isolation is verified; no false-green path exists.

### P1 — Recording lifecycle and file integrity

1. **Integrated:** #153 recovery, #151 export and #166 provider lifecycle are merged. Provider PCM is finalized into app-private WAVs with declared-length enforcement, PCM16 validation, digest sidecars and the existing Room recovery path.
2. **Integrated in #213:** adversarial JVM coverage verifies duplicate OFFHOOK rejection, simultaneous start contention (exactly one winner), SIM isolation, call-end during STARTING, and single-owner teardown races.
3. **Integrated:** file finalization is independent of service watcher cancellation; WAV promotion occurs only after complete header/data finalization.
4. **Integrated:** persisted source, selected strategy, SIM slot, start/stop reason, and capture diagnostics avoid unnecessary subscription identifiers or call content.
5. **Integrated:** first-open recovery marks stale active rows INTERRUPTED, removes orphaned app-private `.wav.part` files (including the pre-row-insert crash window), and preserves promoted `.wav` files.
6. **Integrated:** retention excludes active/interrupted recordings; fault injection confirms failed replacement preserves the previous WAV and matching SHA-256 sidecar. Finalized WAV headers and sample-rate/channel metadata are validated before COMPLETED.
7. **Integrated:** notification Stop, provider Cancel, disarm, denied foreground-service start, reboot/force-stop recovery, and Android 14+ foreground-service restrictions are covered by existing tests.

**Exit criteria — met:** deterministic lifecycle and storage fault-injection tests assert state and filesystem effects, including previous-media and digest preservation. This is software evidence only; it does not establish physical two-way cellular capture.

### P2 — Runtime strategy selection and observability

1. Preserve the distinction between strategy capability, runtime eligibility, arm-time session selection, observed signal, and verified device support.
2. **Integrated:** the public Capture Provider SPI and SDK-owned provider lifecycle are implemented. Provider selection is explicit; authorization/consent, session exclusivity, Stop/Cancel, finalization and no-implicit-fallback rules are enforced.
3. **Integrated:** Shizuku runtime code is isolated in the optional provider artifact; core-only consumers do not inherit Shizuku runtime classes or manifest components, and the optional provider remains explicitly selectable and fail-closed.
4. **Integrated:** generated Kotlin ABI compatibility is enforced with `checkKotlinAbi`, and the public facade uses privacy-safe typed handles instead of legacy raw domain/device-specific contracts.
5. Preserve the fail-closed contract: no implicit cross-mode substitution, no one-sided VOICE_UPLINK/DOWNLINK success path, and no Shizuku-to-MIC fallback.
6. Ensure observability never logs phone numbers, ICCIDs, subscription IDs, call content, or audio samples.

**Exit criteria:** tests prove selector-to-backend invocation, stale/missing binder handling, UID/attribution/API/feature-flag gates, consent gates, actual-source persistence, diagnostic callback cleanup, route/source failures, and no-silent-fallback behavior. Physical two-way evidence remains a post-completion optional activity, not a software-completion gate.

### Post-completion optional — Physical-device compatibility evidence

1. Build a repeatable test protocol covering Android/API level, OEM/build fingerprint, carrier, SIM slot, VoLTE/VoWiFi state where applicable, route, Bluetooth state, and capture strategy.
2. For every trial, capture local diagnostics and separately assess near-end and far-end speech intelligibility.
3. Repeat incoming and outgoing calls, single-SIM and dual-SIM scenarios, screen-off/Doze, route changes, and service interruption.
4. Mark support only after repeated successful two-way trials on the exact device/build/carrier/route combination.
5. Keep untested combinations as unknown; never infer support from brand, chipset, API level, or Shizuku readiness.
6. Investigate vendor-specific APIs only with documented APIs or reproducible, legally distributable evidence.

**Optional post-completion evidence:** the compatibility matrix may contain evidence-backed results, known limitations, and reproducible test records; no blanket OEM support claims are allowed. This work does not block software completion or keep implementation issues open.

### Post-completion optional — Owner-controlled publication and distribution

1. The standalone debug/test channel may publish a clearly labelled debug-signed APK after exact-source CI, immutable version/tag checks, artifact provenance, manifest and checksum verification, and explicit owner authorization. The initial public release was `0.1.0-beta.3` / versionCode 5; the latest public release is [`0.1.0-beta.4` / versionCode 6](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6).
2. SDK AAR publication is a separate owner-triggered action. Explicit authorization for `sdk-v0.1.0-beta.1` is recorded in #373, and exact-source Gateway v0.2.1 GH-022 qualification for GH-008 is complete. The first public prerelease [`sdk-v0.1.0-beta.1`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1) was published on 2026-12-22 after Core/optional-Shizuku artifact verification, Gateway workflow execution, and exact Release/checksum read-back. Subsequent SDK publications remain separately owner-authorized and use the exact-source Gateway workflow.
3. Production APK signing and distribution remain separate owner-controlled actions requiring the protected signing Environment, secrets and independently verified certificate fingerprint. A public debug/test APK is not production-signed, Play Store-ready, or evidence of cellular/two-way compatibility.
4. Validate installation, upgrade/downgrade policy, data preservation, uninstall behavior, and artifact checksum on an owner-selected device when the owner elects to perform that optional acceptance.
5. Document SDK integration, public API stability, permissions, lifecycle ownership, and supported Android floor.
6. Keep PRs Draft until software acceptance and exact-head CI are complete; merge through the required protected-branch process. Owner publication approval remains separate.

**Exit criteria:** the owner-authorized SDK AAR prerelease beta.1 and latest standalone debug/test APK beta.4 (versionCode 6) are published under separate versioned channels; beta.3 was the initial standalone prerelease. No production-signed APK or Play Store distribution is required for software-development completion. Any subsequent publication follows the product-specific owner approval, artifact-verification, and truthful-claims controls above.

### P5 — Optional remote sync (deferred)

1. Keep offline local recording, import, playback, export and recovery fully usable without an account or network.
2. Keep #144 closed as `not_planned`; reopen only after a stable canonical contract v1 and a real compatible server pass shared conformance.
3. If the owner reopens this capability, define the independently versioned identity/session, device registration, metadata, resumable upload, idempotency, SHA-256 integrity, retention/deletion and conflict behavior, then add provider conformance tests before selecting a backend. Do not couple the Android SDK to Ghif endpoints, identity, storage or business logic.

**Exit criteria:** contract and conformance suite are independently usable; the local product remains fully functional when remote sync is absent or unavailable.

## R&D agent system

The agent platform is tracked separately from product implementation under umbrella issue [#10](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/10), with phase issues #11–#15. Its authority and evidence contract is defined in [R&D Agent System Charter](RD_AGENT_CHARTER.md), and its session input/output format is specified in [R&D Agent Task Contract](RD_AGENT_TASK_CONTRACT.md) and `agent-system/contracts/task.schema.json`. The planned sequence is A0 (charter/task contract/context pack/benchmark), A1 (GitHub-aware orchestrator and execution ledger), A2 (bounded specialists), A3 (evaluation and safety), and A4 (controlled automation and dry run). The system must operate the existing product backlog (#2–#9), not replace it. Research is read-only; code changes use reviewed branches/PRs; merge, release, permission, and hardware-evidence gates remain human-controlled.

## Working policy

- Use focused `feat/*`, `fix/*`, `ci/*`, and `docs/*` branches.
- Keep `main` stable; work through PRs and required CI.
- Prefer coherent, independently reviewable commits with explicit validation evidence; do not split one logical change into repetitive file-by-file commits.
- Re-run only failed jobs when the source SHA is unchanged; run the full gate after source/build/workflow changes.
- A cancelled or superseded workflow is neither a pass nor a source failure.
- Do not create a release tag, mark a PR ready, or claim device support without the corresponding acceptance evidence.

## Deferred, optional and non-blocking work

The local SDK/software foundation is integrated. Do not reopen completed implementation work or create speculative branches to work around external acceptance gates.

1. **Post-completion optional — #3 physical-device evidence:** closed by owner decision on 2026-12-05. Physical two-way evidence remains zero; it may be collected after software completion and must never be represented as an implementation blocker.
2. **Post-completion optional — #38 production APK signing:** closed by owner decision on 2026-12-05. Signing and publication require a separate owner request and owner-controlled signing material.
3. **Deferred research — #121 (closed as `not_planned`):** reopen only after a genuine versioned prompt/tool/skill behavior change is approved and an authorized non-paid baseline/candidate execution path exists. This is not a product-completion or release blocker; do not represent fixtures or CI as live model evaluation.
4. **Optional future capability — #144 Remote Vault client (closed as `not_planned`):** reopen only after stable canonical contract v1 and a real compatible server pass shared conformance. The independent [Remote Vault contract](https://github.com/mojtaba-arvin/remote-vault-contract) remains draft-only. This is not a local SDK blocker.
5. **Local-only provider compatibility:** the local-only provider audit is complete. No runtime hosting/service provider is applicable to the current offline app/SDK.

## Live delivery evidence and source of truth

This document is intentionally a durable product roadmap, not a live workflow ledger. The current default-branch SHA, open Issues and PRs, exact-head Actions results, branch-protection state, and release state change with repository activity and are authoritative in GitHub:

- [Default branch](https://github.com/mojtaba-arvin/android-sim-call-recorder/tree/main)
- [Issues](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues)
- [Pull requests](https://github.com/mojtaba-arvin/android-sim-call-recorder/pulls)
- [GitHub Actions](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions)

Use the linked Issue or PR for task-specific acceptance evidence. Do not copy transient SHAs, run IDs, or open-PR inventories into this roadmap. Keep this document focused on product direction, durable implementation boundaries, prioritized unfinished work, and acceptance gates.

See [Android product direction and delivery plan](PRODUCT_DIRECTION_2026-12.md) for product boundaries, completed SDK milestones and the detailed acceptance gates. The provider audit for the current offline-only runtime is in [Iranian hosting and service provider compatibility](IRANIAN_PROVIDER_COMPATIBILITY.md).
