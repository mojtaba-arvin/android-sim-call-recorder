# SDK integration

The reusable recording engine is the `:callrecorder-sdk` Android Library module. The `:app` module is the sample consumer, Compose UI, playback host, and diagnostics application.

## Requirements

- JDK 21 and Android SDK Platform 37.2 (compile SDK minor API level 2)
- minSdk 24 (experimental software compatibility floor; validate on target OEM devices)
- Hilt in the host app and an `@HiltAndroidApp` Application

## Gradle

```kotlin
dependencies {
    implementation(project(":callrecorder-sdk"))
}
```

The core SDK contributes its Hilt bindings and merged Android manifest declarations for recording permissions, Room-backed persistence, telephony listeners, accessibility/notification listeners, and the recording foreground service. The core artifact does not resolve Shizuku runtime dependencies or declare the Shizuku provider component. The host app owns the Hilt application component and runtime permission UX.

## Optional Shizuku artifact

Shizuku is an opt-in integration. A core-only consumer needs only `:callrecorder-sdk` and resolves no
Shizuku runtime artifacts or rikka.shizuku.ShizukuProvider manifest component. Add the separate
artifact only when the host product explicitly offers Shizuku capture:

```kotlin
dependencies {
    implementation(project(":callrecorder-sdk"))
    implementation(project(":callrecorder-sdk-shizuku"))
}
```

The optional artifact owns the Shizuku API/provider dependencies, UserService AIDL and implementation,
shell-attribution boundary, provider manifest declaration, and Hilt registrations. It contributes
the Shizuku implementation to the provider-neutral privileged transport contract and registers
com.mojtaba.simcallrecorder.shizuku through the public CaptureProvider SPI.

Inject ShizukuProviderControl from
com.mojtaba.simcallrecorder.sdk.shizuku for explicit connection and permission UX:

```kotlin
@AndroidEntryPoint
class RecorderHostActivity : ComponentActivity() {
    @Inject lateinit var shizukuControl: ShizukuProviderControl
}
```

Call refreshConnectionStatus() when the screen resumes and
connectOrRequestPermission() only from a visible, user-initiated action. Inspect registered
providers with recorderSdk.inspectCaptureProviders(). The Shizuku provider reports unavailable
until the Shizuku server, explicit authorization, accepted shell/root UID, and privileged audio
attribution are all ready. A missing optional artifact or failed authorization is fail-closed; it
never silently changes the selected source to microphone capture.

The `:sdk-consumer-smoke` module consumes only the core Release AAR and is the isolation gate.
The separate `:sdk-consumer-smoke-shizuku` module consumes both Release AARs and compiles the
optional provider-control and registry surface. Neither smoke app starts capture or proves device
audio behavior.

## Public facade

See the [SDK API and ABI compatibility policy](SDK_API_COMPATIBILITY.md), [public API inventory](SDK_PUBLIC_API_INVENTORY.md), and [migration guide](SDK_PUBLIC_API_MIGRATION.md) for the exported contracts, privacy boundary, and baseline update procedure.

Inject `SimCallRecorderSdk` from the host Hilt graph. For integration code that does not use field injection, the SDK publishes `SimCallRecorderSdkEntryPoint` from its library module; this is the supported Hilt entry point and avoids recreating an app-local entry point:

```kotlin
@AndroidEntryPoint
class RecorderHostActivity : ComponentActivity() {
    @Inject lateinit var recorderSdk: SimCallRecorderSdk
}
```

The facade exposes SDK-owned recording-mode, recording-status and audio-source values; privacy-safe recording summaries; typed recorder settings; SIM-slot-free call events; permission helpers; and service-intent factories. Shizuku connection and authorization controls are provided only by `ShizukuProviderControl` from the optional artifact; the core facade does not expose Shizuku-specific control methods. Legacy SIM-slot and app-domain DTO methods are not part of the supported public contract. Use opaque call handles, SDK-owned recording summaries/settings, and the explicit migration guide; no compatibility adapters are promised before 1.0.

