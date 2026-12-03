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

The SDK contributes its Hilt bindings and merged Android manifest declarations for permissions, Room-backed persistence, Shizuku provider, telephony listeners, accessibility/notification listeners, and recording foreground service. The host app owns the Hilt application component and runtime permission UX.

## Public facade

Inject `SimCallRecorderSdk` from the host Hilt graph. For integration code that does not use field injection, the SDK publishes `SimCallRecorderSdkEntryPoint` from its library module; this is the supported Hilt entry point and avoids recreating an app-local entry point:

```kotlin
@AndroidEntryPoint
class RecorderHostActivity : ComponentActivity() {
    @Inject lateinit var recorderSdk: SimCallRecorderSdk
}
```

The facade exposes read-only StateFlow streams for recording status, automatic-monitoring state, audio-input diagnostics, Shizuku connection status, recent call-state events, recordings, and settings. It also provides suspend operations for querying SIM slots, observing/filtering recordings, deleting a recording, and updating settings.

```kotlin
val sdk = EntryPointAccessors.fromApplication(
    applicationContext,
    SimCallRecorderSdkEntryPoint::class.java,
).simCallRecorderSdk()
```

The sample app's instrumentation test exercises this public entry point against the real application Hilt graph.

```kotlin
lifecycleScope.launch {
    recorderSdk.recordedItems.collect { records ->
        // Render the current recording list.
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

Capture backends, Room entities/DAOs, repositories, services, platform adapters, and Hilt modules use Kotlin `internal` visibility. The public integration surface is the `SimCallRecorderSdk` facade and the public domain models/recording-mode enum. The SDK does not promise a specific cellular audio route: Shizuku `VOICE_CALL` depends on shell/root permission and OEM audio-HAL behavior, while Speakerphone + MIC is acoustic capture.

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


## External consumer smoke test

The `:sdk-consumer-smoke` application is a separate host-app module that consumes the generated Release AAR through a file dependency; it does not use `project(":callrecorder-sdk")` or import implementation packages. It compiles Hilt injection of `SimCallRecorderSdk`, public StateFlow/Flow streams, permission helpers, public recording modes, domain recording models, and service-intent factories. Android CI builds the AAR first and then assembles this consumer app.

This is an in-repository clean-consumer compile gate. A third-party application in a separately maintained repository remains a useful additional compatibility check.

## Consumer smoke acceptance boundary

Definition of Done: the independent host module must compile against the generated Release AAR, use only public SDK/domain packages, and pass Hilt annotation processing. This is a compile-time compatibility gate only; it must not start capture or be cited as evidence of physical SIM audio, two-way near-end/far-end intelligibility, or `PASS_TWO_WAY`.
