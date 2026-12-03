# Public Capture Provider API

The SDK exposes a provider-neutral extension point in
`com.mojtaba.simcallrecorder.sdk`. A host application implements
`CaptureProvider` and contributes it to the `CaptureProvider` Hilt set using
`@Binds @IntoSet` from a module installed in `SingletonComponent`.

## Contract

- Provider IDs are stable, lowercase identifiers and unique within the host process. The registry exposes the immutable registered descriptor for service capability selection.
- `inspect()` reports readiness, typed missing-permission categories and an explanation.
- Capabilities describe the kind of input a provider can attempt to capture. They do not
  establish that both cellular call directions are audible or that a device is compatible.
- Recording authorization is always required before `start()`. Providers may additionally require participant consent; there is no policy that silently disables recording authorization.
- `start(providerId, request)` resolves exactly the requested provider. It never falls back
  to a different provider if the provider is unavailable or throws.
- A session is stopped to finalize output or cancelled to discard it. Implementations must
  cooperate with coroutine cancellation and release all platform resources on either path.
- Output is exposed as a stream and typed audio format, never as an absolute filesystem path.
  The low-level registry API leaves destination/finalization to its caller. The recommended
  SimCallRecorderSdk.createStartProviderRecordingIntent path routes the session through the
  SDK-owned foreground service, which bounds the declared stream length, writes and verifies a
  private WAV, persists Room metadata, and reconciles process death.
- Provider failures should use `CaptureProviderException` with a stable error code and an
  accurate recoverability flag. Do not convert permission denial or cancellation into success.

## Third-party registration

A provider implementation lives in the host app or a separate provider artifact. It imports
only the public SDK package and Hilt APIs; it must not import SDK `data`, `domain`, `di`,
`recording`, or Shizuku implementation packages.

See `sdk-consumer-smoke` for a compile-time example. Its fake provider is not a real recorder
and is not evidence of physical capture compatibility.

## Shizuku and the core artifact

The provider contract itself has no Shizuku types. However, the current SDK AAR still contains
Shizuku implementation references, dependencies and manifest integration. The disabled
`enableShizukuCallCapture=false` flag prevents selection but does not remove those runtime
dependencies. A core-only artifact with a separate optional Shizuku provider artifact remains
an explicit release blocker tracked by Issue #167; this document does not claim that separation
is already complete.

## Legacy facade boundary

The older sample-app facade still contains deprecated methods returning `CallRecord`, call-state,
SIM-slot and Shizuku-specific values. These are legacy app integration APIs, not part of the new
provider extension contract, and are explicitly marked deprecated. The next facade revision must
replace them with typed, privacy-safe recording handles and optional integration modules before
1.0.0. The current core AAR still has Shizuku implementation references; deprecation does not
remove those runtime dependencies.

## Versioning

The reviewed provider API contract is recorded in `api/callrecorder-sdk-public-api.txt`.
The Kotlin Gradle plugin's built-in ABI validation is configured in the Android SDK module with
an allowlist for the SDK package. CI runs `updateKotlinAbi` as a bootstrap step; the generated
ABI dump must be committed and CI must switch to `checkKotlinAbi` before this criterion is complete. Public facade DTOs still need review for
stable typed contracts and privacy-safe handles.

## SDK-owned provider recording lifecycle

The supported integrated path is createStartProviderRecordingIntent(providerId, request), followed by the SDK's createStopRecordingIntent() or createCancelProviderRecordingIntent(). The start action must be launched from a visible user interaction using ContextCompat.startForegroundService. The service inserts an app-private recording row, persists only after exact-length PCM16 streaming and WAV/SHA-256 verification, and recovers a promoted WAV after process death. Provider records are explicitly labelled EXTERNAL_PROVIDER and do not invent a SIM slot or phone number. Start, stop and cancel are bounded by 15, 30 and 5 second timeouts respectively. Provider implementations must cooperate with cancellation and release resources.
