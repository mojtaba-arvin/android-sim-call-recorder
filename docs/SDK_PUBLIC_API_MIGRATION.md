# SDK public API migration guide

The SDK is pre-1.0 and the old app-domain facade was not a stable third-party contract. New consumers
must use SDK-owned types. No compatibility adapters are promised before 1.0.

| Former app-domain surface | Supported SDK contract | Migration note |
|---|---|---|
| `CallRecord` | `SdkRecordingSummary` | Read sanitized metadata and use its opaque `handle` for operations. |
| `CallRecordFilter` | `SdkRecordingFilter` | Filter by time range and text only; SIM-slot filtering is intentionally not public. |
| `CallStateEvent` | `SdkCallEvent` | Events carry a state, observation time and opaque `SdkCallHandle`. |
| `simSlotIndex` / `SimSlot` | `SdkCallHandle` | Never pass or persist a SIM-slot index in host code. Handles are process-local and expire when the call ends. |
| `RecorderSettings` | `SdkRecorderSettings` | Use the SDK-owned typed settings stream and update methods. |
| `RecordingMode` | `SdkRecordingMode` | Use the SDK enum; a selected mode is not evidence of two-way audio. |
| `RecordingTrigger` | `SdkRecordingTrigger` | Use the SDK enum. |
| `observeRecordings(CallRecordFilter)` | `observeLibraryRecordings(SdkRecordingFilter)` | The stream emits SDK-owned summaries. |
| `observeCallStateEvents()` | `observeCallEvents()` | The event stream emits opaque call handles, not slot identifiers. |
| Numeric recording IDs | `SdkRecordingHandle` | Pass the handle to open/delete operations; paths and database IDs stay private. |
| Core Shizuku connection/control members | `ShizukuProviderControl` from `:callrecorder-sdk-shizuku` | Add the optional artifact explicitly; core-only apps do not resolve Shizuku. |
| Raw service status strings | `SdkRecordingServiceState` | Consume typed states; raw notification text and diagnostics remain internal. |

For call-associated capture, pass the active event's `callHandle` to the SDK intent factory. Manual
`SPEAKERPHONE_MIC` capture may omit the handle; privileged call-audio modes require a valid active
handle. See [SDK integration](SDK_INTEGRATION.md) and the [public API inventory](SDK_PUBLIC_API_INVENTORY.md).
