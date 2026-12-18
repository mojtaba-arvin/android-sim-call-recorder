package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import org.junit.Assert.assertEquals
import org.junit.Test

class SdkRecordingModeTest {
    @Test
    fun privilegedCaptureUsesProviderNeutralPublicMode() {
        assertEquals(
            SdkRecordingMode.PRIVILEGED_CALL_AUDIO,
            RecordingMode.SHIZUKU_VOICE_CALL.toSdkRecordingMode(),
        )
        assertEquals(
            RecordingMode.SHIZUKU_VOICE_CALL,
            SdkRecordingMode.PRIVILEGED_CALL_AUDIO.toInternalRecordingMode(),
        )
    }

    @Test
    fun allSdkModesRoundTripWithoutExposingInternalEnumAlias() {
        val pairs = listOf(
            SdkRecordingMode.STANDARD to RecordingMode.STANDARD,
            SdkRecordingMode.SPEAKERPHONE_MIC to RecordingMode.SPEAKERPHONE_MIC,
            SdkRecordingMode.OEM_VOICE_RECOGNITION to RecordingMode.OEM_VOICE_RECOGNITION,
            SdkRecordingMode.ACCESSIBILITY_VOICE_RECOGNITION to RecordingMode.ACCESSIBILITY_VOICE_RECOGNITION,
            SdkRecordingMode.PRIVILEGED_CALL_AUDIO to RecordingMode.SHIZUKU_VOICE_CALL,
            SdkRecordingMode.EXTERNAL_PROVIDER to RecordingMode.EXTERNAL_PROVIDER,
        )
        pairs.forEach { (publicMode, internalMode) ->
            assertEquals(publicMode, internalMode.toSdkRecordingMode())
            assertEquals(internalMode, publicMode.toInternalRecordingMode())
        }
    }
}
