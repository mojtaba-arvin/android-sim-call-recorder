package com.mojtaba.simcallrecorder.library

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Offline app-private store for imported PCM WAV files. Imports are not inserted into call_records
 * and receive no call state, SIM slot, phone number, capture mode or consent metadata.
 */
class ImportedAudioStore(
    privateDirectory: File,
    private val nowEpochMillis: () -> Long = System::currentTimeMillis,
) {
    internal var integrityWarning: String? = null
        private set

    private val directory = File(privateDirectory, DIRECTORY_NAME)
    private val metadataPath = File(privateDirectory, METADATA_NAME)
    private val metadata = AtomicFile(metadataPath)
    private val mutex = Mutex()

    /** SAF entry point. The selected URI is copied immediately; no URI grant is retained. */
    suspend fun importDocument(uri: Uri, resolver: ContentResolver): ImportedAudioItem {
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            ?: "Imported audio"
        val input = resolver.openInputStream(uri)
            ?: throw IOException("The selected document could not be opened.")
        return importFromStream(input, displayName)
    }

    /** Test seam; production callers should use importDocument. */
    internal suspend fun importFromStream(input: InputStream, displayName: String): ImportedAudioItem =
        withContext(Dispatchers.IO) {
            try {
                mutex.withLock {
                    check(directory.exists() || directory.mkdirs()) {
                        "Could not create the private import directory."
                    }
                    reconcileLocked()
                    val id = UUID.randomUUID().toString()
                    val partial = File(directory, id + ".wav.part")
                    val finalFile = File(directory, id + ".wav")
                    try {
                        val copied = copyAndHash(input, partial)
                        val wav = validatePcmWav(partial)
                        val verifiedHash = sha256(partial)
                        require(verifiedHash == copied.sha256) {
                            "The imported file changed while it was being verified."
                        }
                        require(partial.renameTo(finalFile)) {
                            "Could not atomically finalize the imported audio file."
                        }

                        val item = ImportedAudioItem(
                            id = id,
                            displayName = safeDisplayName(displayName),
                            importedAtEpochMillis = nowEpochMillis(),
                            byteCount = copied.byteCount,
                            sha256 = verifiedHash,
                            sampleRateHz = wav.sampleRateHz,
                            channelCount = wav.channelCount,
                            durationMillis = wav.durationMillis,
                        )
                        writeItems(readItems() + item)
                        item
                    } catch (failure: Throwable) {
                        partial.delete()
                        finalFile.delete()
                        throw failure
                    }
                }
            } finally {
                // Also close the SAF stream if directory recovery fails before copyAndHash starts.
                runCatching { input.close() }
            }
        }

    /** Returns only entries whose private file, PCM WAV structure and persisted digest agree. */
    suspend fun list(): List<ImportedAudioItem> = withContext(Dispatchers.IO) {
        mutex.withLock { reconcileLocked() }
    }

    internal suspend fun fileFor(id: String): File? = withContext(Dispatchers.IO) {
        mutex.withLock {
            val item = reconcileLocked().firstOrNull { it.id == id } ?: return@withLock null
            File(directory, item.id + ".wav").takeIf { it.isFile }
        }
    }

    suspend fun delete(id: String): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (!isSafeId(id)) return@withLock false
            val items = readItems()
            val item = items.firstOrNull { it.id == id } ?: return@withLock false
            val file = File(directory, id + ".wav")
            if (file.exists() && !file.delete()) return@withLock false
            writeItems(items.filterNot { it.id == item.id })
            true
        }
    }

    /** Idempotent crash recovery for partial copies and rename-before-metadata-commit crashes. */
    private fun reconcileLocked(): List<ImportedAudioItem> {
        if (!directory.exists() && !directory.mkdirs()) return emptyList()
        val previous = readItems()
        val knownIds = previous.mapTo(mutableSetOf()) { it.id }
        val valid = previous.filter { item ->
            if (!isSafeId(item.id)) return@filter false
            val file = File(directory, item.id + ".wav")
            file.isFile && file.length() == item.byteCount &&
                runCatching { validatePcmWav(file); true }.getOrDefault(false) &&
                runCatching { sha256(file) == item.sha256 }.getOrDefault(false)
        }
        val validIds = valid.mapTo(mutableSetOf()) { it.id }
        // A crash can happen after the final UUID-named WAV is promoted but before the first
        // AtomicFile index commit. Rebuild a minimal honest entry from the validated file instead
        // of deleting the only copy of user-selected audio. The original provider display name
        // was not committed yet, so make that loss explicit in the recovered label.
        val recoveredOrphans = directory.listFiles().orEmpty().mapNotNull { candidate ->
            if (!candidate.isFile || !candidate.name.endsWith(".wav")) return@mapNotNull null
            val id = candidate.name.removeSuffix(".wav")
            if (!isSafeId(id) || id in knownIds) return@mapNotNull null
            val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: return@mapNotNull null
            if (canonical.parentFile != directory.canonicalFile || candidate.absoluteFile != canonical) {
                return@mapNotNull null
            }
            val wav = runCatching { validatePcmWav(canonical) }.getOrNull() ?: return@mapNotNull null
            val digest = runCatching { sha256(canonical) }.getOrNull() ?: return@mapNotNull null
            ImportedAudioItem(
                id = id,
                origin = ImportedAudioOrigin.USER_SELECTED_DOCUMENT,
                displayName = "Recovered import ${id.take(8)}.wav",
                importedAtEpochMillis = candidate.lastModified().coerceAtLeast(0L),
                byteCount = candidate.length(),
                sha256 = digest,
                sampleRateHz = wav.sampleRateHz,
                channelCount = wav.channelCount,
                durationMillis = wav.durationMillis,
            )
        }
        // Retain metadata for known-but-invalid files as a tombstone so a later list call
        // cannot reinterpret a tampered UUID-named file as a fresh orphan import.
        val invalidKnownItems = previous.filter { item ->
            isSafeId(item.id) && item.id !in validIds && File(directory, item.id + ".wav").isFile
        }
        val metadataItems = (valid + invalidKnownItems + recoveredOrphans)
            .sortedByDescending { it.importedAtEpochMillis }
        if (metadataItems != previous) writeItems(metadataItems)
        val visibleItems = (valid + recoveredOrphans).sortedByDescending { it.importedAtEpochMillis }
        val referenced = visibleItems.mapTo(mutableSetOf()) { it.id + ".wav" }
        val invalidKnownIds = invalidKnownItems.mapTo(mutableSetOf()) { it.id }
        integrityWarning = if (invalidKnownItems.isNotEmpty()) {
            "Some imported audio files failed integrity verification and were preserved."
        } else {
            null
        }
        directory.listFiles().orEmpty().forEach { candidate ->
            if (candidate.name.endsWith(".part") ||
                (candidate.name.endsWith(".wav") &&
                    candidate.name !in referenced &&
                    candidate.name.removeSuffix(".wav") !in invalidKnownIds)
            ) candidate.delete()
        }
        return visibleItems
    }

    private fun copyAndHash(input: InputStream, destination: File): CopyResult {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        input.use { source ->
            FileOutputStream(destination).use { output ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    count += read
                    require(count <= MAX_IMPORT_BYTES) { "The selected audio exceeds the 512 MiB import limit." }
                    digest.update(buffer, 0, read)
                    output.write(buffer, 0, read)
                }
                output.flush()
                output.fd.sync()
            }
        }
        require(count > 0L) { "The selected audio file is empty." }
        return CopyResult(count, digest.digest().toHex())
    }

    private fun readItems(): List<ImportedAudioItem> {
        // A missing index is a valid first-run state. A present but unreadable/corrupt index is
        // not an empty library: fail closed so reconciliation cannot delete valid private WAVs.
        // AtomicFile.openRead() restores a valid .bak before parsing the base file.
        val backupPath = File(metadataPath.path + ".bak")
        if (!metadataPath.exists() && !backupPath.exists()) return emptyList()
        val root = metadata.openRead().use { JSONObject(it.readBytes().toString(Charsets.UTF_8)) }
        require(root.getInt("schemaVersion") == METADATA_SCHEMA_VERSION) {
            "Imported-audio metadata version is unsupported; existing audio files were preserved."
        }
        val array = root.getJSONArray("items")
        val items = buildList {
            for (index in 0 until array.length()) {
                val json = array.getJSONObject(index)
                add(
                    ImportedAudioItem(
                        id = json.getString("id"),
                        origin = ImportedAudioOrigin.valueOf(json.getString("origin")),
                        displayName = json.getString("displayName"),
                        importedAtEpochMillis = json.getLong("importedAtEpochMillis"),
                        byteCount = json.getLong("byteCount"),
                        sha256 = json.getString("sha256"),
                        sampleRateHz = json.getInt("sampleRateHz"),
                        channelCount = json.getInt("channelCount"),
                        durationMillis = json.getLong("durationMillis"),
                    ),
                )
            }
        }
        require(items.map { it.id }.distinct().size == items.size) {
            "Imported-audio metadata contains duplicate IDs; existing audio files were preserved."
        }
        return items
    }

    private fun writeItems(items: List<ImportedAudioItem>) {
        val root = JSONObject()
            .put("schemaVersion", METADATA_SCHEMA_VERSION)
            .put("items", JSONArray().apply {
                items.forEach { item ->
                    put(JSONObject()
                        .put("id", item.id)
                        .put("origin", item.origin.name)
                        .put("displayName", item.displayName)
                        .put("importedAtEpochMillis", item.importedAtEpochMillis)
                        .put("byteCount", item.byteCount)
                        .put("sha256", item.sha256)
                        .put("sampleRateHz", item.sampleRateHz)
                        .put("channelCount", item.channelCount)
                        .put("durationMillis", item.durationMillis))
                }
            })
        val output = metadata.startWrite()
        try {
            output.write(root.toString().toByteArray(Charsets.UTF_8))
            output.flush()
            output.fd.sync()
            metadata.finishWrite(output)
        } catch (failure: Throwable) {
            metadata.failWrite(output)
            throw failure
        }
    }

    /** Strictly accepts canonical RIFF/WAVE PCM16: RIFF/WAVE/fmt(16)/data with exact lengths. */
    private fun validatePcmWav(file: File): WavInfo {
        require(file.isFile && file.length() in (WAV_HEADER_BYTES + 1)..MAX_IMPORT_BYTES) {
            "The selected file is not a supported non-empty WAV."
        }
        RandomAccessFile(file, "r").use { wav ->
            fun ascii(size: Int): String {
                val bytes = ByteArray(size)
                wav.readFully(bytes)
                return String(bytes, Charsets.US_ASCII)
            }
            fun u16(): Int = wav.readUnsignedByte() or (wav.readUnsignedByte() shl 8)
            fun u32(): Long =
                wav.readUnsignedByte().toLong() or
                    (wav.readUnsignedByte().toLong() shl 8) or
                    (wav.readUnsignedByte().toLong() shl 16) or
                    (wav.readUnsignedByte().toLong() shl 24)

            val fileLength = wav.length()
            wav.seek(0L)
            require(ascii(4) == "RIFF") { "Unsupported audio: missing RIFF header." }
            require(u32() == fileLength - 8L) { "Malformed WAV: RIFF length does not match the file." }
            require(ascii(4) == "WAVE") { "Unsupported audio: missing WAVE signature." }
            require(ascii(4) == "fmt " && u32() == 16L) {
                "Only canonical PCM WAV files with a 16-byte fmt chunk are supported."
            }
            val encoding = u16()
            val channels = u16()
            val sampleRate = u32()
            val byteRate = u32()
            val blockAlign = u16()
            val bitsPerSample = u16()
            require(encoding == PCM_ENCODING && channels in 1..2 && bitsPerSample == 16) {
                "Only mono/stereo signed 16-bit PCM WAV is supported."
            }
            require(sampleRate in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE) {
                "WAV sample rate is outside the supported 8–192 kHz range."
            }
            val expectedBlockAlign = channels * BYTES_PER_SAMPLE
            require(blockAlign == expectedBlockAlign && byteRate == sampleRate * expectedBlockAlign) {
                "WAV byte rate or block alignment is inconsistent."
            }
            require(ascii(4) == "data") { "Unsupported WAV chunk layout; expected data immediately after fmt." }
            val dataBytes = u32()
            require(dataBytes > 0L && dataBytes % blockAlign == 0L) {
                "WAV payload is empty or not aligned to complete PCM frames."
            }
            require(fileLength == WAV_HEADER_BYTES + dataBytes) {
                "WAV payload length is truncated or contains unsupported trailing data."
            }
            // Compare the exact frame duration before integer-millisecond truncation. Otherwise
            // a file just over four hours could round down to the accepted upper bound.
            require(isWithinMaximumWavDuration(dataBytes, byteRate)) {
                "WAV duration must not exceed 4 hours."
            }
            val duration = dataBytes * 1_000L / byteRate
            require(duration >= 1L) { "WAV duration must be at least 1 ms." }
            return WavInfo(sampleRate.toInt(), channels, duration)
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (read > 0) digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun safeDisplayName(value: String): String =
        value.substringAfterLast('/').substringAfterLast('\\')
            .filterNot { it.isISOControl() }
            .trim()
            .take(MAX_DISPLAY_NAME_LENGTH)
            .ifBlank { "Imported audio" }

    private fun isSafeId(id: String): Boolean = id.matches(Regex("[0-9a-fA-F-]{36}"))

    private data class CopyResult(val byteCount: Long, val sha256: String)
    private data class WavInfo(
        val sampleRateHz: Int,
        val channelCount: Int,
        val durationMillis: Long,
    )

    private companion object {
        const val DIRECTORY_NAME = "imported-audio"
        const val METADATA_NAME = "imported-audio-library.json"
        const val METADATA_SCHEMA_VERSION = 1
        const val COPY_BUFFER_BYTES = 64 * 1024
        const val MAX_IMPORT_BYTES = 512L * 1024L * 1024L
        const val MAX_DURATION_MILLIS = 4L * 60L * 60L * 1_000L
        const val MAX_DISPLAY_NAME_LENGTH = 100
        const val WAV_HEADER_BYTES = 44L
        const val PCM_ENCODING = 1
        const val BYTES_PER_SAMPLE = 2
        const val MIN_SAMPLE_RATE = 8_000L
        const val MAX_SAMPLE_RATE = 192_000L
    }
}

private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }


/** Exact PCM payload-duration bound, evaluated before integer-millisecond truncation. */
internal fun isWithinMaximumWavDuration(dataBytes: Long, byteRate: Long): Boolean {
    if (dataBytes <= 0L || byteRate <= 0L) return false
    return dataBytes <= byteRate * MAX_SUPPORTED_DURATION_SECONDS
}

private const val MAX_SUPPORTED_DURATION_SECONDS = 4L * 60L * 60L
