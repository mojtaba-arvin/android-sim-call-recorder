package com.mojtaba.simcallrecorder

import com.mojtaba.simcallrecorder.sdk.SdkRecordingSummary
import java.io.File

/**
 * App-owned presentation model. It deliberately contains no phone number, SIM slot, provider
 * payload or private recording path from the SDK's persistence layer.
 */
internal data class HostRecording(
    val id: Long,
    val startedAtEpochMillis: Long,
    val durationMillis: Long?,
    val status: String,
    val recordingMode: String,
    val audioSource: String,
    val sampleRate: Int,
    val channelCount: Int,
    val dataBytes: Long,
    val peakSample: Int,
    val rmsSample: Int,
    val isSilent: Boolean?,
    val fileSha256: String?,
    val summary: SdkRecordingSummary? = null,
    val cachedFile: File? = null,
) {
    val filePath: String get() = cachedFile?.absolutePath.orEmpty()
    val displayName: String get() = cachedFile?.name ?: "Recording $startedAtEpochMillis"
    val failureReason: String? get() = null
    val captureProfile: String? get() = null
    val captureDiagnostics: String? get() = null
    val fallbackReason: String? get() = null

    fun withCachedFile(file: File) = copy(cachedFile = file)

    companion object {
        fun fromSdk(summary: SdkRecordingSummary, cachedFile: File? = null) = HostRecording(
            id = summary.startedAtEpochMillis,
            startedAtEpochMillis = summary.startedAtEpochMillis,
            durationMillis = summary.durationMillis,
            status = summary.status.name,
            recordingMode = summary.recordingMode?.name ?: "UNKNOWN",
            audioSource = summary.audioSource.name,
            sampleRate = summary.sampleRateHz,
            channelCount = summary.channelCount,
            dataBytes = summary.byteCount,
            peakSample = summary.peakSample,
            rmsSample = summary.rmsSample,
            isSilent = summary.isSilent,
            fileSha256 = summary.sha256,
            summary = summary,
            cachedFile = cachedFile,
        )
    }
}
