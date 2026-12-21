# Android product direction and delivery plan (2026-12)

**Status:** independent open-source Android recording SDK and sample/diagnostics app. Local-first behavior is the product baseline. This document supplements [the Engineering Roadmap](ROADMAP.md); it does not claim cellular two-way capture has been proven.

## Execution update — 2026-12-06

- Public provider SPI (#176), SDK-owned provider lifecycle (#166), optional Shizuku artifact separation (#167), generated Kotlin ABI enforcement (#171), and privacy-safe facade migration (#188) are complete and merged.
- PR #189 merged the #188 facade migration at `0b30046848df0c7069f4c36c95ff3d0a158f63f6`. Exact-head Android CI run #47530054064 passed after fixing the required `CallRecord.failureReason` test fixture. The Android 16 permission probe was not part of this PR's audio-path scope and is not claimed as passed.
- Offline import (#150), SAF WAV export (#151) and recoverable WAV lifecycle (#153) are complete and closed.
- Owner decision on 2026-12-05 closed #3 and #38 as optional post-completion actions; physical-device compatibility feedback and production signing are not software-development blockers. #121 and #144 are closed as `not_planned` with explicit reopen triggers; neither is an active product-completion blocker. Issue #201 was addressed by merged PR #202's local-only provider audit.
- No physical cellular two-way audio, public APK release, signed artifact or Remote Vault interoperability is claimed by the merged software work.

## Product role and boundaries

This repository owns the native Kotlin recording engine and reusable SDK, the Android sample/diagnostics host, consent and permission UX, capture-strategy selection, local persistence, WAV finalization/recovery, playback, import/export and device-specific compatibility evidence.

It does not own Ghif accounts, OTP, subscriptions, remote storage implementation, speech processing or billing. The app and SDK must remain useful without a Ghif account, server or network.

## Promises and non-promises

- Local recording and library workflows remain available offline; remote sync is optional and separately contracted.
- A selectable or available capture strategy is not proof of two-sided cellular audio.
- Shizuku privilege checks remain fail-closed. A privileged capture failure must never silently downgrade to microphone capture.
- Speakerphone + MIC is acoustic capture, not digital cellular downlink.
- API 24 is a software compatibility floor/experiment, not a cellular audio compatibility promise.
- No device/OEM/carrier/route is supported until repeated incoming and outgoing physical calls demonstrate independently intelligible near-end and far-end audio for that exact tuple.
- CI, Robolectric, emulator tests, non-empty PCM, RMS and synthetic WAVs are not physical modem/audio-HAL evidence.
- No public APK release, universal compatibility claim or production capture guarantee is implied by software checks.

## Current repository state — 2026-12-06

This snapshot is maintained by Issues #190 and #197; GitHub Issues and PRs remain authoritative for live state.

- Current protected main baseline: `bb06bb5b245d29d20647293b04db9420a7338234`.
- Local library delivery is complete: import #150, export #151 and recoverable WAV lifecycle #153 are closed and integrated.
- SDK foundation is complete: public Capture Provider SPI #176, provider lifecycle #166, optional Shizuku artifact #167, generated ABI enforcement #171 and privacy-safe facade migration #188 are closed and merged.
- PR #189 merged #188 at `0b30046848df0c7069f4c36c95ff3d0a158f63f6`; exact-head Android CI #47530054064 passed. PR #194 merged the roadmap reconciliation at `7dafe7cda1633374643e1d3b0b510b96c9356d5c`, with Android CI #47532604461 and Agent System Contracts #47532604457 passing on its exact head. PR #196 refreshed the agent context; exact-head Android CI #47533218900 and Agent System Contracts #47533218870 passed. PR #202 then merged the local-only provider compatibility audit at `bb06bb5b245d29d20647293b04db9420a7338234`; its exact-head required checks passed.
- #3 and #38 were closed on 2026-12-05 as optional post-completion owner actions. #121 is closed as `not_planned` deferred research; reopen only after a genuine approved behavior change and authorized non-paid before/after execution path exist.
- Remote Vault is contract-first: #144 is closed as `not_planned` optional future sync; reopen only after stable independent contract v1 and real-server conformance. It is not a local SDK blocker.
- At the audit base, open issues were #201, #121 and #144. #201 was closed by merged PR #202; #121 and #144 have since been closed as `not_planned` with explicit reopen triggers. Issue #190 tracks the prior roadmap reconciliation.
- The SDK remains independent of Ghif accounts, OTP, subscriptions, server APIs, storage implementation, speech processing and billing.

## Delivery sequence

### P0 — Preserve local data integrity and user-owned media

1. Keep import, recovery, playback, export and delete usable offline.
2. Preserve provenance boundaries: imported audio is `USER_SELECTED_DOCUMENT`, never a cellular call record; recovered capture remains explicitly `RECOVERED`, never silently relabeled `COMPLETED`.
3. Require exact-head Android CI, digest/read-back validation and crash-window coverage for future changes to the local library.
4. Keep invalid, interrupted or tampered files unavailable; source files and metadata must survive failed/cancelled operations.

**Exit:** import, recovery, playback, export and delete remain deterministic and offline; no lost/false-COMPLETED recordings.

### P1 — Public SDK contract and provider architecture (complete)

- Public Capture Provider SPI (#176) and SDK-owned provider lifecycle (#166) are merged.
- Shizuku is an optional artifact (#167); core-only and core-plus-Shizuku consumer boundaries are validated.
- Generated Kotlin ABI compatibility enforcement (#171) is committed and checked in CI.
- The public facade migration (#188) replaces legacy domain/device-specific contracts with typed privacy-safe handles.
- Explicit provider selection, consent, disclosure, permission enforcement and fail-closed behavior remain mandatory for future providers.

**Exit:** the reusable SDK exposes a provider-neutral contract and durable lifecycle without requiring consumers to import internal implementation or Shizuku types. This software gate is complete; physical-device feedback is optional after software completion and does not block implementation.

### Post-completion optional — Physical-device compatibility feedback

After software completion, the owner may execute the existing [Device Test Matrix](DEVICE_TEST_MATRIX.md) and the former #3 protocol on consented handsets. Test incoming/outgoing calls, near-end/far-end intelligibility, SIM slots, routes, Bluetooth, VoLTE/Wi-Fi Calling, screen-off, battery saver, process death and reboot/reauthorization. Preserve exact device/build/carrier/SIM/route/backend provenance.

**Optional evidence:** only exact tuples with repeated validated evidence may be marked supported. This controls device-support claims only; it is not a software-development completion gate and does not block a clearly labelled standalone debug/test APK release.

### Post-completion optional — Owner-controlled publication

- Keep SDK AAR distribution separate from app APK distribution.
- Any AAR publication requires manual owner approval and version/tag policy.
- Standalone debug/test APK publication is a separate, owner-triggered channel with its own immutable version, versionCode and changelog. It may be publicly released after exact-source CI, tag/version validation, manifest/provenance/checksum verification and explicit authorization; it must disclose debug signing and say DEBUG / TEST — NOT FOR PRODUCTION.
- Production APK publication requires the protected `android-production-signing` Environment, owner-provisioned keystore secrets, independently verified certificate fingerprint, exact-main CI, signed artifact inspection and separate publication authorization. Physical-device feedback does not gate the debug/test channel and remains separate from production distribution.
- Never present a debug/test APK or an internal CI artifact as production-signed, Play Store-ready or device-compatible.
- Do not create a tag or release without explicit owner approval and verified artifacts.

### P4 — Optional Remote Vault

Complete #182 first: publish the independently versioned provider-neutral contract and reusable conformance suite. Only then proceed with #144's optional Android client. Use Keystore-backed credentials, WorkManager, resumable transfer, bounded retries, idempotency and SHA-256 integrity. Local-only mode remains the default; do not delete local media on ambiguous server responses. No Ghif-specific endpoint or model belongs in this SDK.

### P5 — Agent engineering benchmark

Keep #121 deferred until a genuine versioned prompt/tool/skill behavior change and an authorized non-paid before/after execution path exist. Fixtures are not live-agent performance evidence.

## Execution and branch policy

- Keep `main` protected; use task-scoped branches and PRs.
- Do not merge a stale branch blindly or force-push/rewrite shared history.
- Require fresh checks on the exact current PR head; cancelled, superseded or older-head runs are not passes.
- Preserve fail-closed checks. Do not bypass branch protection or weaken tests to obtain a green run.
- #3 and #38 were closed on 2026-12-05 as optional post-completion owner actions. #121 and #144 are closed as `not_planned`, not active blockers. Reopen #121 only after an approved behavior change and authorized non-paid baseline/candidate execution path exist; reopen #144 only after stable independent contract v1 and real-server conformance exist. #167, #171, #176, #182, #184, #188, #189 and #202 are completed.
- Close an issue only after its full scope and evidence are complete; software implementation alone does not close external acceptance gates.

## Explicitly deferred

- Public APK release until owner-authorized publication and production signing are complete; neither is a software-development gate.
- Physical-device compatibility feedback after software completion, not as a prerequisite to closing development issues.
- Universal OEM/carrier support claims before exact-tuple evidence.
- Remote Vault client implementation until #182 contract v1 and conformance tests are ready.
- Agent benchmark execution without a genuine behavior change and authorized non-paid runs.
- Any Ghif-specific account, OTP, subscription, storage or backend coupling.

## Live reconciliation — 2026-12-05 (post-PR #196)

- Audit base on protected `main`: `eb6413f2e8e674874fce30ac283598e315b6243c` (before the Issue #201 PR).
- PR #189 merged the privacy-safe SDK facade migration. Its exact-head Android CI passed on PR head `61af6ed3690e22bdbff94946b9d1bcae01a6f70b` (run #47530054064).
- PR #194 merged the roadmap reconciliation at `7dafe7cda1633374643e1d3b0b510b96c9356d5c`; exact-head Android CI #47532604461 and Agent System Contracts #47532604457 passed.
- PR #196 refreshed the agent context after that roadmap merge and produced the current main SHA; exact-head Android CI #47533218900 and Agent System Contracts #47533218870 passed.
- Exact audit-base push runs: Android CI #47544936596 and Agent system contracts #47544936595 completed successfully. The required-check aggregator and agent contracts passed; SDK/app tests, Compose UI tests and the Android 16 shell probe were skipped by code-change detection. Do not describe skipped jobs as passing tests.
- No PRs were open at the audit base. Open issues were #201, #121 and #144. #201 was addressed by merged PR #202; at that audit point #121 and #144 remained open and were subsequently closed as `not_planned`. #3 and #38 are closed as optional post-completion owner actions.
- Physical cellular two-way evidence remains zero. No signed APK, public app release, or universal OEM/carrier compatibility is claimed.
- Android #182's contract-definition work is closed, but the canonical `remote-vault-contract` repository remains at `1.0.0-draft.4`; #144 must stay blocked until stable contract v1 and real-server conformance exist.
- Keep the app and SDK usable offline without Ghif, accounts, remote storage or network. The remaining #121/#144 tracks do not block local delivery; no external provider is required for the current product. See [Iranian hosting and service provider compatibility](IRANIAN_PROVIDER_COMPATIBILITY.md).
