package com.mojtaba.simcallrecorder.library

/** Imported media provenance is intentionally separate from cellular-call recording metadata. */
data class ImportedAudioItem(
    val id: String,
    val displayName: String,
    val importedAtEpochMillis: Long,
    val byteCount: Long,
    val sha256: String,
    val sampleRateHz: Int,
    val channelCount: Int,
    val durationMillis: Long,
)
