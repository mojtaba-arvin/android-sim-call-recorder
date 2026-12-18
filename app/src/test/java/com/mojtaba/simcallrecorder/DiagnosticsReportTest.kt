package com.mojtaba.simcallrecorder

import com.mojtaba.simcallrecorder.sdk.CaptureStrategyOption
import com.mojtaba.simcallrecorder.sdk.CaptureStrategySnapshot
import com.mojtaba.simcallrecorder.sdk.SdkAudioInputStatus
import com.mojtaba.simcallrecorder.sdk.SdkCallState
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsReportTest {
    @Test
    fun reportContainsDeviceAndSessionDiagnosticsWithoutIdentifiersOrRawProviderValues() {
        val report = buildPrivacySafeDiagnosticsReport(
            generatedAtEpochMillis = 1_700_000_000_000L,
            manufacturer = "Example OEM",
            model = "Example Device",
            androidRelease = "15",
            apiLevel = 35,
            buildDisplay = "example-build",
            securityPatch = "2026-10-05",
            missingPermissions = listOf("android.permission.READ_PHONE_STATE"),
            callEvents = listOf(
                DiagnosticCallEvent(SdkCallState.RINGING, 1_700_000_000_000L),
                DiagnosticCallEvent(SdkCallState.OFFHOOK, 1_700_000_001_000L),
            ),
            captureStrategySnapshot = CaptureStrategySnapshot(
                options = listOf(
                    CaptureStrategyOption(
                        mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                        displayName = "Speakerphone + MIC",
                        available = true,
                        recommended = true,
                        capability = "private-provider-capability",
                        reason = "private-provider-reason",
                    ),
                ),
            ),
            audioInputStatus = SdkAudioInputStatus.ACTIVE_UNSILENCED,
            monitoring = true,
            recorderConnected = true,
            recorderActive = false,
            automaticRecordingArmed = true,
        )

        assertTrue(report.contains("Example OEM"))
        assertTrue(report.contains("Example Device"))
        assertTrue(report.contains("OFFHOOK"))
        assertTrue(report.contains("RINGING"))
        assertTrue(report.contains("Speakerphone + MIC: available (recommended)"))
        assertTrue(report.contains("Microphone input state: ACTIVE_UNSILENCED"))
        assertTrue(report.contains("Shizuku connection: connected"))
        assertTrue(report.contains("Automatic recording armed: yes"))
        assertTrue(report.contains("NOT VERIFIED"))
        assertTrue(report.contains("ICCID"))
        assertFalse(report.contains("SIM 2"))
        assertFalse(report.contains("subscriptionId"))
        assertFalse(report.contains("phoneNumber"))
        assertFalse(report.contains("deviceId"))
        assertFalse(report.contains("private-provider-capability"))
        assertFalse(report.contains("private-provider-reason"))
    }

    @Test
    fun reportBoundsEventHistoryAndDoesNotIncludeOpaqueHandlesOrDeviceIdentifiers() {
        val events = (0..49).map { index ->
            DiagnosticCallEvent(
                state = if (index % 2 == 0) SdkCallState.RINGING else SdkCallState.IDLE,
                observedAtEpochMillis = 1_700_000_000_000L + index,
            )
        }
        val report = buildPrivacySafeDiagnosticsReport(
            generatedAtEpochMillis = 1_700_000_000_000L,
            manufacturer = "OEM",
            model = "Model",
            androidRelease = "15",
            apiLevel = 35,
            buildDisplay = "build",
            securityPatch = "",
            missingPermissions = emptyList(),
            callEvents = events,
            captureStrategySnapshot = CaptureStrategySnapshot(),
            audioInputStatus = SdkAudioInputStatus.IDLE,
            monitoring = false,
            recorderConnected = false,
            recorderActive = false,
            automaticRecordingArmed = false,
        )

        assertTrue(report.contains("Unavailable"))
        assertFalse(report.contains("Carrier-private-label"))
        assertFalse(report.contains("subscriptionId"))
        assertFalse(report.contains("SIM 1"))
        assertFalse(report.contains("at 1,700,000,000,000"))
        assertTrue(report.contains("RINGING"))
        assertTrue(report.contains("Two-way cellular audio: NOT VERIFIED"))
    }
}
