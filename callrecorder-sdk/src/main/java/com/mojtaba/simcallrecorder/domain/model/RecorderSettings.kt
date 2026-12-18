package com.mojtaba.simcallrecorder.domain.model


internal enum class RecordingTrigger {
    MANUAL,
}

internal data class RecorderSettings(
    val storageLimitMb: Int = 512,
    val recordingMode: RecordingMode = RecordingMode.SHIZUKU_VOICE_CALL,
    val recordingTrigger: RecordingTrigger = RecordingTrigger.MANUAL,
)
