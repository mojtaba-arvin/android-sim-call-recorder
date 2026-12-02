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

## Current repository state (2026-12-02)

- Open product/operations issues: [#3 physical-device evidence](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/3), [#38 production APK signing](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/38), [#121 agent regression baseline](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/121), [#143 reproducible Gradle Wrapper](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/143), [#144 provisional Remote Vault](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/144), [#150 local audio import](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/150), [#151 local WAV export](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/151), and [#152 public SDK/Capture Provider contract](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/152).
- [#3 remains blocked by zero accepted physical-device evidence](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/3). Emulator, Robolectric, synthetic WAV, non-empty PCM, RMS and green CI do not satisfy it.
- [#38 remains owner-controlled](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/38): protected signing Environment, secrets and certificate fingerprint are not configured/verified by this work; public APK distribution remains blocked on #3 and owner authorization.
- [#121 is deferred](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/121) until a real prompt/tool/skill behavior change and an authorized non-paid before/after execution pair exist.
- Open dependency PRs #137 and #138 are separate maintenance work, not product features.
- [#143](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/143) tracks reproducible wrapper setup; [PR #147](https://github.com/mojtaba-arvin/android-sim-call-recorder/pull/147) is the implementation and exact-head acceptance record.
- [#144](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/144) tracks optional provider-neutral Remote Vault sync, not started.
- At this audit snapshot, branch inventory is `main`, retained `docs/product-direction-2026-12` (merged PR #146), the two Dependabot branches associated with PRs #137/#138, and `build/issue-143-gradle-wrapper` for the active P0 build-foundation implementation.

## Delivery roadmap

### A0 — Reproducible contributor baseline

- Add Gradle Wrapper with pinned version and checksum (#143).
- Keep CI and README commands aligned with the wrapper.
- Preserve exact JDK/Android SDK requirements and current required checks.

**Exit:** clean checkout builds and tests using `./gradlew`, with wrapper integrity checked in CI.

### A1 — Local-first SDK and app reliability

- Keep SDK/app module boundary stable and define the public Capture Provider extension/API compatibility contract in [#152](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/152).
- Verify atomic WAV finalization, metadata consistency, app-private storage, crash/process-death recovery, playback/export/delete and retention. The missing import/export workflows are tracked separately in [#150](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/150) and [#151](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues/151).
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
