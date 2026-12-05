# Engineering Roadmap

Last reviewed: 2026-12-04

## Product outcome

Deliver a native Android application and reusable SDK that can automatically capture cellular SIM calls with the highest practical device coverage, while accurately distinguishing a selectable capture path from verified two-way audio support.

A recording is accepted as successful only when the file is finalized, persisted metadata is consistent, and physical-device evidence confirms intelligible audio from both participants. A non-empty WAV, non-zero RMS, an opened AudioRecord, or green emulator CI is not proof of two-way capture.

## Current baseline

- Current protected `main` baseline: `e3e69627d707b6c8bb2043fc70f1689b94889435`.
- Main currently contains `:callrecorder-sdk`, `:app` and the core-only `:sdk-consumer-smoke`. The Shizuku optional artifact is not merged yet; PR #181 is implementing `:callrecorder-sdk-shizuku` and a separate dual-AAR consumer smoke app.
- The SDK exposes a public facade and provider SPI; implementation packages remain internal and guarded against direct app imports.
- Public Capture Provider SPI (#176) is complete through merged PR #175. External provider lifecycle integration (#166) is complete through merged PR #179. Exact-head Android CI runs #1482 and #1483 passed for PR #179 before merge.
- Local import (#150), verified WAV export (#151) and interrupted-WAV recovery (#153) are closed and integrated. The normal recording lifecycle now supports provider-backed PCM finalization, Room persistence, explicit Stop/Cancel, and recovery.
- Shizuku is still coupled to the core artifact on main. Draft PR #181 separates runtime dependencies, manifest ownership, AIDL/UserService and provider registration into an optional artifact; it must pass exact-head checks before the boundary is considered delivered.
- Generated Kotlin ABI enforcement (#171) remains open and follows #167. The human-readable API contract index is not a generated ABI dump.
- The user-armed automatic monitor and best-eligible selection lifecycle are implemented in software. Shizuku privileged `VOICE_CALL` and explicitly consented acoustic microphone strategies remain distinct; no silent cross-mode fallback is allowed.
- Standard acoustic capture is not digital cellular downlink. Its limitations must remain explicit in product UI and documentation.
- Recording data remains app-private. WAV finalization, digest integrity and Room metadata consistency are release-critical.
- API 24 is an experimental software compatibility floor, not a promise of cellular audio compatibility.
- APK/AAR release automation exists, but no first public beta release is accepted until exact-head CI, ABI policy, production signing and physical-device validation gates are satisfied.
- The agent workflow is governed by repository-root `AGENTS.md`; detailed process lessons are in [Engineering Execution Policy](ENGINEERING_EXECUTION_POLICY.md).

## Operational readiness snapshot — 2026-12-04

- Current `main` baseline is `e3e69627d707b6c8bb2043fc70f1689b94889435`.
- Closed delivery issues: #150 import, #151 export, #153 recovery, #166 provider lifecycle, #170 context refresh and #176 public Capture Provider SPI.
- Open product/owner issues: #3 physical-device/audio-route evidence; #38 production APK signing; #121 genuine agent regression baseline; #144 optional Remote Vault Android client; #167 optional Shizuku artifact; #171 generated Kotlin ABI enforcement; #182 Remote Vault Contract v1/conformance suite; #184 post-merge Agent System context refresh.
- Open PRs are draft #181 for #167 on `feat/issue-167-shizuku-optional-artifact` and draft #183 for #182 on `docs/issue-182-remote-vault-contract-v1`. PR #180 and its `refactor/issue-167-shizuku-optional-artifact` branch are superseded; do not continue work there.
- The #167 PR includes a core-only consumer and a dual-AAR consumer, plus dependency/manifest isolation checks. Its exact-head Android CI and Agent System Contracts must pass before merge.
- Physical-device evidence remains zero accepted handset trials. Emulator, Robolectric, synthetic WAV, Shizuku authorization and green CI are software evidence only.
- Production signing remains owner-controlled. Do not provision, print or commit signing secrets; no signed public APK or release is claimed.
- Remote Vault remains deferred until a separately versioned, provider-neutral contract and conformance tests exist; it does not block offline local use.
- Refresh branch/PR/check state from live GitHub before each new execution wave. A green run on an older head, a cancelled run or emulator-only evidence cannot satisfy a current acceptance gate.

## Execution plan and acceptance gates

### P0 — Make CI trustworthy and economical

1. **Implemented:** the checked-in Gradle Wrapper is the supported clean-checkout build entry point.
2. **Implemented:** a single required-check aggregator gates Android CI; exact-head results are mandatory and cancelled/superseded runs never count as passes.
3. **Implemented:** API 24, API 26 and API 35 software compatibility lanes, SDK/app tests, lint and AAR consumer smoke are part of the Android pipeline.
4. **Implemented:** Shizuku-sensitive paths trigger the API 36 audio-permission probe; it validates the emulator permission assumption only, not physical cellular audio.
5. **In progress in PR #181:** build and test both the core-only SDK consumer and the consumer of core plus optional Shizuku AARs; assert that only the optional artifact resolves Shizuku runtime dependencies and contributes ShizukuProvider.
6. Keep dependency and action versions pinned or managed by Dependabot, retain test/lint/emulator diagnostics on failure, and rerun required checks after any source/build/workflow change.

**Exit criteria:** current exact-head required-check aggregator is green; all applicable API lanes pass; both AAR consumer paths compile; core dependency/manifest isolation is verified; no false-green path exists.

### P1 — Recording lifecycle and file integrity

1. **Integrated:** #153 recovery, #151 export and #166 provider lifecycle are merged. Provider PCM is finalized into app-private WAVs with declared-length enforcement, PCM16 validation, digest sidecars and the existing Room recovery path.
2. Continue adversarial verification of duplicate OFFHOOK events, concurrent starts, SIM switching, call-end during STARTING, service destruction, process death, and retry after failed start.
3. Keep file finalization independent of service watcher cancellation; atomically replace destination only after a complete WAV has been written.
4. Verify persisted source, selected strategy, SIM slot, start/stop reason, and capture diagnostics without persisting unnecessary subscription identifiers or call content.
5. Preserve first-open recovery semantics: stale active rows become INTERRUPTED, orphaned app-private `.wav.part` files are removed (including the pre-row-insert crash window), and promoted `.wav` files are preserved.
6. Verify retention cannot delete active/interrupted recordings or the last valid recording after a failed replacement. Validate finalized WAV headers and persisted sample-rate/channel metadata before marking COMPLETED.
7. Keep notification Stop, provider Cancel, disarm, denied foreground-service start, reboot/force-stop recovery, and Android 14+ foreground-service restrictions covered by tests.

**Exit criteria:** deterministic automated tests for lifecycle and storage invariants; no lost/false-COMPLETED recordings in fault-injection tests.

### P2 — Runtime strategy selection and observability

1. Preserve the distinction between strategy capability, runtime eligibility, arm-time session selection, observed signal, and verified device support.
2. **Integrated:** the public Capture Provider SPI and SDK-owned provider lifecycle are merged. Provider selection is explicit; authorization/consent, session exclusivity, Stop/Cancel, finalization and no-implicit-fallback rules are enforced.
3. **Integrated (PR #181):** Shizuku runtime code is isolated in the optional provider artifact; core-only consumers do not inherit Shizuku runtime classes or manifest components, and the optional provider remains explicitly selectable and fail-closed.
4. **Integrated (PR #187 and PR #189):** generated Kotlin ABI compatibility is enforced with `checkKotlinAbi`, and the public facade uses privacy-safe typed handles instead of legacy raw domain/device-specific contracts.
5. Preserve the fail-closed contract: no implicit cross-mode substitution, no one-sided VOICE_UPLINK/DOWNLINK success path, and no Shizuku-to-MIC fallback.
6. Ensure observability never logs phone numbers, ICCIDs, subscription IDs, call content, or audio samples.

**Exit criteria:** tests prove selector-to-backend invocation, stale/missing binder handling, UID/attribution/API/feature-flag gates, consent gates, actual-source persistence, diagnostic callback cleanup, route/source failures, and no-silent-fallback behavior. Physical two-way evidence remains a separate P3 gate.

### P3 — Physical-device validation and compatibility evidence

1. Build a repeatable test protocol covering Android/API level, OEM/build fingerprint, carrier, SIM slot, VoLTE/VoWiFi state where applicable, route, Bluetooth state, and capture strategy.
2. For every trial, capture local diagnostics and separately assess near-end and far-end speech intelligibility.
3. Repeat incoming and outgoing calls, single-SIM and dual-SIM scenarios, screen-off/Doze, route changes, and service interruption.
4. Mark support only after repeated successful two-way trials on the exact device/build/carrier/route combination.
5. Keep untested combinations as unknown; never infer support from brand, chipset, API level, or Shizuku readiness.
6. Investigate vendor-specific APIs only with documented APIs or reproducible, legally distributable evidence.

**Exit criteria:** compatibility matrix contains evidence-backed results, known limitations, and reproducible test records; no blanket OEM support claims.

### P4 — Beta distribution and SDK quality

1. Complete CI and release asset verification before creating a beta tag.
2. Publish the SDK AAR and SHA-256 checksum only after explicit manual approval. Do not publish an app APK until production signing is configured, its certificate fingerprint is independently verified, and physical-device acceptance is complete.
3. Never use a debug-signed APK as a release asset. Clearly label any approved production-signed APK as sideload-only; do not imply Play Store readiness.
4. Validate installation, upgrade, downgrade policy, data preservation, uninstall behavior, and APK checksum on at least one physical device.
5. Document SDK integration, public API stability, permissions, lifecycle ownership, and supported Android floor.
6. Keep the PR Draft until all required gates are met; merge via a reviewed merge commit that preserves the existing commit history, never push directly to `main`.

**Exit criteria:** the SDK AAR release is reproducible and verifiable after manual approval; any app APK is production-signed, fingerprint-verified, and accepted on the documented physical-device matrix. Release notes disclose experimental audio support honestly.

### P5 — Optional remote sync (deferred)

1. Keep offline local recording, import, playback, export and recovery fully usable without an account or network.
2. For #144, define an independently versioned Remote Vault contract before any client implementation: identity/session, device registration, metadata, resumable upload, idempotency, SHA-256 integrity, retention/deletion and conflict behavior.
3. Add provider conformance tests and a fake/local server before selecting a backend. Do not couple the Android SDK to Ghif endpoints, identity, storage or business logic.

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

## Remaining acceptance gates — live 2026-12-05

The local SDK/software foundation is integrated. Do not reopen completed implementation work or create speculative branches to work around external acceptance gates.

1. **P3 — #3 physical-device evidence:** execute the existing consented incoming/outgoing call and route matrix on real handsets. Record exact device/build/carrier/SIM/route/backend provenance and assess near-end/far-end intelligibility separately. Physical evidence remains zero; emulator/CI evidence cannot satisfy this gate.
2. **P4 — #38 production APK signing:** owner must provision the protected `android-production-signing` Environment, keystore secrets and independently verified certificate fingerprint out-of-band. Dispatch only after exact-main required checks and explicit owner confirmation. Public APK distribution additionally requires #3 acceptance and separate publication authorization.
3. **Agent evaluation — #121:** remain blocked until a genuine versioned prompt/tool/skill behavior change and an authorized non-paid baseline/candidate execution path exist. Do not represent fixtures or CI as live model evaluation.
4. **Deferred — #144 Remote Vault client:** wait for stable canonical contract v1 and a real compatible server passing shared conformance. The Android issue #182 contract-definition work is closed, but the independent contract repository is still at `1.0.0-draft.3`; this does not block local offline functionality.

## Live repository snapshot — 2026-12-05

- Protected `main`: `8bcc32774495a31d6e0f48f9989586809b8f44cd`.
- PRs #181, #187, #189, #194 and #196 are merged; no PRs are open.
- Open product issues: #3, #38, #121 and #144.
- PR #194 exact-head Android CI #47532604461 and Agent System Contracts #47532604457 passed. PR #196 exact-head Android CI #47533218900 and Agent System Contracts #47533218870 passed.
- Mainline Android CI run #47533354887 completed with the required-check aggregator successful, but code-change-gated SDK/app tests, Compose UI tests and Android 16 shell probe were skipped. This is not a new full test run or physical-device evidence. Agent System Contracts run #47533354901 passed.
- The latest full relevant source validation remains the successful exact-head PR runs above and the completed SDK implementation PR checks. No physical two-way cellular capture, signed APK, or stable Remote Vault interoperability is claimed.

See [Android product direction and delivery plan](PRODUCT_DIRECTION_2026-12.md) for product boundaries, completed SDK milestones and the detailed acceptance gates.
