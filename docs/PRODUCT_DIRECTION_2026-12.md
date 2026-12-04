# Android product direction and delivery plan (2026-12)

**Status:** independent open-source Android recording SDK and sample/diagnostics app. Local-first behavior is the product baseline. This document supplements [the Engineering Roadmap](ROADMAP.md); it does not claim cellular two-way capture has been proven.

## Execution update — 2026-12-04

- Public provider SPI (#176) is complete through merged PR #175.
- Provider lifecycle integration (#166) is complete through merged PR #179 at merge commit
  e3e69627d707b6c8bb2043fc70f1689b94889435. Exact-head Android CI, API 24/26/35, SDK/app tests,
  lint and AAR checks passed; this does not establish physical-device audio acceptance.
- Optional Shizuku artifact separation (#167) is being implemented in draft PR #181 on
  feat/issue-167-shizuku-optional-artifact. The core/optional module split, consumer smoke apps,
  dependency/manifest isolation checks and API 36 audio-probe classification are in place;
  exact-head CI is pending.
- Generated Kotlin ABI enforcement (#171) follows #167 and post-merge context refresh #184 so the baseline includes the final public
  provider and optional-integration contract.
- Physical-device acceptance (#3), production signing (#38), real agent benchmark (#121), and
  Remote Vault Contract v1/conformance (#182) and the later Android client (#144) remain separate
  delivery gates and do not block SDK module isolation work.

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

## Current repository state — 2026-12-04

This snapshot is maintained by Issue #168; GitHub Issues and PRs remain authoritative for live state.

- Current protected main baseline: `e3e69627d707b6c8bb2043fc70f1689b94889435`.
- Local-library delivery: import #150, export #151 and recoverable WAV lifecycle #153 are closed and integrated. Continue preserving offline-only behavior, digest/read-back validation and crash-window coverage; do not reopen completed issues for physical cellular audio evidence.
- SDK extension work: public Capture Provider SPI #176 is complete through merged PR #175; provider lifecycle integration #166 is complete through merged PR #179; optional Shizuku artifact separation #167 is active in draft PR #181. The core-only AAR boundary is not considered delivered until #181's exact-head checks pass and it merges.
- ABI enforcement #171 follows #167 and #184. Generate the Kotlin ABI baseline only after the optional transport/output API and provider module have merged and the post-merge context snapshot is refreshed.
- External acceptance gates remain open: #3 physical-device evidence (zero accepted evidence), #38 production APK signing (owner-controlled Environment/secrets/certificate verification), and #121 genuine non-paid agent regression baseline.
- Remote Vault is split contract-first: #182 owns the independently versioned provider-neutral Contract v1 and conformance suite; #144 owns the later optional Android client and depends on #182 plus server-side compatibility evidence.
- Product documentation reconciliation #168 is closed. The older `docs/product-direction-2026-12` branch is historical and not a merge candidate.
- Open PRs are draft #181 (#167) and draft #183 (#182). Active branches are `feat/issue-167-shizuku-optional-artifact` and `docs/issue-182-remote-vault-contract-v1`; PR #180 and its `refactor/issue-167-shizuku-optional-artifact` branch are superseded. Older #151/#152/#153 branches are historical and must not be used for new work.
- Current open issues are #3, #38, #121, #144, #167, #171, #182 and #184.

## Delivery sequence

### P0 — Preserve local data integrity and user-owned media

1. Keep import, recovery, playback, export and delete usable offline.
2. Preserve provenance boundaries: imported audio is `USER_SELECTED_DOCUMENT`, never a cellular call record; recovered capture remains explicitly `RECOVERED`, never silently relabeled `COMPLETED`.
3. Require exact-head Android CI, digest/read-back validation and crash-window coverage for future changes to the local library.
4. Keep invalid, interrupted or tampered files unavailable; source files and metadata must survive failed/cancelled operations.

**Exit:** import, recovery, playback, export and delete remain deterministic and offline; no lost/false-COMPLETED recordings.

### P1 — Public SDK contract and provider architecture

1. **Complete:** public Capture Provider SPI (#176) and SDK-owned provider lifecycle (#166).
2. **In progress:** remove Shizuku runtime classes/dependencies and manifest components from the core SDK; deliver Shizuku as an optional artifact (#167).
3. **Next:** complete post-merge context refresh #184, then enforce generated Kotlin ABI compatibility (#171).
4. Keep explicit provider selection, consent, disclosure, permission enforcement and fail-closed behavior.
5. Validate independent core-only and core-plus-Shizuku consumer artifacts, including runtime/manifest inspection and ABI compatibility checks.

**Exit:** a separately built consumer can use the core SDK without Shizuku; optional Shizuku support is independently consumable; providers use the durable SDK lifecycle without consumer access to internal implementation types.

### P2 — Physical-device acceptance

Execute the existing [Device Test Matrix](DEVICE_TEST_MATRIX.md) and #3 protocol on consented handsets. Test incoming/outgoing calls, near-end/far-end intelligibility, SIM slots, routes, Bluetooth, VoLTE/Wi-Fi Calling, screen-off, battery saver, process death and reboot/reauthorization. Preserve exact device/build/carrier/SIM/route/backend provenance.

**Exit:** only exact tuples with repeated validated evidence are marked supported. This gate controls public capture claims and APK distribution.

### P3 — Release readiness

- Keep SDK AAR distribution separate from app APK distribution.
- AAR publication requires manual owner approval and version/tag policy.
- App APK publication requires #38's protected `android-production-signing` Environment, owner-provisioned keystore secrets, independently verified certificate fingerprint, exact-main CI, signed artifact inspection, #3 physical acceptance and separate publication authorization.
- Never distribute debug or internal artifacts as public releases.
- Do not create a tag or release while these gates are open.

### P4 — Optional Remote Vault

Complete #182 first: publish the independently versioned provider-neutral contract and reusable conformance suite. Only then proceed with #144's optional Android client. Use Keystore-backed credentials, WorkManager, resumable transfer, bounded retries, idempotency and SHA-256 integrity. Local-only mode remains the default; do not delete local media on ambiguous server responses. No Ghif-specific endpoint or model belongs in this SDK.

### P5 — Agent engineering benchmark

Keep #121 deferred until a genuine versioned prompt/tool/skill behavior change and an authorized non-paid before/after execution path exist. Fixtures are not live-agent performance evidence.

## Execution and branch policy

- Keep `main` protected; use task-scoped branches and PRs.
- Do not merge a stale branch blindly or force-push/rewrite shared history.
- Require fresh checks on the exact current PR head; cancelled, superseded or older-head runs are not passes.
- Preserve fail-closed checks. Do not bypass branch protection or weaken tests to obtain a green run.
- Keep #3, #38, #121, #144, #167, #171, #182 and #184 open until their own acceptance criteria are met.
- Close an issue only after its full scope and evidence are complete; software implementation alone does not close external acceptance gates.

## Explicitly deferred

- Public APK release until physical-device acceptance and production signing are complete.
- Universal OEM/carrier support claims before exact-tuple evidence.
- Remote Vault client implementation until #182 contract v1 and conformance tests are ready.
- Agent benchmark execution without a genuine behavior change and authorized non-paid runs.
- Any Ghif-specific account, OTP, subscription, storage or backend coupling.
