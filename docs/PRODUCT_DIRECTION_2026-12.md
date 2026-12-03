# Android product direction and delivery plan (2026-12)

**Status:** independent open-source Android recorder SDK and sample/diagnostics app. Local-first behavior remains the product baseline. This document supplements the existing [Engineering Roadmap](ROADMAP.md) and does not claim that cellular two-way capture has been proven.

## Product role

This repository owns:
- Native Kotlin recording engine and reusable `:callrecorder-sdk`.
- Android app/sample host, permissions and user consent UX, diagnostics, playback and local library.
- Capture strategy selection and device-specific compatibility evidence.
- Local persistence, WAV finalization, lifecycle/recovery and privacy-safe diagnostic export.

It does **not** own the Ghif backend, account system, remote storage implementation, speech processing or billing. It must remain useful without a Ghif account, server or network connection.

## Product promises and non-promises

- Local recording/library behavior remains available independently of optional sync.
- A capture strategy being selectable/available does not mean it captures both sides of a cellular call.
- Shizuku privilege checks remain fail-closed; never silently downgrade a privileged capture failure to microphone capture.
- Speakerphone + MIC is acoustic capture, not digital downlink.
- API 24 is a software compatibility experiment, not a cellular audio compatibility promise.
- No device/OEM/carrier/route is supported until the physical evidence validator accepts repeated incoming/outgoing near-end and far-end intelligibility evidence.
- No universal call-recording guarantee, public APK release, or production compatibility claim is implied by CI or emulator success.

## Current repository state (2026-12-03)

