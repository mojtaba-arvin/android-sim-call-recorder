package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.CallStateEvent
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

/** Telephony event without SIM-slot or subscription identifiers. */
data class SdkCallEvent(
    val state: SdkCallState,
    val observedAtEpochMillis: Long,
)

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
