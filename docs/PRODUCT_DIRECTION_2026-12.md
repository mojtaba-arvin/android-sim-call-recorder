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
- Generated Kotlin ABI enforcement (#171) follows #167 so the baseline includes the final public
  provider and optional-integration contract.
- Physical-device acceptance (#3), production signing (#38), real agent benchmark (#121), and
  Remote Vault contract/client (#144) remain separate delivery gates and do not block SDK module
  isolation work.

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

## Current repository state — 2026-12-03

This snapshot is maintained by Issue #168; GitHub Issues and PRs remain authoritative for live state.

- Current main baseline: `8108d81ea491248dc53816b628c09dede67a90f5`.
- Local-library delivery: #150 implementation is merged via PR #158; the issue remains open for end-to-end Storage Access Framework provider/system-picker acceptance. Recovery #153 is in Draft PR #163; its exact-head Android CI run #47085327670 failed because the process-death harness timed out after the promoted-WAV crash window. Export #151 is Draft PR #164 stacked on #163 and must be retargeted/revalidated after recovery merges.
- SDK extension work: public Capture Provider SPI #176 completed through merged PR #175; provider lifecycle integration #166 completed through merged PR #179; optional Shizuku artifact separation #167 is active in draft PR #181. Closed PRs #152 and #154 are historical/superseded work and are not delivery evidence.
- External acceptance gates remain open: #3 physical-device evidence (zero accepted evidence), #38 production APK signing (owner-controlled Environment/secrets/certificate verification), #121 genuine non-paid agent regression baseline, and #144 optional Remote Vault contract/integration.
- Product documentation reconciliation is tracked by #168. The previous `docs/product-direction-2026-12` branch is stale (3 ahead / 16 behind main) and is not a merge candidate.
- Current task branches include the active recovery/export and SDK work; inspect live branch and PR refs before any merge. Do not rely on historical inventories in old issue comments.

## Delivery sequence

### P0 — Local data integrity and user-owned media

1. Complete import provider/system-picker acceptance (#150).
2. Complete deterministic recovery of a promoted, digest-verified WAV after process death (#153).
3. Complete SAF export for both completed and verified recovered WAVs (#151).
4. Preserve provenance boundaries: imported audio is `USER_SELECTED_DOCUMENT`, never a cellular call record; recovered capture remains explicitly `RECOVERED`, never silently relabeled `COMPLETED`.
5. Require exact-head Android CI, all required emulator lanes, digest/read-back validation and crash-window coverage before merge.

**Exit:** import, recovery, playback, export and delete work offline; invalid, interrupted or tampered files remain unavailable; source files and metadata survive failed/cancelled operations.

### P1 — Public SDK contract and provider architecture

1. Stabilize the typed, privacy-safe public API and compatibility baseline (#152).
2. Integrate external provider sessions into the SDK-owned foreground-service/WAV/Room/recovery lifecycle (#166).
3. Remove Shizuku runtime classes and manifest components from the core SDK; deliver Shizuku as an optional artifact (#167).
4. Keep explicit provider selection, consent, disclosure, permission enforcement and fail-closed behavior.
5. Validate independent core-only and core-plus-Shizuku consumer artifacts, including runtime/manifest inspection and ABI compatibility checks.

**Exit:** a separately built consumer can use the core SDK without Shizuku; optional Shizuku support is independently consumable; providers use the durable SDK lifecycle without consumer access to internal implementation types.

### P2 — Physical-device acceptance

Execute the existing [Device Test Matrix](DEVICE_TEST_MATRIX.md) and #3 protocol on consented handsets. Test incoming/outgoing calls, near-end/far-end intelligibility, SIM slots, routes, Bluetooth, VoLTE/Wi-Fi Calling, screen-off, battery saver, process death and reboot/reauthorization. Preserve exact device/build/carrier/SIM/route/backend provenance and independent review.

**Exit:** only exact tuples with repeated validated evidence are marked supported. This gate controls public capture claims and APK distribution.

### P3 — Release readiness

- Keep SDK AAR distribution separate from app APK distribution.
- AAR publication requires manual owner approval and version/tag policy.
- App APK publication requires #38's protected `android-production-signing` Environment, owner-provisioned keystore secrets, independently verified certificate fingerprint, exact-main CI, signed artifact inspection, #3 physical acceptance and separate publication authorization.
- Never distribute debug or internal artifacts as public releases.
- Do not create a tag or release while these gates are open.

### P4 — Optional Remote Vault

Proceed with #144 only after an independently versioned provider-neutral contract v1 and conformance tests exist. Use Keystore-backed credentials, WorkManager, resumable transfer, bounded retries, idempotency and SHA-256 integrity. Local-only mode remains the default; do not delete local media on ambiguous server responses. No Ghif-specific endpoint or model belongs in this SDK.

### P5 — Agent engineering benchmark

Keep #121 deferred until a genuine versioned prompt/tool/skill behavior change and an authorized non-paid before/after execution path exist. Fixtures are not live-agent performance evidence.

## Execution and branch policy

- Keep `main` protected; use task-scoped branches and PRs.
- Do not merge a stale branch blindly or force-push/rewrite shared history.
- Require fresh checks on the exact current PR head; cancelled, superseded or older-head runs are not passes.
- Preserve fail-closed checks. Do not bypass branch protection or weaken tests to obtain a green run.
- Keep #3, #38, #121 and #144 open until their own acceptance criteria are met.
- Close an issue only after its full scope and evidence are complete; software implementation alone does not close external acceptance gates.

## Explicitly deferred

- Public APK release until physical-device acceptance and production signing are complete.
- Universal OEM/carrier support claims before exact-tuple evidence.
- Remote Vault implementation until contract v1 and conformance tests are ready.
- Agent benchmark execution without a genuine behavior change and authorized non-paid runs.
- Any Ghif-specific account, OTP, subscription, storage or backend coupling.
