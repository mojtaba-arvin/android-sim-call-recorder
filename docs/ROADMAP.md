# Engineering Roadmap

Last reviewed: 2026-12-01

## Product outcome

Deliver a native Android application and reusable SDK that can automatically capture cellular SIM calls with the highest practical device coverage, while accurately distinguishing a selectable capture path from verified two-way audio support.

A recording is accepted as successful only when the file is finalized, persisted metadata is consistent, and physical-device evidence confirms intelligible audio from both participants. A non-empty WAV, non-zero RMS, an opened AudioRecord, or green emulator CI is not proof of two-way capture.

## Current baseline

- The project is split into `:callrecorder-sdk` (recording engine) and `:app` (sample, diagnostics, playback, and integration-test host).
- The SDK exposes a public facade; implementation packages are internal and guarded against direct app imports.
- The user-armed automatic monitor and best-eligible selection lifecycle are implemented in software. Shizuku privileged `VOICE_CALL` and explicitly consented acoustic microphone strategies remain distinct.
- Shizuku must remain a strict privilege boundary: live UserService, allowed UID, audio-attribution readiness, and explicit user authorization. Never silently downgrade a Shizuku failure to a microphone source.
- Standard acoustic capture is not digital cellular downlink. Its limitations must remain explicit in product UI and documentation.
- Recording data remains app-private. WAV finalization and Room metadata consistency are release-critical.
- APK/AAR release automation exists, but no first public beta release is accepted until the required CI gate and physical-device validation policy are satisfied.
- API 24 is an experimental software compatibility floor, not a promise of cellular audio compatibility.
- The agent workflow is governed by the repository-root `AGENTS.md`; detailed history-derived process lessons are in [Engineering Execution Policy](ENGINEERING_EXECUTION_POLICY.md).

## Operational readiness snapshot — 2026-12-03

- Current `main` baseline: `8108d81ea491248dc53816b628c09dede67a90f5`.
- The current open delivery set is larger than the three external acceptance gates recorded in the older 2026-12-01 snapshot. GitHub Issues are the source of truth; the current local-library, SDK-provider, physical-device, signing, Remote Vault and agent-benchmark tracks are summarized in [PRODUCT_DIRECTION_2026-12.md](PRODUCT_DIRECTION_2026-12.md).
- Local library: #150 implementation is merged through PR #158 but remains open for system/provider acceptance; #153 recovery is in Draft PR #163 and currently fails exact-head process-death instrumentation; #151 export is Draft PR #164 stacked on #163.
- SDK architecture: #152 public provider contract, #166 provider lifecycle integration and #167 optional Shizuku artifact separation are separate delivery gates. The old PR #154 is closed and unmerged; its prototype does not satisfy these issues.
- External gates: #3 physical-device evidence, #38 production signing, #121 genuine agent regression evidence and #144 provider-neutral Remote Vault contract remain open.
- Documentation issue #168 owns this reconciliation. The old product-direction branch is stale and must not be merged as-is.
- Branch and workflow state must be rechecked from live refs and exact-head runs before merge. A green run on an older head, a cancelled run or emulator-only evidence cannot satisfy physical-device acceptance.

## Execution plan and acceptance gates

### P0 — Make CI trustworthy and economical

1. **Implemented, awaiting proof on the current head:** emulator-runner command now preserves the Gradle exit code while collecting best-effort diagnostics in one physical shell command.
2. **In progress:** complete API 24, API 26 and API 35 instrumentation on the current PR head; classify test failures separately from runner/bootstrap failures. A running job is not a pass.
3. Keep a single required-check aggregator. Documentation-only changes may skip expensive Android jobs, but every code/build/workflow change must execute the full required pipeline.
4. Let active emulator runs finish (`cancel-in-progress: false`); GitHub retains the newest pending run for the concurrency group. A canceled or superseded run is not a pass.
5. Upload unit, lint, instrumentation, and emulator diagnostics even when tests fail.
6. Keep dependency and action versions pinned or managed by Dependabot; review action runtime deprecation warnings.
7. Add the Gradle Wrapper only after validating the pinned Gradle distribution and wrapper checksum policy.

**Exit criteria:** required-check aggregator is green on the current PR head; all emulator API levels (24, 26, 35) pass; reports are retained; no false-green path exists.

### P1 — Recording lifecycle and file integrity

1. Continue adversarial verification of duplicate OFFHOOK events, concurrent starts, SIM switching, call-end during STARTING, service destruction, process death, and retry after failed start.
2. Keep file finalization independent of service watcher cancellation; atomically replace destination only after a complete WAV has been written.
3. Verify persisted source, selected strategy, SIM slot, start/stop reason, and capture diagnostics without persisting unnecessary subscription identifiers or call content.
4. Preserve first-open recovery semantics: stale active rows become INTERRUPTED, orphaned app-private `.wav.part` files are removed (including the pre-row-insert crash window), and promoted `.wav` files are preserved.
5. Verify retention cannot delete active/interrupted recordings or the last valid recording after a failed replacement. Validate finalized WAV headers and persisted sample-rate/channel metadata before marking COMPLETED.
6. Test notification Stop, disarm, denied foreground-service start, reboot/force-stop recovery, and Android 14+ microphone foreground-service restrictions.