```kotlin
val sdk = EntryPointAccessors.fromApplication(
    applicationContext,
    SimCallRecorderSdkEntryPoint::class.java,
).simCallRecorderSdk()

val settings: StateFlow<SdkRecorderSettings> = sdk.sdkSettings
lifecycleScope.launch {
    sdk.updateRecordingMode(SdkRecordingMode.PRIVILEGED_CALL_AUDIO)
}
```

The sample app's instrumentation test exercises this public entry point against the real application Hilt graph.

```kotlin
lifecycleScope.launch {
    recorderSdk.observeLibraryRecordings(SdkRecordingFilter()).collect { records ->
        records.forEach { record ->
            when (record.status) {
                SdkRecordingStatus.COMPLETED, SdkRecordingStatus.RECOVERED -> {
                    // Render a privacy-safe summary. No phone number, SIM slot or private path is exposed.
                }
                else -> Unit
            }
        }
    }
}

// Playback/export: open only a finalized, digest-verified stream. The caller owns and closes it.
lifecycleScope.launch(Dispatchers.IO) {
    val record = recorderSdk.recordingSummaries.value.firstOrNull() ?: return@launch
    recorderSdk.openRecording(record.handle)?.use { verifiedWav ->
        // Stream the verified WAV to the host's player/cache/export destination.
    }
}
```

Use `createArmAutomaticRecordingIntent` only after the host UI has obtained the required Android permissions and explicit participant-consent confirmation. Start the returned intent with `ContextCompat.startForegroundService`. Use `createStopRecordingIntent` for the visible Stop action.

### External provider recording lifecycle

Register a CaptureProvider through the public Hilt multibinding and inspect it with
inspectCaptureProviders(). For production recording, use the SDK-owned foreground-service
path rather than directly owning a provider session:

```kotlin
val request = CaptureRequest(
    audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1),
    authorization = CaptureAuthorization(
        recordingAuthorizationConfirmed = true,
        participantConsentConfirmed = true,
    ),
)
val startIntent = recorderSdk.createStartProviderRecordingIntent("com.example.capture", request)
ContextCompat.startForegroundService(this, startIntent)

// User-visible Stop action: stop the provider and finalize a verified WAV in the SDK library.
startService(recorderSdk.createStopRecordingIntent())

// Explicit Cancel action: cancel provider resources and discard the uncommitted recording.
startService(recorderSdk.createCancelProviderRecordingIntent())
```

Launch the start intent from a visible, user-initiated host interaction and retain the persistent
foreground notification while capture is active. The SDK starts only the named provider, applies
provider-specific participant-consent policy in addition to mandatory recording authorization,
and never falls back to another source. Provider start/stop/cancel operations have bounded
15/30/5-second timeouts.

The SDK owns the recording path, WAV header, exact declared-byte-count check, SHA-256 sidecar,
Room row, and process-death recovery. Providers return a PCM16 stream, not a path. External-provider
records are labelled as such and use no SIM slot or phone-number metadata. A completed/recovered
record is visible only after WAV structure and digest verification. Direct
captureProviderRegistry.start() remains a low-level SPI for consumers that deliberately own
their own storage/finalization; it does not create an SDK library record.

Capture backends, Room entities/DAOs, repositories, services, platform adapters, and Hilt modules use Kotlin `internal` visibility. The supported integration surface is the `SimCallRecorderSdk` facade and SDK-owned provider-neutral recording/summary types. Deprecated app-domain methods remain a tracked pre-1.0 migration surface and are excluded from new consumer examples. The SDK does not promise a specific cellular audio route: Shizuku `VOICE_CALL` depends on shell/root permission and OEM audio-HAL behavior, while Speakerphone + MIC is acoustic capture.

## Validation

A green Robolectric/emulator run does not prove two-way cellular audio. Validate both participant voices in a real call on each target OEM, Android build, and carrier combination.

## Recording data protection and backup

The SDK writes WAV files under the host app's private `files/recordings/` directory and stores recording metadata in `databases/recordings.db`. The sample app disables Android backup and excludes app files, databases, and shared preferences from cloud backup and device transfer.

