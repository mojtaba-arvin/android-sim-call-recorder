# Engineering Roadmap

Last reviewed: 2026-12-15

## Product outcome

Deliver a local-first Android recording application and reusable, provider-neutral SDK. Preserve reliable user-owned media workflows and make capture strategies explicit, consented and fail-closed. Cellular two-way capture remains evidence-gated: no selectable backend, emulator result or software test is a promise of universal OEM/carrier support.

A recording is accepted as successful only when the file is finalized, persisted metadata is consistent, and physical-device evidence confirms intelligible audio from both participants. A non-empty WAV, non-zero RMS, an opened AudioRecord, or green emulator CI is not proof of two-way capture.

## Current baseline

- The local app and provider-neutral `:callrecorder-sdk` are integrated, including the public Capture Provider SPI, SDK-owned provider lifecycle, optional `:callrecorder-sdk-shizuku` artifact, core-only and dual-AAR consumer smoke variants, generated Kotlin ABI enforcement, and a privacy-safe typed public facade.
- Offline import, verified SAF WAV export, and recoverable WAV lifecycle are integrated.
- Owner decisions keep physical-device compatibility feedback and production APK signing as optional post-completion actions, not software-development blockers. The deferred benchmark and Remote Vault client remain closed as `not_planned` with explicit reopen triggers.
- Physical cellular two-way evidence remains zero. No signed public APK, universal carrier compatibility or real Remote Vault interoperability is claimed.
- The agent workflow is governed by repository-root `AGENTS.md`; detailed process lessons are in [Engineering Execution Policy](ENGINEERING_EXECUTION_POLICY.md).

## Current integration tracks

### Ghif white-label host app (#242)

The reusable `standalone` and `ghif` Gradle variants are implemented and merged in PR #262. They belong to the Android host app, not the provider-neutral recording SDK. The build preserves standalone identity and behavior, validates the distinct Ghif application ID/display name/palette/adaptive and legacy launcher resources, and fails closed for missing or invalid inputs. The Android archive gate verifies the exact ZIP-byte SHA-256 and exact file/content correspondence between the declared archive resource directory and the extracted Gradle resources. Android now has a profile-driven build helper that reads the complete `ghif.brand-profile/v1` JSON contract, fetches the profile and Android archive from the same immutable Ghif commit, verifies exact archive bytes and safely extracts the assets before mapping canonical values into Gradle. Synthetic fixtures test this ingestion; they are not product branding. Remaining work is publication of the real profile and immutable Android/iOS brand archives in Ghif #208, followed by a build using those owner-approved values. Signing and publication remain separate owner-controlled actions.

### Optional Ghif adapters (#243)

Ghif authentication, device lifecycle, telemetry and push integrations are optional host-app adapters. They must not add Ghif identity, network or business dependencies to the recording SDK, and standalone recording/library behavior must remain fully usable offline.

Implementation remains contract-gated by the independently owned Ghif API work:

- [Ghif #174](https://github.com/mojtaba-arvin/ghif/issues/174) owns OTP/session/device operations and account-deletion semantics. Its `MOBILE_CLIENT_API_V1.yaml` is now stable `1.0.0`, merged in Ghif PR #291 at immutable source commit `615e84122ec9cdcd788097c3677f2c48e50204a5`. Android's shared fixture mirror and version assertion are pinned to this exact commit; the iOS pin update is tracked by iOS #248. This is contract publication, not production activation.
- Android PR #264 provides an isolated auth/device adapter against the published Mobile Client API contract (OTP, refresh rotation, session/logout, device register/list/revoke), with Android Keystore token storage and app-installation identity. PR #271 adds deterministic fixture tests for the shared auth/device contract. The fixture mirror and test assertion now pin stable `1.0.0` from Ghif commit `615e84122ec9cdcd788097c3677f2c48e50204a5`. The adapter remains outside product UI and disabled by default; fixture tests are not live Ghif interoperability evidence.
- Ghif #175 remains open for stable consumer pins, exact-version consumer conformance and deployment qualification. Ghif PR #337 promoted `MOBILE_TELEMETRY_V1.yaml` and `MOBILE_TELEMETRY_EVENT_V1.schema.json` to stable `1.0.0` at immutable source commit `80f78050beb83106b81dbf93b3643e326742db3c`. Android pins the exact OpenAPI, event-schema and canonical valid-batch fixture blobs from that commit; Robolectric conformance tests cover all five event types, required fields, allowlisted properties/enums, sequence bounds and the 64 KiB request limit. This is local consumer conformance, not live Ghif deployment evidence. iOS still needs its stable-version pin and exact-version conformance.
- The Android Ghif host flavor contains an isolated stable-v1 telemetry adapter: a bounded 500-event/1 MiB/7-day local queue, batches of at most 50 events/64 KiB, per-installation sequence/idempotency, account-session binding, and bounded exponential retry with jitter capped at 15 minutes. Overflow drops oldest telemetry only and records a local drop count; the adapter remains optional and disabled by default.
- Android PR [#286](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/286) hardens local telemetry/session lifecycle: pending events are discarded before a replacement OTP session is persisted, after refresh-token rejection (HTTP 400/401), and on logout even when the remote endpoint fails or no local session remains. Deterministic tests cover these transitions and orphaned queues. PR [#289](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/289) adds regression coverage for discarding pending telemetry when local token clearing fails during logout or rejected refresh. PR [#290](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/290) adds offline-startup coverage (empty session inspection makes no network call) and verifies repeated device registration reuses the stable installation UUID. These tests use deterministic fakes; they do not prove upstream idempotency or live Ghif conformance. None of these changes adds consent UI, background scheduling, production activation, or live integration.
- The adapter exposes only the five contract event types and their fixed property allowlists. It excludes phone numbers, contacts, names/emails, call/audio/transcript/message content, raw filenames, credentials, hardware/ad IDs, raw IP/user-agent and arbitrary properties. Random per-attempt operation IDs are correlation-only and never media IDs.
- Telemetry remains explicitly opt-in and disabled by default, is not wired into product UI or background scheduling, and does not block recording. The stable-v1 adapter and its immutable shared-schema/fixture tests are not live Ghif deployment acceptance. Keep it disabled until deployment qualification; production activation remains a separate decision.
- Push-token registration and delivery still have no published client API contract. A telemetry `push_permission_changed` event is only an OS permission observation; it is not push registration or delivery evidence. Do not invent a push API.
- Remote Vault remains a separate optional contract at `1.0.0-draft.7`; it is not a Ghif identity or telemetry dependency and must not be presented as stable-v1 interoperability.

No optional integration may add Ghif identity/network dependencies to `:callrecorder-sdk`, and none may block standalone recording, consent, local storage, playback, export or deletion. Never send phone numbers, contacts, call content, audio bytes, raw filenames, credentials or signed media URLs as telemetry. Do not infer app-store installs from first telemetry activation, nor upload outcomes or push delivery from client-side events.

### AI Studio native import experiment (#251)

The initial GitHub Import compatibility experiment is isolated from product delivery. Repository preparation is complete, but the result requires the owner's authenticated AI Studio session to verify that the native five-module Gradle project is preserved. Keep the experiment branch isolated; do not assume Android GitHub Sync support, convert the project to a web app, or export generated changes back into the repository. This experiment is not a local SDK/software completion gate.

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

### Post-completion optional — Owner-controlled publication

1. If the owner elects to publish, complete CI and release-asset verification before creating a beta tag.
2. Any SDK AAR or app APK publication is an owner-triggered action requiring explicit manual approval. App APK publication additionally requires owner-controlled production signing and independent certificate verification; physical-device feedback is optional post-completion and is not a development prerequisite.
3. Never use a debug-signed APK as a release asset. Clearly label any approved production-signed APK as sideload-only; do not imply Play Store readiness.
4. For an owner-authorized publication, validate installation, upgrade/downgrade policy, data preservation, uninstall behavior, and artifact checksum on an owner-selected device.
5. Document SDK integration, public API stability, permissions, lifecycle ownership, and supported Android floor.
6. Keep PRs Draft until software acceptance and exact-head CI are complete; merge through the required protected-branch process. Owner publication approval remains separate.

**Exit criteria:** no public SDK/APK release is required for software-development completion. Any later publication is owner-authorized and follows the signing, artifact-verification, and truthful-claims controls above.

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
