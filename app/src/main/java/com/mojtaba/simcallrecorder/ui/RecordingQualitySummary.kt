package com.mojtaba.simcallrecorder.ui

import com.mojtaba.simcallrecorder.HostRecording
import com.mojtaba.simcallrecorder.domain.model.CallRecord

/** Signal-level metadata only; these values do not establish speech or two-way call audio. */
internal fun recordingQualitySummary(record: CallRecord): List<String> = recordingQualitySummary(
    isSilent = record.isSilent,
    dataBytes = record.dataBytes,
    sampleRate = record.sampleRate,
    channelCount = record.channelCount,
    peakSample = record.peakSample,
    rmsSample = record.rmsSample,
    captureDiagnostics = record.captureDiagnostics,
)

internal fun recordingQualitySummary(record: HostRecording): List<String> = recordingQualitySummary(
    isSilent = record.isSilent,
    dataBytes = record.dataBytes,
    sampleRate = record.sampleRate,
    channelCount = record.channelCount,
    peakSample = record.peakSample,
    rmsSample = record.rmsSample,
    captureDiagnostics = null,
)

private fun recordingQualitySummary(
    isSilent: Boolean?,
    dataBytes: Long,
    sampleRate: Int,
    channelCount: Int,
    peakSample: Int,
    rmsSample: Int,
    captureDiagnostics: String?,
): List<String> {
    val signal = when (isSilent) {
        true -> "Digital silence detected"
        false -> "Non-zero PCM samples observed; speech is not verified"
        null -> "Signal measurement unavailable"
    }
    val payload = if (dataBytes > 0L) "$dataBytes bytes" else "Unavailable"
    val frameworkSilence = when {
        captureDiagnostics?.contains("clientSilenced=true", ignoreCase = true) == true ->
            "Android reported clientSilenced=true during this recording; do not treat this capture as verified near-end speech."
        captureDiagnostics?.contains("clientSilenced=false", ignoreCase = true) == true ->
            "Android reported clientSilenced=false during this recording; this still does not prove near-end or far-end speech."
        else -> null
    }
    return buildList {
        add("Signal: $signal")
        add("PCM format: $sampleRate Hz · $channelCount channel(s)")
        add("PCM payload: $payload")
        add("Peak sample: $peakSample")
        add("RMS sample: $rmsSample")
        frameworkSilence?.let(::add)
        add("Peak/RMS and non-zero samples do not prove near-end or far-end speech.")
    }
}
