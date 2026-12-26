# SIM Call Recorder

**Release status:** SDK AAR `0.1.0-beta.1` is publicly available as a GitHub prerelease ([SDK Release](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1)); the latest standalone debug/test APK is `0.1.0-beta.4` (versionCode 6), publicly available as a debug-signed test prerelease ([APK Release](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6)). No production-signed APK or Maven publication is available. The local-first software foundation is integrated; physical-device Near-end/Far-end evidence is optional post-completion work and is not a software-completion gate. No independent reviewer is required by the repository's current maintainer policy.

A native Android (Kotlin) project investigating reliable SIM-call recording on real devices.

> **Current status:** native diagnostics, a Shizuku `VOICE_CALL` backend with shell-attribution readiness checks, and a user-armed automatic best-eligible strategy selector. It selects Shizuku when its live helper is ready, otherwise Speakerphone + MIC when microphone permission is available. Neither path is proof of two-way call audio; OEM/modem behavior must be validated.

## Product architecture and deliverables

The three product deliverables—reusable SDK, native host/debug app, and Ghif profile-driven build—have separate ownership, artifacts and acceptance boundaries. See the [Android deliverables architecture decision](docs/architecture/ANDROID_DELIVERABLES.md) and its [implementation backlog](https://github.com/mojtaba-arvin/android-sim-call-recorder/issues?q=is%3Aissue+is%3Aopen).

## Project goals

- Native Kotlin implementation; no cross-platform runtime. Accessibility-priority microphone capture is an isolated, optional experiment and is not a general digital call-audio API.
- Android app and Shizuku UserService software compatibility floor: API 24 (Android 7.0), covered by the repository's API 24 software CI lane. This does not imply cellular audio compatibility on API 24 devices. Starting Shizuku through on-device Wireless Debugging requires Android 11+; Android 8–10 requires root or computer-based ADB setup.
- Explicit separation between call-state detection, audio-capture capability, recording lifecycle, persistence, and UI.
- App-private WAV storage and local metadata; no broad storage permission.
- Transparent user controls and explicit recording disclosure.

## Technology

| Area | Choice |
|---|---|
| Language / UI | Kotlin, Jetpack Compose, Material 3 |
| Architecture | Multi-module: reusable `:callrecorder-sdk` engine + `:app` sample/diagnostics host |
| Async | Coroutines and Flow |
| Dependency injection | Hilt |
| Metadata | Room / SQLite |
| Build | Gradle Kotlin DSL, version catalog |
| Optional privileged helper | MIT-licensed Shizuku API 13.1.5 in `:callrecorder-sdk-shizuku`; not resolved by the core SDK |
| Playback | AndroidX Media3 ExoPlayer |
| Settings | Preferences DataStore |
| Tests | JUnit, Robolectric, and app-side SDK integration tests |
| CI | GitHub Actions: unit tests, Robolectric, lint, debug APK |

## Beta installation

See [the beta installation and capture guide](docs/INSTALLING_BETA.md) for sideload steps, Shizuku setup, fallback behavior, and device validation. For the current backend/API/route evidence level, see the [capture compatibility and support matrix](docs/COMPATIBILITY_MATRIX.md).

## SDK module and integration

The recording engine is extracted into `:callrecorder-sdk`; `:app` consumes it with `implementation(project(":callrecorder-sdk"))`. The core SDK has no Shizuku runtime dependency or Shizuku manifest provider. The app opts into `:callrecorder-sdk-shizuku` separately for the Shizuku UserService, provider, and connection controls. The core owns capture strategies, telephony listeners, foreground services, Room persistence, and storage repositories. The app owns Compose screens, playback, permission UX, and diagnostics presentation. See [the SDK integration guide](docs/SDK_INTEGRATION.md), [independent downloaded-AAR consumer fixture](docs/SDK_EXTERNAL_CONSUMER.md), [public API inventory](docs/SDK_PUBLIC_API_INVENTORY.md), and [API migration guide](docs/SDK_PUBLIC_API_MIGRATION.md) for Hilt setup, the `SimCallRecorderSdk` facade, and the supported core/optional contracts.

### Downloadable releases

The SDK AAR release workflow is manually dispatched from `main`, requires an immutable `sdk-v<semver>` tag reachable from `main`, and publishes only when `confirm_publish=true`. The first public prerelease, [`sdk-v0.1.0-beta.1`](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/sdk-v0.1.0-beta.1), was published on 2026-12-22 from tag target `fe9d61d2ec09180180220420f8def049c49d72b6`; successful workflow run [#51176660951](https://github.com/mojtaba-arvin/android-sim-call-recorder/actions/runs/51176660951) built and published the Core AAR and optional Shizuku AAR, `SDK-ARTIFACTS.json`, `release-manifest.json`, and `SHA256SUMS.txt`. The release is a prerelease, not a Maven publication, and does not include an app APK. The standalone app has a separate public debug/test release channel with version markers and changelog (`app-debug/VERSION`, `app-debug/VERSION_CODE`, and `app-debug/CHANGELOG.md`). The initial standalone prerelease was `0.1.0-beta.3` (versionCode 5); the latest public release is [`0.1.0-beta.4` (versionCode 6)](https://github.com/mojtaba-arvin/android-sim-call-recorder/releases/tag/app-debug-v0.1.0-beta.4-code.6), published from an immutable source tag with the exact APK, provenance, release manifest, release notes and SHA-256 checksums. It is debug-signed, explicitly DEBUG / TEST — NOT FOR PRODUCTION, and makes no cellular/two-way compatibility claim. Production signing remains a separate owner-controlled path: the fail-closed workflow requires the protected `android-production-signing` Environment, keystore secrets and independently verified certificate fingerprint, and does not publish an APK by itself. Physical-device compatibility evidence is optional post-completion work and does not gate software completion.

## Build

Requirements: JDK 21, Android SDK Platform 37.2, and Build Tools 37.0.0. A system-wide Gradle installation is **not** required; use the checked-in Gradle Wrapper.

```bash
./gradlew --no-daemon :callrecorder-sdk:testDebugUnitTest :app:testStandaloneDebugUnitTest :callrecorder-sdk:lintDebug :app:lintStandaloneDebug :callrecorder-sdk:assembleRelease :app:assembleStandaloneDebug :sdk-consumer-smoke:assembleDebug
```

See [Building from a clean checkout](docs/BUILDING.md) for Windows commands, wrapper integrity, SDK setup, and troubleshooting. The Ghif distribution flavor requires owner-approved application identity, palette, and launcher assets; see the [distribution variant build inputs](docs/BUILDING.md#distribution-variants-and-ghif-branding). The Wrapper pins Gradle 9.9.4 and verifies the official distribution SHA-256. GitHub Actions uses wrapper mode and validates the checked-in Wrapper JAR before executing builds. The CI pipeline runs SDK/app unit tests, lint, SDK AAR and debug APK assembly, the independent SDK consumer compile check, and Compose UI instrumentation on Android emulators.

## Call-audio capture

The standard third-party app process does not have public-SDK access to cellular uplink/downlink. `VOICE_CALL`, `VOICE_UPLINK`, and `VOICE_DOWNLINK` require protected call-audio permissions: `CALL_AUDIO_INTERCEPTION` on current Android or the legacy `CAPTURE_AUDIO_OUTPUT` fallback, reserved for privileged/system components. During an active voice call, Android's input-sharing rules prioritize the call; a normal app cannot assume `MIC` or `VOICE_COMMUNICATION` receives call audio.

The application exposes multiple strategies through a common `CallCaptureStrategy` contract:

- **Standard app-UID digital capture:** fails closed; it does not claim access to cellular uplink/downlink. The product-level Standard acoustic mode is the separate `Speakerphone + MIC` strategy and now supports explicit foreground arming with automatic OFFHOOK start and same-SIM IDLE finalization.
- **Shizuku VOICE_CALL:** privileged full-duplex candidate; the automatic arm flow selects it when the live UserService, shell UID and attribution are ready.
- **Accessibility-priority VOICE_RECOGNITION:** optional microphone/acoustic experiment; not digital downlink and not for Google Play distribution as a call-recording feature.
- **Platform VOICE_RECOGNITION:** generic microphone experiment, not a vendor-specific OEM API.
- **Speakerphone + MIC:** explicit acoustic capture mode with route and echo limitations; may be armed for automatic OFFHOOK recording with a persistent notification.

The Shizuku backend works as follows:

- The user must run Shizuku/Sui and explicitly authorize the app.
- The capture helper runs as shell UID 2000 or root UID 0, establishes shell audio attribution, clears the incoming Binder caller identity, and opens `AudioRecord(VOICE_CALL)`.
- It prefers 48 kHz PCM16 stereo, then falls back to mono (still VOICE_CALL only; one-sided UPLINK/DOWNLINK are rejected).
- PCM is written as a WAV file in the app-private `files/recordings` directory.
- A foreground notification remains visible and includes a Stop action.
- Empty streams are rejected; all-zero recordings are labelled silent.
- No MIC fallback or one-sided UPLINK/DOWNLINK fallback is used in the Shizuku path.

This is a device-dependent privileged capture path, not a guarantee of two-sided audio on every model/carrier. CallVault and ShizuCallRecorder were reviewed as open-source references, but their GPL code was not copied. This project remains MIT-licensed. The Shizuku API itself is MIT-licensed.

To use privileged automatic capture, install/start Shizuku/Sui separately, tap **Connect / authorize Shizuku**, and grant the request. In the standalone debug app, use the home-screen **Automatic recording** switch; advanced Shizuku connection and authorization remain in **More → Diagnostics**. If Shizuku's UserService and shell audio attribution are ready, the service fixes the session to privileged `VOICE_CALL`; otherwise it chooses Speakerphone + MIC if `RECORD_AUDIO` is granted. A Shizuku failure never downgrades to microphone capture. The chosen mode stays fixed until disarmed. On non-root phones, starting Shizuku uses Wireless Debugging on Android 11+; Android 10 and below require a computer running USB ADB. Rooted devices can start Sui directly. The capture API itself is eligible on API 24+ once the helper is already running and authorized. Re-arm after reboot or force-stop.

Read the detailed research and safety constraints:

- [Android call-audio constraints and implementation decision](docs/ANDROID_CALL_AUDIO_CONSTRAINTS.md)
- [Architecture and module boundaries](docs/ARCHITECTURE.md)
- [Device validation matrix](docs/DEVICE_TEST_MATRIX.md)
- [Capture compatibility matrix and strategy-selection policy](docs/COMPATIBILITY_MATRIX.md)
- [Consent-gated automatic recording lifecycle](docs/AUTO_RECORDING_LIFECYCLE.md)
- [OEM integration research and vendor API decision](docs/OEM_INTEGRATION_RESEARCH.md)
- [Embedded ADB shell capture research](docs/EMBEDDED_ADB_CAPTURE_RESEARCH.md)

## Application screens

- **Standalone debug app:** one home screen with one automatic-recording switch and a newest-first list of call recordings. Each row exposes only Play and Delete; diagnostics, settings, and imported audio are secondary tools under **More**. Search and advanced list filters remain available in non-debug experiences.
- **Imported audio:** explicit Storage Access Framework import for validated PCM WAV files, private offline copies, SHA-256 verification, playback and delete. Imported files are not call recordings; see [local imported-audio library](docs/LOCAL_AUDIO_LIBRARY.md).
- **Player:** Media3 ExoPlayer with play/pause, seek/progress controls; only completed readable private WAVs are playable.
- **Settings and Diagnostics:** capture strategy, Shizuku status, microphone permission, storage quota, SIM state, and audio-route troubleshooting. In the standalone debug app these are under **More**; other variants retain their dedicated navigation. Two-way audio performance remains unverified.
- **Diagnostics:** the SIM-state, audio-route, and Shizuku connection panel remains available as a dedicated tab.

## First-run automatic recording setup

1. Open the standalone debug app. The home screen contains one **Automatic recording** switch and the recordings list.
2. On first use, acknowledge the consent shown for the selected capture method. The app keeps Speakerphone and Shizuku consent separate.
3. Turn on **Automatic recording**. Android permission prompts appear only after this explicit action and only when required. Once enabled, the service monitors supported calls and starts/stops capture through the existing safe lifecycle.
4. The switch shows whether monitoring is armed; a separate status indicates when a recording is active. A device-dependent capture method is not a guarantee of intelligible two-way audio. Speakerphone + microphone is acoustic and may miss or distort the other participant; Shizuku privileged call audio depends on device/build support.
5. Completed recordings appear below. Tap **Play** to listen or **Delete** to remove a recording after confirmation. Diagnostics and settings remain under **More** for troubleshooting.

## Diagnostics implementation

- Subscription-aware call-state observation using `TelephonyCallback` on API 31+ and `PhoneStateListener` on API 28–30.
- Device diagnostics screen showing device/build information, visible SIM slots, per-SIM call-state events, Android-reported audio input/output endpoints, and live `AudioRecordingCallback` source/silencing diagnostics on API 29+.
- AudioManager communication-route reporting on API 31+.
- Robolectric tests for modern/legacy call-state delivery, multi-SIM slot association, permission enforcement, audio route inventory, and communication-route selection.
- Recording-service controller tests for shell/root UID gating, duplicate starts, stop/restart, initialization failure/retry, concurrent OFFHOOK races, and deterministic teardown ownership. Fault-injection tests verify failed WAV replacement preserves both the last valid media and its SHA-256 sidecar.
- WAV file tests for RIFF header/PCM metadata consistency, arbitrary input chunk boundaries, digest sidecars, empty/partial-stream rejection, interrupted reads, failed replacement preservation, and cleanup of temporary artifacts.

The diagnostics screen does not read phone numbers, ICCIDs, or call-log data, and does not persist subscription identifiers. The recordings UI supports text, SIM-slot, and date filtering with newest/oldest sorting. WAV playback uses Media3 ExoPlayer and is released with the player screen lifecycle. Settings persist the backend choice and storage quota; the recording service prunes oldest completed private files only after a successful finalization. Recording requires a visible participant-consent acknowledgement, starts only on a SIM slot currently reporting OFFHOOK, and is stopped by the recording service when that slot returns to IDLE. Recording files remain in app-private storage and are not uploaded. The current metadata model keeps phone number nullable; it does not request READ_CALL_LOG because the public telephony callbacks do not consistently expose a number across supported API levels.

## Limits of automated testing

Robolectric can verify framework callback wiring, state transitions, service policy, and PCM/WAV file logic. It cannot emulate the cellular modem, carrier VoLTE path, OEM audio HAL, or prove that both call participants are audible. A green CI run is not a device-compatibility claim.

## Privacy and legal use

- No READ_CALL_LOG, contacts, broad storage, or overlay permission is requested. The optional Accessibility experiment requires explicit enablement in Android Settings and is not suitable for a Google Play call-recording release.
- No microphone permission prompt is needed for the privileged Shizuku UserService path. The explicitly selected microphone/acoustic strategies do capture microphone input and require RECORD_AUDIO.
- Recording currently starts from a visible user action and shows an ongoing foreground notification with Stop. The accepted target is consent-gated automatic best-eligible capture on OFFHOOK; see [the automatic lifecycle design](docs/AUTO_RECORDING_LIFECYCLE.md).
- A Shizuku authorization is an additional privilege grant and must be understood by the user.
- A permission grant is not consent from every call participant. The user must comply with applicable local law and obtain all required consent.


## Current product direction (2026-12)

The local-first product boundary, current delivery sequence, SDK provider architecture, optional post-completion device feedback, release safeguards and deferred provider-neutral Remote Vault track are documented in [Android product direction and delivery plan](docs/PRODUCT_DIRECTION_2026-12.md). The app and SDK remain independent of Ghif and must work without a network or account. The current hosting/provider audit is documented in [Iranian hosting and service provider compatibility](docs/IRANIAN_PROVIDER_COMPATIBILITY.md). GitHub Issues and PRs remain the source of truth for live task status.
