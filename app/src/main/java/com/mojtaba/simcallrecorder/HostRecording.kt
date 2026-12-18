package com.mojtaba.simcallrecorder

import com.mojtaba.simcallrecorder.sdk.SdkRecordingSummary
import java.io.File

/**
 * App-owned presentation model. It deliberately contains no phone number, SIM slot, provider
 * payload or private recording path from the SDK's persistence layer.
 */
internal data class HostRecording(
    val summary: SdkRecordingSummary,
    val cachedFile: File? = null,
) {
    val id: Long get() = summary.startedAtEpochMillis
    val startedAtEpochMillis: Long get() = summary.startedAtEpochMillis
    val durationMillis: Long? get() = summary.durationMillis
    val status: String get() = summary.status.name
    val recordingMode: String get() = summary.recordingMode?.name ?: "UNKNOWN"
    val audioSource: String get() = summary.audioSource.name
    val sampleRate: Int get() = summary.sampleRateHz
    val channelCount: Int get() = summary.channelCount
    val dataBytes: Long get() = summary.byteCount
    val peakSample: Int get() = summary.peakSample
    val rmsSample: Int get() = summary.rmsSample
    val isSilent: Boolean? get() = summary.isSilent
    val fileSha256: String? get() = summary.sha256
    val filePath: String get() = cachedFile?.absolutePath.orEmpty()
    val displayName: String get() = cachedFile?.name ?: "Recording $startedAtEpochMillis"
    val simSlotIndex: Int get() = -1
    val phoneNumber: String? get() = null
    val failureReason: String? get() = null
    val captureProfile: String? get() = null
    val captureDiagnostics: String? get() = null
    val fallbackReason: String? get() = null
}