**Exit criteria:** deterministic automated tests for lifecycle and storage invariants; no lost/false-COMPLETED recordings in fault-injection tests.

### P2 — Runtime strategy selection and observability

1. Preserve the distinction between strategy capability, runtime eligibility, arm-time session selection, observed signal, and verified device support.
2. **Implemented:** best-eligible selection snapshots live Shizuku UserService/UID/attribution readiness when the user arms monitoring, then fixes the selected mode until disarm. Remaining work is adversarial service-level coverage for stale/disconnected readiness and exact backend invocation.
3. **Partially implemented:** actual source and bounded diagnostic history are persisted. Structured fallback reasons are persisted as a first-class nullable field and shown in recording details; retain the timestamped event timeline for runtime source/permission changes.
4. **Implemented in current base:** `MicrophoneDiagnosticsPolicyTest` covers callback registration/session filtering/silenced transitions/cleanup/failure retry, and API 35 callback instrumentation covers platform delivery. Structured fallback-reason persistence and UI coverage are implemented. Keep these checks required; physical two-way evidence remains separate.
5. Preserve the fail-closed contract: no implicit cross-mode substitution, no one-sided VOICE_UPLINK/DOWNLINK success path, and no Shizuku-to-MIC fallback.
6. Ensure observability never logs phone numbers, ICCIDs, subscription IDs, call content, or audio samples.

**Exit criteria:** tests prove selector-to-backend invocation, stale/missing binder handling, UID/attribution/API/feature-flag gates, consent gates, actual-source persistence, diagnostic callback cleanup, route/source failures, and no-silent-fallback behavior.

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

## R&D agent system

The agent platform is tracked separately from product implementation under umbrella issue [#10](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/10), with phase issues #11–#15. Its authority and evidence contract is defined in [R&D Agent System Charter](RD_AGENT_CHARTER.md), and its session input/output format is specified in [R&D Agent Task Contract](RD_AGENT_TASK_CONTRACT.md) and `agent-system/contracts/task.schema.json`. The planned sequence is A0 (charter/task contract/context pack/benchmark), A1 (GitHub-aware orchestrator and execution ledger), A2 (bounded specialists), A3 (evaluation and safety), and A4 (controlled automation and dry run). The system must operate the existing product backlog (#2–#9), not replace it. Research is read-only; code changes use reviewed branches/PRs; merge, release, permission, and hardware-evidence gates remain human-controlled.

## Working policy

- Use focused `feat/*`, `fix/*`, `ci/*`, and `docs/*` branches.
- Keep `main` stable; work through PRs and required CI.
- Prefer coherent, independently reviewable commits with explicit validation evidence; do not split one logical change into repetitive file-by-file commits.
- Re-run only failed jobs when the source SHA is unchanged; run the full gate after source/build/workflow changes.
- A cancelled or superseded workflow is neither a pass nor a source failure.
- Do not create a release tag, mark a PR ready, or claim device support without the corresponding acceptance evidence.

## Immediate next actions

1. For #3, execute the documented consented incoming/outgoing call protocol on physical handsets, preserve device/build/carrier/SIM/route/backend provenance, assess near-end and far-end intelligibility separately, and obtain independent reviewer sign-off. Keep unsupported combinations unknown.
2. For #38, have the repository owner configure the protected `android-production-signing` Environment and documented secrets/fingerprint out-of-band; then manually dispatch the signing workflow with explicit confirmation only after exact-main-SHA required checks pass. Keep public APK distribution blocked until #3 and separate owner authorization are complete.
3. For #121, wait for a genuine approved agent prompt/tool/skill behavior change and an authorized non-paid execution path; then capture both complete versioned runs, validate evidence, and retain a non-overwriting comparison report.
4. Re-audit issue/branch/PR state whenever any external prerequisite becomes available. Do not create speculative implementation branches while the remaining acceptance criteria require physical devices, owner-held signing material, or genuine live evaluation.



---

## Product-direction refresh — 2026-12-02

See [Android product direction and delivery plan](PRODUCT_DIRECTION_2026-12.md) for the current project boundary, current Issue/PR inventory, Gradle Wrapper gap, optional Remote Vault integration and release gates. This refresh supersedes the older operational snapshot in this file: the currently observed open issues are #3, #38 and #121; open PRs #137/#138 are Dependabot maintenance; current branch inventory is main plus their two dependency branches. Physical-device evidence remains the product acceptance gate.
