package com.mojtaba.simcallrecorder.domain.model

/**
 * Recording strategies exposed as a domain contract. Availability is device/build dependent;
 * selecting a mode does not guarantee that both cellular call directions are accessible.
 */
internal enum class RecordingMode {
    STANDARD,
    SPEAKERPHONE_MIC,
    OEM_VOICE_RECOGNITION,
    ACCESSIBILITY_VOICE_RECOGNITION,
    @Deprecated("Install callrecorder-sdk-shizuku and use its CaptureProvider integration.")
    SHIZUKU_VOICE_CALL,
    /** Explicit third-party provider capture; not associated with a SIM slot. */
    EXTERNAL_PROVIDER,
}