- Main is `a8f890953dd18651fc9e0f06ee2972a7e04e7062`. Exact-main Android CI run #47043517290 and Agent System Contracts run #47043517595 both completed successfully.
- Open PRs: [#138](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/138) dependency maintenance, [#158](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/158) local audio import, and [#159](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/159) recording recovery. #158 and #159 are Draft and must not be merged before their exact-head required checks pass.
- [#3 physical-device evidence](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/3) remains blocked by zero accepted physical-device/carrier/route tuples. Emulator, Robolectric, synthetic WAV, non-empty PCM, RMS and green CI are software evidence only.
- [#38 production APK signing](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/38) remains owner-controlled. The protected signing workflow requires explicit owner dispatch and owner-held signing inputs; no signed APK or public distribution is claimed.
- [#121 agent regression baseline](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/121) remains deferred until a real prompt/tool/skill behavior change and an authorized non-paid before/after execution pair exist.
- [#143 reproducible Gradle Wrapper](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/143) is closed; [PR #147](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/147) was merged.
- [#144 Remote Vault](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/144) remains deferred. Ghif #2 is planning-only and its in-repo contract notes are explicitly not stable or implemented; iOS #190 is blocked on the same independent contract. No standalone approved Remote Vault Contract v1/conformance package exists, so Android must not depend on Ghif internals.
- [#150 local audio import](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/150) is implemented on branch `feat/issue-150-offline-audio-import`, PR #158, exact head `057eb0958c721d777d539b61e57a262ecec7281a`. Exact-head Android CI run #47046704864 is pending after two earlier compile failures were corrected; no green result is claimed.
- [#151 local WAV export](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/151) has no implementation branch yet. It follows #150 and must support validated completed captures, imported WAVs, and—after #153 is merged—digest-verified RECOVERED captures.
- [#152 public SDK/Capture Provider contract](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/152) is deferred behind P0/P1. Draft PR #154 was closed without merging to free the limited PR slot; branch `feat/issue-152-public-capture-provider-api` is preserved at `9c81fb762162bff7b71df2fe257f8856e8ae725c`. Its exact-head Android CI passed, but the public ABI baseline, provider lifecycle integration and Shizuku-optional boundary remain incomplete.
- [#153 recording recovery](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/153) is implemented on branch `fix/issue-153-recoverable-wav`, Draft PR #159. Exact-head validation is pending; consult the PR for the live head and run IDs. Earlier run #47046556958 targeted an earlier code head and is not acceptance evidence. The branch does not yet satisfy #153's export criterion; #151 must export verified RECOVERED WAVs before #153 closes.
- Open maintenance PR #138 has Android CI success but Agent System Contracts failure; do not merge until that independent check is repaired.
- Current task branches: `feat/issue-150-offline-audio-import`, `fix/issue-153-recoverable-wav`, preserved/deferred `feat/issue-152-public-capture-provider-api`, and the Dependabot branch for PR #138.

## Delivery roadmap

### A0 — Reproducible contributor baseline

- Add Gradle Wrapper with pinned version and checksum (#143).
- Keep CI and README commands aligned with the wrapper.
- Preserve exact JDK/Android SDK requirements and current required checks.

**Exit:** clean checkout builds and tests using `./gradlew`, with wrapper integrity checked in CI.

### A1 — Local-first SDK and app reliability

- Keep the SDK/app module boundary stable. Defer the public Capture Provider extension/API compatibility contract in [#152](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/152) until P0 recording recovery and P1 local import/export are accepted; do not claim a stable provider API prematurely.
- Verify atomic WAV finalization, metadata consistency, app-private storage, crash/process-death recovery, playback/export/delete and retention. #153 owns verified RECOVERED state; #150 owns import; #151 owns SAF export and must include verified RECOVERED items.
- Maintain permission, foreground-service, Shizuku authorization and fail-closed privilege boundaries.
- Keep diagnostics useful while excluding phone numbers, ICCIDs, subscriber IDs, call content and audio from public telemetry.

**Exit:** exact-head unit/instrumentation/lint/build checks pass; local-only user workflow is documented and reliable. This does not imply physical cellular audio support.

### A2 — Physical-device evidence and truthful compatibility

- Execute the existing [Device Test Matrix](DEVICE_TEST_MATRIX.md) and #3 protocol on consented handsets.
- Test incoming and outgoing calls, SIM slots, routes and lifecycle cases.
- Verify near-end and far-end speech independently; record exact device/build/carrier/SIM/route/backend tuple.
- Use the evidence validator and independent reviewer sign-off.
- Keep all untested cells unknown; reject one-sided/silent/ambiguous results.

**Exit:** only exact tuples with repeated validated evidence are marked supported. This gate controls any public capture capability claim and APK distribution.

### A3 — Release tracks

- Keep SDK AAR distribution separate from app APK distribution.
- AAR: manual owner approval and version/tag policy.
- App APK: #38 signing Environment, verified certificate fingerprint, exact-main CI, signed artifact inspection, #3 physical acceptance and separate publication authorization.
- Never treat debug or internal signed artifacts as public releases.

### A4 — Optional Remote Vault integration

After the independently versioned Remote Vault Contract v1 is stable:
- Implement an optional SDK/client adapter; no direct Ghif endpoints or data models.
- Use Keystore-backed credentials, WorkManager, resumable transfer, bounded retries, idempotency and SHA-256 integrity.
- Keep local-only mode working without account/network.
- Preserve local originals until server commit is verified and the user-approved retention policy permits deletion.

Tracked in [#144](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/144). This is not a blocker for the local SDK/app.

### A5 — Agent engineering benchmark (deferred)

Continue #121 only when there is a genuine versioned prompt/tool/skill change and authorized non-paid before/after runs. Fixtures are not live-agent performance evidence.

## Branch and issue policy

- Keep `main` protected; use task-scoped branches and PRs.
- Do not create speculative product branches while the remaining gates require physical devices, owner-held signing material or external model execution.
- Dependabot PRs remain isolated maintenance changes; inspect exact checks before merge.
- Keep #3/#38/#121 open until their own acceptance criteria are met.
- No issue is closed merely because a related software implementation or CI job passed.

## Explicitly deferred

- Optional Remote Vault client until contract v1 and conformance tests exist.
- Public APK release until #3 and #38 gates pass.
- Broad OEM/carrier support claims before exact tuple evidence.
- Agent benchmark work without a genuine behavior change.
- Any Ghif-specific SDK dependency or backend coupling.


## Contributor branch naming

Use the repository's issue-linked branch policy: `docs/issue-<number>-<slug>` for documentation work. The roadmap PR must validate the branch name as well as the documentation content.
