package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.RecorderSettings
import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SdkPublicModelsTest {
    @Test
    fun recordingSummaryExcludesPhoneNumberSimSlotAndPrivatePath() {
        val privatePhone = "+1-555-0100"
        val privatePath = "/data/user/0/example/files/recordings/private.wav"
        val summary = CallRecord(
            id = 42,
            startedAtEpochMillis = 1_700_000_000_000,
            durationMillis = 12_000,
            phoneNumber = privatePhone,
            simSlotIndex = 1,
            filePath = privatePath,
            recordingMode = "SHIZUKU_VOICE_CALL",
            audioSource = "VOICE_CALL",
            sampleRate = 48_000,
            channelCount = 1,
            dataBytes = 1_152_000,
            peakSample = 1200,
            rmsSample = 420,
            isSilent = false,
            status = "COMPLETED",
            failureReason = null,
            fileSha256 = "a".repeat(64),
        ).toSdkRecordingSummary()

        assertEquals(42L, summary.handle.internalRecordingId())
        assertEquals("SdkRecordingHandle", summary.handle.toString())
        assertEquals(48_000, summary.sampleRateHz)
        assertEquals(1_152_000L, summary.byteCount)
        assertEquals(SdkRecordingStatus.COMPLETED, summary.status)
        assertEquals(SdkRecordingMode.PRIVILEGED_CALL_AUDIO, summary.recordingMode)
        assertEquals(SdkAudioSource.VOICE_CALL, summary.audioSource)
        assertEquals(1200, summary.peakSample)
        assertEquals(420, summary.rmsSample)
        assertFalse(summary.toString().contains(privatePhone))
        assertFalse(summary.toString().contains(privatePath))
        assertFalse(summary.toString().contains("simSlot"))
    }

    @Test
    fun callEventExcludesSimSlotIdentifier() {
        val registry = SdkCallHandleRegistry()
        val handle = registry.record(
            internalSlotIndex = 2,
            state = CallState.RINGING,
        )
        val event = SdkCallEvent(
            callHandle = handle,
            state = CallState.RINGING.toSdkCallState(),
            observedAtEpochMillis = 1_700_000_000_123,
        )

        assertEquals(SdkCallState.RINGING, event.state)
        assertEquals(1_700_000_000_123, event.observedAtEpochMillis)
        assertFalse(event.toString().contains("simSlot"))
        assertFalse(event.toString().contains("subscriptionId"))
        assertTrue(event.toString().contains("RINGING"))
    }

    @Test
    fun recorderSettingsUseSdkOwnedEnumsAndNoAppDomainTypes() {
        val settings = RecorderSettings(
            storageLimitMb = 1024,
            recordingMode = RecordingMode.SHIZUKU_VOICE_CALL,
        ).toSdkRecorderSettings()

        assertEquals(1024, settings.storageLimitMb)
        assertEquals(SdkRecordingMode.PRIVILEGED_CALL_AUDIO, settings.recordingMode)
        assertEquals(SdkRecordingTrigger.MANUAL, settings.recordingTrigger)
    }

    @Test
    fun recordingServiceStatusMapsPermissionRejectionsToTypedErrors() {
        assertEquals(
            SdkRecordingServiceState.ERROR,
            "Automatic recording not armed · notification permission is required.".toSdkRecordingServiceState(),
        )
        assertEquals(
            SdkRecordingServiceState.ERROR,
            "Recording service could not start · notification permission denied.".toSdkRecordingServiceState(),
        )
        assertEquals(
            SdkRecordingServiceState.RECORDING,
            "Recording active".toSdkRecordingServiceState(),
        )
    }

    @Test
    fun recordingFilterRejectsAnEmptyOrReversedTimeRange() {
        try {
            SdkRecordingFilter(fromEpochMillis = 20, toEpochMillisExclusive = 20)
            throw AssertionError("Equal range boundaries must be rejected.")
        } catch (_: IllegalArgumentException) {
            // Expected.
        }
    }
}
