# SDK public API inventory

This inventory is checked against the generated Release ABI files by
`scripts/verify_sdk_public_api.py`. If a public type is added or removed, update this document in
the same PR as the ABI baseline.

## Core artifact: `:callrecorder-sdk`

| Exported type | Owning contract | Privacy / exposure classification |
|---|---|---|
| `SimCallRecorderSdk` | Host-facing SDK facade | Typed state, operations and intent factories; no app-domain DTOs or SIM-slot identifiers. |
| `SimCallRecorderSdkEntryPoint` | Host Hilt integration | Dependency entry point only; no user or device data. |
| `SdkCallEvent` | Telephony event contract | State, observation time and opaque handle only; no phone number or slot index. |
| `SdkCallHandle` | Call capability | Opaque, process-local capability; invalidated when the call leaves OFFHOOK or observation ends. |
| `SdkCallState` | Call state | Closed enum; no telephony payload. |
| `SdkRecordingFilter` | Library query | Time range and text query only; no SIM-slot filter. |
| `SdkRecordingHandle` | Recording capability | Opaque row capability; does not expose a database ID or filesystem path. |
| `SdkRecordingSummary` | Recording metadata | Sanitized metadata, byte count, digest and audio metrics; no number, subscription ID or absolute path. |
| `SdkRecordingMode` | Capture selection | Closed mode enum; not a claim of physical two-way audio. |
| `SdkRecordingStatus` | Library lifecycle | Closed status enum. |
| `SdkRecordingServiceState` | Foreground-service state | Closed enum; raw notification/service strings remain private. |
| `SdkRecordingTrigger` | Recording trigger | Closed trigger enum. |
| `SdkRecorderSettings` | Recorder configuration | SDK-owned typed settings; no app-domain settings DTO. |
| `SdkAudioSource` | Recording source | Closed source enum. |
| `SdkAudioInputStatus` | Audio diagnostics | Sanitized status only; no raw AudioRecord/device objects. |
| `SdkPermissionPurpose` | Permission helper | Closed permission-purpose enum. |
| `CaptureProvider` | Provider SPI | Provider-neutral registration, readiness and capture contract. |
| `CaptureProviderRegistry` | Provider registry | Provider discovery and lifecycle; no Shizuku implementation types. |
| `CaptureProviderDescriptor` | Provider descriptor | Extension ID, display label and declared capabilities; not a device identifier. |
| `CaptureProviderStatus` | Provider readiness | Sanitized availability, missing permission and explanation state; no raw provider payloads. |
| `CaptureProviderAvailability` | Provider readiness | Closed availability enum. |
| `CaptureProviderErrorCode` | Provider failure | Closed error-code enum; messages must be sanitized. |
| `CaptureProviderException` | Provider failure | Typed failure; exception text must not contain credentials or personal identifiers. |
| `CaptureRequest` | Provider request | Audio format and explicit authorization/consent booleans; no user/device identity. |
| `CaptureAuthorization` | Consent contract | Explicit recording and participant-consent flags. |
| `CaptureAudioFormat` | Audio contract | Sample rate and channel count only. |
| `CaptureAudioEncoding` | Audio contract | Closed encoding enum. |
| `CaptureCapability` | Capability declaration | Closed capability enum; not proof of OEM support. |
| `CaptureConsentPolicy` | Consent contract | Closed policy enum. |
| `CapturePermission` | Permission contract | Closed permission enum. |
| `CaptureSession` | Provider lifecycle | Start/stop/cancel session contract; no provider-owned path is returned. |
| `CaptureOutput` | Provider output | PCM stream and declared format/count; host validates and persists. |
| `CloseableCaptureOutput` | Provider output | Closeable PCM stream wrapper. |
| `CaptureStrategyOption` | Strategy selection | Sanitized strategy/capability explanation; no raw device-route objects. |
| `CaptureStrategySnapshot` | Strategy diagnostics | Snapshot of available strategies and permissions; no SIM identifiers. |
| `PrivilegedCaptureTransport` | Privileged provider bridge | Provider-neutral process/audio transport SPI; implementation belongs to an optional provider, not the host facade. |

## Optional artifact: `:callrecorder-sdk-shizuku`

| Exported type | Owning contract | Privacy / exposure classification |
|---|---|---|
| `ShizukuProviderControl` | Optional Shizuku UX | Connection/authorization controls and transient authorized host UID; available only when the optional artifact is added. No Shizuku implementation class is exported through core. |

## Explicitly excluded from the core ABI

The following remain implementation or app-domain details and must not appear in the core ABI:
`CallRecord`, `CallRecordFilter`, `CallStateEvent`, `SimSlot`, `AudioRoute`,
`RecorderSettings`, phone numbers, subscription identifiers, SIM-slot indexes, absolute file paths,
Room entities/DAOs, Android service classes, Hilt bindings, Shizuku classes and raw provider payloads.

A green ABI check proves only the exported binary surface. It does not prove physical cellular audio
capture, two-way intelligibility, OEM support or participant consent.
