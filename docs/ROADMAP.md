# Engineering Roadmap

Last reviewed: 2026-12-06

## Product outcome

Deliver a local-first Android recording application and reusable, provider-neutral SDK. Preserve reliable user-owned media workflows and make capture strategies explicit, consented and fail-closed. Cellular two-way capture remains evidence-gated: no selectable backend, emulator result or software test is a promise of universal OEM/carrier support.

A recording is accepted as successful only when the file is finalized, persisted metadata is consistent, and physical-device evidence confirms intelligible audio from both participants. A non-empty WAV, non-zero RMS, an opened AudioRecord, or green emulator CI is not proof of two-way capture.

## Current baseline

- Current protected `main`: `c24a3c7127710e9e60e9662353c72bbb7ea5479e`.
- Main contains the local app, provider-neutral `:callrecorder-sdk`, optional `:callrecorder-sdk-shizuku`, core-only and dual-AAR consumer smoke variants, generated ABI enforcement, and privacy-safe typed public facade.
- Public Capture Provider SPI (#176), provider lifecycle (#166), optional Shizuku artifact (#167), generated Kotlin ABI enforcement (#171), and privacy-safe facade migration (#188) are integrated.
- Offline import (#150), verified SAF WAV export (#151), and recoverable WAV lifecycle (#153) are integrated.
- PRs #189, #194, #196 and #202 are merged. PR #204 is open for the documentation reconciliation of #121 and #144.
- Owner decision on 2026-12-05 closed #3 (physical-device compatibility feedback) and #38 (production signing) as optional post-completion actions, not software-development blockers. #121 and #144 are closed as `not_planned` with explicit reopen triggers; neither is an active product-completion blocker. Issue #201 was addressed by merged PR #202's local-only provider compatibility audit.
- Physical cellular two-way evidence remains zero. No signed public APK, universal carrier compatibility or real Remote Vault interoperability is claimed.
- The agent workflow is governed by repository-root `AGENTS.md`; detailed process lessons are in [Engineering Execution Policy](ENGINEERING_EXECUTION_POLICY.md).

## Operational readiness snapshot — 2026-12-05

- Protected main is `eb6413f2e8e674874fce30ac283598e315b6243c`.
- Completed local delivery: #150 import, #151 export, #153 recovery; completed SDK foundation: #166, #167, #171, #176 and #188.
- Roadmap/context follow-ups #190, #194 and #196 are closed/merged. PR #194 exact-head Android CI #47532604461 and Agent System Contracts #47532604457 passed; PR #196 exact-head Android CI #47533218900 and Agent System Contracts #47533218870 passed.
- At the audit base, no PRs were open. Open issues were #201, #121 and #144; #201 was subsequently addressed by merged PR #202. #121 and #144 have since been closed as `not_planned` with explicit reopen triggers. #3 and #38 were already closed by owner decision.
- Exact audit-base push runs: Android CI #47544936596 and Agent system contracts #47544936595 completed successfully. The required-check aggregator and agent contracts passed; code-change-gated SDK/app tests, Compose UI tests, and the Android 16 permission probe were skipped on that documentation-only base commit. Skipped jobs are not test passes.
- Canonical Remote Vault remains `1.0.0-draft.3`; Android #182 contract-definition work being closed does not establish stable external contract v1 or real-server conformance.
- Refresh this snapshot from live GitHub after any material merge. Exact-head PR checks, mainline push checks, skipped jobs and physical acceptance must remain distinct.
 
## Execution plan and acceptance gates

### P0 — Make CI trustworthy and economical

1. **Implemented:** the checked-in Gradle Wrapper is the supported clean-checkout build entry point.
2. **Implemented:** a single required-check aggregator gates Android CI; exact-head results are mandatory and cancelled/superseded runs never count as passes.
3. **Implemented:** API 24, API 26 and API 35 software compatibility lanes, SDK/app tests, lint and AAR consumer smoke are part of the Android pipeline.
4. **Implemented:** Shizuku-sensitive paths trigger the API 36 audio-permission probe; it validates the emulator permission assumption only, not physical cellular audio.
5. **Integrated (PR #181):** both the core-only SDK consumer and the consumer of core plus optional Shizuku AARs are built and tested; the optional artifact owns Shizuku runtime dependencies and ShizukuProvider manifest contribution.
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

## Remaining acceptance gates — live 2026-12-06

The local SDK/software foundation is integrated. Do not reopen completed implementation work or create speculative branches to work around external acceptance gates.

1. **Post-completion optional — #3 physical-device evidence:** closed by owner decision on 2026-12-05. Physical two-way evidence remains zero; it may be collected after software completion and must never be represented as an implementation blocker.
2. **Post-completion optional — #38 production APK signing:** closed by owner decision on 2026-12-05. Signing and publication require a separate owner request and owner-controlled signing material.
3. **Deferred research — #121 (closed as `not_planned`):** reopen only after a genuine versioned prompt/tool/skill behavior change is approved and an authorized non-paid baseline/candidate execution path exists. This is not a product-completion or release blocker; do not represent fixtures or CI as live model evaluation.
4. **Optional future capability — #144 Remote Vault client (closed as `not_planned`):** reopen only after stable canonical contract v1 and a real compatible server pass shared conformance. The independent contract repository is still at `1.0.0-draft.3`. This is not a local SDK blocker.
5. **Local-only provider compatibility — #201:** delivered by merged PR #202. No runtime hosting/service provider is applicable to the current offline app/SDK. No runtime hosting/service provider is applicable to the current offline app/SDK.

## Live repository snapshot — 2026-12-06

- Protected `main`: `c24a3c7127710e9e60e9662353c72bbb7ea5479e`.
- PRs #181, #187, #189, #194, #196 and #202 are merged. PR #204 is the only open PR and carries the current documentation reconciliation.
- Current open issue: #203, which owns the #121/#144 documentation reconciliation. PR #204 is the active docs reconciliation; #201 was closed by merged PR #202. Issues #121 and #144 are closed as `not_planned` with explicit reopen triggers. #3 and #38 remain closed as optional post-completion owner actions.
- PR #194 exact-head Android CI #47532604461 and Agent System Contracts #47532604457 passed. PR #196 exact-head Android CI #47533218900 and Agent System Contracts #47533218870 passed.
- Exact audit-base push runs: Android CI #47544936596 and Agent system contracts #47544936595 completed successfully. The required-check aggregator and agent contracts passed; code-change-gated SDK/app tests, Compose UI tests and Android 16 shell probe were skipped on that documentation-only base commit. This is not a full test run or physical-device evidence.
- The latest full relevant source validation remains the successful exact-head PR runs above and the completed SDK implementation PR checks. No physical two-way cellular capture, signed APK, or stable Remote Vault interoperability is claimed.

See [Android product direction and delivery plan](PRODUCT_DIRECTION_2026-12.md) for product boundaries, completed SDK milestones and the detailed acceptance gates. The provider audit for the current offline-only runtime is in [Iranian hosting and service provider compatibility](IRANIAN_PROVIDER_COMPATIBILITY.md).
