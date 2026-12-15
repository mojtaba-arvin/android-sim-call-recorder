package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID

internal data class GhifUploadState(
    val expectedSize: Long,
    val durationMs: Long,
    val idempotencyKey: String,
    val sessionId: String?,
    val recordingId: String?,
)

internal class GhifUploadStateStore(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    @Synchronized
    fun read(sha256: String): GhifUploadState? {
        val raw = preferences.getString(sha256, null) ?: return null
        return runCatching {
            val json = JSONObject(raw)
            GhifUploadState(
                expectedSize = json.getLong("expected_size"),
                durationMs = json.getLong("duration_ms"),
                idempotencyKey = json.getString("idempotency_key"),
                sessionId = json.optString("session_id").takeIf(String::isNotBlank),
                recordingId = json.optString("recording_id").takeIf(String::isNotBlank),
            )
        }.getOrElse {
            preferences.edit().remove(sha256).commit()
            null
        }
    }

    @Synchronized
    fun save(sha256: String, state: GhifUploadState) {
        val json = JSONObject()
            .put("expected_size", state.expectedSize)
            .put("duration_ms", state.durationMs)
            .put("idempotency_key", state.idempotencyKey)
            .put("session_id", state.sessionId)
            .put("recording_id", state.recordingId)
        if (!preferences.edit().putString(sha256, json.toString()).commit()) {
            throw IllegalStateException("Unable to persist Ghif upload recovery state.")
        }
    }

    @Synchronized
    fun remove(sha256: String) {
        if (!preferences.edit().remove(sha256).commit()) {
            throw IllegalStateException("Unable to clear Ghif upload recovery state.")
        }
    }

    private companion object {
        const val PREFERENCES = "ghif_recording_uploads_v1"
    }
}

internal class GhifRecordingUploader(
    private val api: GhifRecordingApi,
    private val stateStore: GhifUploadStateStore,
    private val accessToken: () -> String,
    private val refreshAccessToken: () -> String,
) {
    fun upload(file: File, durationMs: Long): GhifRecording {
        require(file.isFile && file.canRead()) { "Recording file is not readable." }
        val expectedSize = file.length()
        require(expectedSize in MIN_RECORDING_BYTES..MAX_RECORDING_BYTES) {
            "Recording file size is outside the supported range."
        }
        require(durationMs in 1..MAX_DURATION_MS) { "Recording duration is outside the supported range." }
        requireWav(file)

        val sha256 = sha256(file)
        var state = stateStore.read(sha256) ?: GhifUploadState(
            expectedSize = expectedSize,
            durationMs = durationMs,
            idempotencyKey = UUID.randomUUID().toString(),
            sessionId = null,
            recordingId = null,
        ).also { stateStore.save(sha256, it) }
        require(state.expectedSize == expectedSize && state.durationMs == durationMs) {
            "The local upload recovery record does not match the selected recording."
        }

        var snapshot = state.sessionId?.let { sessionId ->
            try {
                authorized { api.getRecordingUpload(it, sessionId) }
            } catch (failure: GhifApiException) {
                if (failure.statusCode == 404 || failure.statusCode == 410) null else throw failure
            }
        }
        if (snapshot == null || snapshot.session.status in TERMINAL_UPLOAD_STATES) {
            state = state.copy(
                idempotencyKey = UUID.randomUUID().toString(),
                sessionId = null,
                recordingId = null,
            )
            stateStore.save(sha256, state)
            val created = authorized {
                api.createRecordingUpload(
                    it,
                    WAV_CONTENT_TYPE,
                    expectedSize,
                    sha256,
                    durationMs,
                    state.idempotencyKey,
                )
            }
            state = state.copy(sessionId = created.id, recordingId = created.recordingId)
            stateStore.save(sha256, state)
            snapshot = authorized { api.getRecordingUpload(it, created.id) }
        }

        val session = snapshot.session
        require(session.expectedSize == expectedSize && session.expectedSha256 == sha256) {
            "The server upload session does not match the local recording."
        }
        require(session.contentType == WAV_CONTENT_TYPE) {
            "The server upload session has an unsupported media type."
        }
        val expectedParts = ((expectedSize + session.partSize - 1) / session.partSize).toInt()
        require(session.expectedParts == expectedParts) {
            "The server upload session has inconsistent part sizing."
        }

        val storedParts = snapshot.parts.associateBy { it.partNumber }
        RandomAccessFile(file, "r").use { source ->
            for (partNumber in 1..session.expectedParts) {
                val offset = (partNumber - 1L) * session.partSize
                val size = minOf(session.partSize.toLong(), expectedSize - offset).toInt()
                val bytes = ByteArray(size)
                source.seek(offset)
                source.readFully(bytes)
                val partHash = sha256(bytes)
                val stored = storedParts[partNumber]
                if (stored != null) {
                    require(stored.size == size.toLong() && stored.sha256 == partHash) {
                        "A previously uploaded part does not match the local recording."
                    }
                    continue
                }
                authorized {
                    api.uploadRecordingPart(it, session.id, partNumber, bytes, partHash)
                }
            }
        }

        val recording = authorized { api.finalizeRecordingUpload(it, session.id) }
        require(recording.id == session.recordingId) {
            "Ghif finalized a different recording than the upload session."
        }
        state = state.copy(recordingId = recording.id)
        stateStore.save(sha256, state)
        return recording
    }

    private fun <T> authorized(action: (String) -> T): T {
        val token = accessToken()
        return try {
            action(token)
        } catch (failure: GhifApiException) {
            if (failure.statusCode != 401) throw failure
            action(refreshAccessToken())
        }
    }

    private fun requireWav(file: File) {
        RandomAccessFile(file, "r").use { source ->
            if (source.length() < MIN_RECORDING_BYTES) throw IllegalArgumentException("WAV recording is truncated.")
            val header = ByteArray(12)
            source.readFully(header)
            val riff = String(header, 0, 4, Charsets.US_ASCII)
            val wave = String(header, 8, 4, Charsets.US_ASCII)
            require(riff == "RIFF" && wave == "WAVE") { "Only RIFF/WAVE recordings can be uploaded." }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(HASH_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }

    private companion object {
        const val WAV_CONTENT_TYPE = "audio/wav"
        const val MIN_RECORDING_BYTES = 16L
        const val MAX_RECORDING_BYTES = 536_870_912L
        const val MAX_DURATION_MS = 14_400_000L
        const val HASH_BUFFER_BYTES = 1024 * 1024
        val TERMINAL_UPLOAD_STATES = setOf("cancelled", "expired", "failed")
    }
}
