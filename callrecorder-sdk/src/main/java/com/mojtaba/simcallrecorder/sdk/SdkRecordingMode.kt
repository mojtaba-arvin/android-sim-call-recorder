package com.mojtaba.simcallrecorder.sdk

import com.mojtaba.simcallrecorder.domain.model.RecordingMode

/**
 * Provider-neutral recording strategy selected by the host.
 *
 * PRIVILEGED_CALL_AUDIO describes a capability class, not a particular privilege broker or
 * implementation. Availability is device/build dependent and never guarantees two-way call audio.
 */
enum class SdkRecordingMode {
    STANDARD,
    SPEAKERPHONE_MIC,
    OEM_VOICE_RECOGNITION,
    ACCESSIBILITY_VOICE_RECOGNITION,
    PRIVILEGED_CALL_AUDIO,
    EXTERNAL_PROVIDER,
}

internal fun RecordingMode.toSdkRecordingMode(): SdkRecordingMode = when (this) {
    RecordingMode.STANDARD -> SdkRecordingMode.STANDARD
    RecordingMode.SPEAKERPHONE_MIC -> SdkRecordingMode.SPEAKERPHONE_MIC
    RecordingMode.OEM_VOICE_RECOGNITION -> SdkRecordingMode.OEM_VOICE_RECOGNITION
    RecordingMode.ACCESSIBILITY_VOICE_RECOGNITION -> SdkRecordingMode.ACCESSIBILITY_VOICE_RECOGNITION
    RecordingMode.SHIZUKU_VOICE_CALL -> SdkRecordingMode.PRIVILEGED_CALL_AUDIO
    RecordingMode.EXTERNAL_PROVIDER -> SdkRecordingMode.EXTERNAL_PROVIDER
}

internal fun SdkRecordingMode.toInternalRecordingMode(): RecordingMode = when (this) {
    SdkRecordingMode.STANDARD -> RecordingMode.STANDARD
    SdkRecordingMode.SPEAKERPHONE_MIC -> RecordingMode.SPEAKERPHONE_MIC
    SdkRecordingMode.OEM_VOICE_RECOGNITION -> RecordingMode.OEM_VOICE_RECOGNITION
    SdkRecordingMode.ACCESSIBILITY_VOICE_RECOGNITION -> RecordingMode.ACCESSIBILITY_VOICE_RECOGNITION
    SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> RecordingMode.SHIZUKU_VOICE_CALL
    SdkRecordingMode.EXTERNAL_PROVIDER -> RecordingMode.EXTERNAL_PROVIDER
}
