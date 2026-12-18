package com.mojtaba.simcallrecorder.sdk

import org.junit.Assert.assertEquals
import org.junit.Test

class SdkStatusMappingTest {
    @Test
    fun serviceMessagesMapToTypedStatesWithoutExposingRawText() {
        assertEquals(SdkRecordingServiceState.IDLE, "Idle".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.STARTING, "Starting microphone service".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.RECORDING, "Recording active · Speakerphone + MIC".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.MONITORING_ARMED, "Automatic monitoring armed · waiting for a SIM call".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.FINALIZING, "Finalizing recording…".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.ERROR, "Capture refused · permission required".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.IDLE, "Call ended".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.IDLE, "Saved recording.wav".toSdkRecordingServiceState())
        assertEquals(SdkRecordingServiceState.UNKNOWN, "unrecognized internal provider payload".toSdkRecordingServiceState())
    }

    @Test
    fun microphoneMessagesMapToSanitizedStates() {
        assertEquals(SdkAudioInputStatus.IDLE, "No microphone capture active".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.WAITING_FOR_CONFIGURATION, "Waiting for framework recording configuration".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.ACTIVE_UNSILENCED, "session=42; clientSilenced=false; sampleRate=48000".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.SILENCED, "session=42; clientSilenced=true".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.UNSUPPORTED, "AudioRecordingCallback requires Android 10 or newer.".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.ERROR, "Could not register AudioRecordingCallback".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.ERROR, "No microphone source could start for the selected strategy.".toSdkAudioInputStatus())
        assertEquals(SdkAudioInputStatus.UNKNOWN, "raw provider payload".toSdkAudioInputStatus())
    }
}
