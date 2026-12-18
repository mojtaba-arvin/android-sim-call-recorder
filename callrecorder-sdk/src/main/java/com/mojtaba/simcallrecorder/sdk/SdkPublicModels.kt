package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import com.mojtaba.simcallrecorder.domain.model.RecorderSettings
import com.mojtaba.simcallrecorder.domain.model.RecordingTrigger

/**
 * Filter for the privacy-safe recording library API.
 *
 * It intentionally has no SIM-slot, phone-number, filesystem-path, or subscriber identifier.
 */
data class SdkRecordingFilter(
    val fromEpochMillis: Long? = null,
    val toEpochMillisExclusive: Long? = null,
    val query: String = "",
) {
    init {
        require(fromEpochMillis == null || fromEpochMillis >= 0) { "Start time must not be negative." }
        require(toEpochMillisExclusive == null || toEpochMillisExclusive >= 0) { "End time must not be negative." }
        require(
            fromEpochMillis == null || toEpochMillisExclusive == null ||
                toEpochMillisExclusive > fromEpochMillis,
        ) { "End time must be after start time." }
    }
}

/**
 * Opaque SDK-owned reference to a locally stored recording.
 *
 * The backing database identifier is never exposed through this public value or its string form.
 * Handles are process-independent and remain valid while the corresponding library row exists.
 */
class SdkRecordingHandle internal constructor(private val opaqueValue: String) {
    internal fun internalRecordingId(): Long =
        opaqueValue.toLongOrNull() ?: throw IllegalStateException("Recording handle is invalid.")

    override fun toString(): String = "SdkRecordingHandle"
}

/**
 * Privacy-safe recording metadata exposed to independent SDK consumers.
 *
 * Phone numbers, SIM-slot identifiers, private filesystem paths, raw diagnostics and call content
 * are deliberately excluded. A non-null SHA-256 identifies verified finalized bytes; it does not
 * establish that both call participants are intelligible.
 */
enum class SdkRecordingTrigger {
    MANUAL,
}

data class SdkRecorderSettings(
    val storageLimitMb: Int,
    val recordingMode: SdkRecordingMode,
    val recordingTrigger: SdkRecordingTrigger,
)

internal fun RecorderSettings.toSdkRecorderSettings() = SdkRecorderSettings(
    storageLimitMb = storageLimitMb,
    recordingMode = recordingMode.toSdkRecordingMode(),
    recordingTrigger = when (recordingTrigger) {
        RecordingTrigger.MANUAL -> SdkRecordingTrigger.MANUAL
    },
)

enum class SdkRecordingStatus {
    RECORDING,
    COMPLETED,
    RECOVERED,
    FAILED,
    INTERRUPTED,
    UNKNOWN,
}

enum class SdkAudioSource {
    VOICE_CALL,
    MICROPHONE,
    VOICE_RECOGNITION,
    EXTERNAL_PROVIDER,
    UNKNOWN,
}

data class SdkRecordingSummary(
    val handle: SdkRecordingHandle,
    val startedAtEpochMillis: Long,
    val durationMillis: Long?,
    val status: SdkRecordingStatus,
    val recordingMode: SdkRecordingMode?,
    val audioSource: SdkAudioSource,
    val sampleRateHz: Int,
    val channelCount: Int,
    val byteCount: Long,
    val peakSample: Int,
    val rmsSample: Int,
    val isSilent: Boolean?,
    val sha256: String?,
)

enum class SdkCallState {
    IDLE,
    RINGING,
    OFFHOOK,
    UNKNOWN,
}

/**
 * Opaque, process-local reference to an active call.
 *
 * Consumers must retain and pass this value unchanged. It contains no SIM-slot, subscription,
 * phone-number or device identifier and cannot be reconstructed from a public string.
 */
class SdkCallHandle internal constructor() {
    override fun toString(): String = "SdkCallHandle"
}

/** Telephony event without SIM-slot or subscription identifiers. */
data class SdkCallEvent(
    val callHandle: SdkCallHandle,
    val state: SdkCallState,
    val observedAtEpochMillis: Long,
)

/** Typed, provider-neutral state of the SDK-owned recording service. */
enum class SdkRecordingServiceState {
    IDLE,
    STARTING,
    RECORDING,
    MONITORING_ARMED,
    FINALIZING,
    CANCELLING,
    ERROR,
    UNKNOWN,
}

/** Sanitized microphone-input diagnostic state; raw framework/provider strings are never exposed. */
enum class SdkAudioInputStatus {
    IDLE,
    WAITING_FOR_CONFIGURATION,
    ACTIVE_UNSILENCED,
    SILENCED,
    UNSUPPORTED,
    ERROR,
    UNKNOWN,
}

