package com.mojtaba.simcallrecorder.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingQualitySummaryTest {
    @Test
    fun completedSignalReportShowsPcmMetricsAndEvidenceBoundary() {
        val lines = recordingQualitySummary(
            isSilent = false,
            dataBytes = 96_000L,
            sampleRate = 16_000,
            channelCount = 1,
            peakSample = 1_200,
            rmsSample = 240,
        )
        val report = lines.joinToString("\n")

        assertTrue(report.contains("Non-zero PCM samples observed"))
        assertTrue(report.contains("16000 Hz"))
        assertTrue(report.contains("96000 bytes"))
        assertTrue(report.contains("Peak sample: 1200"))
        assertTrue(report.contains("RMS sample: 240"))
        assertTrue(report.contains("do not prove near-end or far-end speech"))
    }

    @Test
    fun appQualityReportDoesNotExposeRawProviderDiagnostics() {
        val lines = recordingQualitySummary(
            isSilent = false,
            dataBytes = 96_000L,
            sampleRate = 16_000,
            channelCount = 1,
            peakSample = 1_200,
            rmsSample = 240,
        )
        assertFalse(lines.any { it.contains("clientSilenced=") })
    }

    @Test
    fun silentAndUnavailableMeasurementsRemainExplicit() {
        assertTrue(recordingQualitySummary(true, 0L, 16_000, 1, 0, 0).first()
            .contains("Digital silence detected"))
        assertTrue(recordingQualitySummary(null, 0L, 16_000, 1, 0, 0).first()
            .contains("Signal measurement unavailable"))
        assertTrue(recordingQualitySummary(null, 0L, 16_000, 1, 0, 0)[2]
            .contains("Unavailable"))
    }
}