A host application integrating this SDK must make an explicit backup decision. For call recordings, the recommended default is to disable backup (`android:allowBackup="false"`) unless the product has a separately reviewed, consented export/backup design. If the host app enables backup for other data, its full-backup and Android 12+ data-extraction rules must explicitly exclude at least:

- `domain="file" path="recordings/"`
- `domain="database" path="recordings.db"` (and any associated Room/WAL/SHM files, preferably by excluding the database domain or the complete recordings database directory)
- `domain="sharedpref" path="secure_recording_state.xml"`

Apply exclusions to both cloud backup and device-to-device transfer. Verify the merged host-app manifest and backup rules; a library cannot unilaterally set the host application's `allowBackup` policy. Do not treat app-private storage as automatically excluded from backup.

The SDK stores no phone number or SIM subscription identifier in new recording rows. Host applications must not export WAV files, call metadata, consent state, or diagnostic logs to analytics/crash reporting without a separate privacy review and explicit user authorization.


For public API compatibility and release-tag semantics, see [SDK API and versioning policy](SDK_API_VERSIONING.md).


## Call-associated and manual recording intents

For call-associated capture, collect `observeCallEvents()` and pass the event's opaque handle while it is still OFFHOOK. SIM-slot indexes are never accepted by the public facade. Manual acoustic microphone capture may omit a call handle; privileged call-audio modes reject a missing or expired handle. The SDK exposes only typed `SdkRecordingServiceState` values; notification text and raw service diagnostics remain private.

A terminal `SdkRecordingServiceState.ERROR` caused by permission denial or foreground-service startup failure remains observable after the service self-stops. The state is replaced by the next service start, so hosts can collect `recordingStatus` immediately after dispatching a start intent without losing a fast failure.

## External consumer smoke test

The `:sdk-consumer-smoke` application is a separate host-app module that consumes the generated Release AAR through a file dependency; it does not use `project(":callrecorder-sdk")` or import implementation packages. It compiles Hilt injection of `SimCallRecorderSdk`, SDK-owned StateFlow/Flow streams, permission helpers, typed recording modes/status/audio sources, opaque recording handles, verified stream access, and service-intent factories without importing legacy domain recording models. Android CI builds the AAR first and then assembles this consumer app.

This is an in-repository clean-consumer compile gate. A third-party application in a separately maintained repository remains a useful additional compatibility check.

## Consumer smoke acceptance boundary

Definition of Done: the independent host module must compile against the generated Release AAR, use only public SDK/domain packages, and pass Hilt annotation processing. This is a compile-time compatibility gate only; it must not start capture or be cited as evidence of physical SIM audio, two-way near-end/far-end intelligibility, or `PASS_TWO_WAY`.


## Downloaded AAR release assets

A versioned SDK GitHub Release contains both `callrecorder-sdk-VERSION.aar` and the optional `callrecorder-sdk-shizuku-VERSION.aar`, plus `SDK-ARTIFACTS.json` and `SHA256SUMS.txt`. Download all four assets from the same release and verify them before use:

```sh
sha256sum --check SHA256SUMS.txt
```

The metadata file binds the two AARs to one source commit and records the tested toolchain, minSdk and transitive runtime dependencies. For a core-only app, consume only the core AAR and its listed dependencies. For a host that explicitly offers Shizuku, add the second AAR and the Shizuku dependencies listed in the metadata. The metadata is not a Maven POM and no Maven coordinates are published. Use the independent consumer fixture documented in [SDK_EXTERNAL_CONSUMER.md](SDK_EXTERNAL_CONSUMER.md) to validate binary integration and manifest isolation.


## Independent binary consumer validation

The separate Gradle fixture in [SDK_EXTERNAL_CONSUMER.md](SDK_EXTERNAL_CONSUMER.md) consumes the exact core and optional Shizuku AAR files assembled by CI, not project dependencies. It verifies checksums, dependency graphs, dependency conflict selection, merged manifest isolation, minimum SDK and duplicate classes. This fixture is also run from the SDK release workflow against the AARs prepared for publication.