internal fun CallState.toSdkCallState(): SdkCallState = when (this) {
    CallState.IDLE -> SdkCallState.IDLE
    CallState.RINGING -> SdkCallState.RINGING
    CallState.OFFHOOK -> SdkCallState.OFFHOOK
    CallState.UNKNOWN -> SdkCallState.UNKNOWN
}

internal fun String.toSdkRecordingServiceState(): SdkRecordingServiceState = when {
    contains("recording active", ignoreCase = true) -> SdkRecordingServiceState.RECORDING
    contains("starting", ignoreCase = true) -> SdkRecordingServiceState.STARTING
    contains("finalizing", ignoreCase = true) -> SdkRecordingServiceState.FINALIZING
    contains("cancelling", ignoreCase = true) -> SdkRecordingServiceState.CANCELLING
    contains("armed", ignoreCase = true) || contains("waiting for a SIM call", ignoreCase = true) ->
        SdkRecordingServiceState.MONITORING_ARMED
    contains("failed", ignoreCase = true) || contains("could not", ignoreCase = true) ||
        contains("refused", ignoreCase = true) || contains("cannot", ignoreCase = true) ||
        contains("not armed", ignoreCase = true) || contains("required", ignoreCase = true) ||
        contains("not finalized", ignoreCase = true) ->
        SdkRecordingServiceState.ERROR
    contains("saved", ignoreCase = true) || contains("stopped", ignoreCase = true) ||
        contains("disabled", ignoreCase = true) || contains("cancelled", ignoreCase = true) ||
        contains("call ended", ignoreCase = true) || equals("idle", ignoreCase = true) ->
        SdkRecordingServiceState.IDLE
    else -> SdkRecordingServiceState.UNKNOWN
}

internal fun String.toSdkAudioInputStatus(): SdkAudioInputStatus = when {
    contains("no microphone capture active", ignoreCase = true) -> SdkAudioInputStatus.IDLE
    contains("requires Android", ignoreCase = true) -> SdkAudioInputStatus.UNSUPPORTED
    contains("waiting for framework recording configuration", ignoreCase = true) ->
        SdkAudioInputStatus.WAITING_FOR_CONFIGURATION
    contains("could not register", ignoreCase = true) || contains("no microphone source", ignoreCase = true) ||
        contains("error", ignoreCase = true) -> SdkAudioInputStatus.ERROR
    contains("clientSilenced=true", ignoreCase = true) -> SdkAudioInputStatus.SILENCED
    contains("clientSilenced=false", ignoreCase = true) -> SdkAudioInputStatus.ACTIVE_UNSILENCED
    else -> SdkAudioInputStatus.UNKNOWN
}

internal fun CallRecord.toSdkRecordingSummary() = SdkRecordingSummary(
    handle = SdkRecordingHandle(id.toString()),
    startedAtEpochMillis = startedAtEpochMillis,
    durationMillis = durationMillis,
    status = when (status) {
        "RECORDING" -> SdkRecordingStatus.RECORDING
        "COMPLETED" -> SdkRecordingStatus.COMPLETED
        "RECOVERED" -> SdkRecordingStatus.RECOVERED
        "FAILED" -> SdkRecordingStatus.FAILED
        "INTERRUPTED" -> SdkRecordingStatus.INTERRUPTED
        else -> SdkRecordingStatus.UNKNOWN
    },
    recordingMode = runCatching { RecordingMode.valueOf(recordingMode).toSdkRecordingMode() }.getOrNull(),
    audioSource = when {
        audioSource.contains("VOICE_CALL") -> SdkAudioSource.VOICE_CALL
        audioSource.contains("VOICE_RECOGNITION") -> SdkAudioSource.VOICE_RECOGNITION
        audioSource.contains("EXTERNAL") -> SdkAudioSource.EXTERNAL_PROVIDER
        audioSource.contains("MIC", ignoreCase = true) -> SdkAudioSource.MICROPHONE
        else -> SdkAudioSource.UNKNOWN
    },
    sampleRateHz = sampleRate,
    channelCount = channelCount,
    byteCount = dataBytes,
    peakSample = peakSample,
    rmsSample = rmsSample,
    isSilent = isSilent,
    sha256 = fileSha256,
)

internal fun CallStateEvent.toSdkCallEvent() = SdkCallEvent(
    state = when (state) {
        CallState.IDLE -> SdkCallState.IDLE
        CallState.RINGING -> SdkCallState.RINGING
        CallState.OFFHOOK -> SdkCallState.OFFHOOK
        CallState.UNKNOWN -> SdkCallState.UNKNOWN
    },
    observedAtEpochMillis = observedAtEpochMillis,
)
