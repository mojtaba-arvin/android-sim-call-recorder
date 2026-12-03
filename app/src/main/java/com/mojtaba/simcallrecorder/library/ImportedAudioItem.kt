package com.mojtaba.simcallrecorder.library

/** Provenance is explicit and cannot be mistaken for cellular call capture. */
enum class ImportedAudioOrigin { USER_SELECTED_DOCUMENT }

/** Imported media provenance is intentionally separate from cellular-call recording metadata. */
data class ImportedAudioItem(
    val id: String,
    val origin: ImportedAudioOrigin = ImportedAudioOrigin.USER_SELECTED_DOCUMENT,
    val displayName: String,
    val importedAtEpochMillis: Long,
    val byteCount: Long,
    val sha256: String,
    val sampleRateHz: Int,
    val channelCount: Int,
    val durationMillis: Long,
)
