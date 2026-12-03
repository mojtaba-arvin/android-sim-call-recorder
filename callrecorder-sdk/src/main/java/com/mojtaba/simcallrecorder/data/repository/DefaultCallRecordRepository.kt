package com.mojtaba.simcallrecorder.data.repository

import android.content.Context
import com.mojtaba.simcallrecorder.data.local.dao.CallRecordDao
import com.mojtaba.simcallrecorder.data.local.entity.CallRecordEntity
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordCompletion
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import com.mojtaba.simcallrecorder.domain.repository.CallRecordRepository
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class DefaultCallRecordRepository @Inject constructor(
    private val dao: CallRecordDao,
    @ApplicationContext private val context: Context,
) : CallRecordRepository {

    override fun observeRecords(filter: CallRecordFilter): Flow<List<CallRecord>> =
        dao.observeFiltered(
            simSlotIndex = filter.simSlotIndex,
            fromEpochMillis = filter.fromEpochMillis,
            toEpochMillisExclusive = filter.toEpochMillisExclusive,
            query = filter.query.trim(),
        ).map { entities -> entities.map { it.toDomain() } }
            .flowOn(Dispatchers.IO)

    override suspend fun createActiveRecording(record: CallRecord): Long = withContext(Dispatchers.IO) {
        require(record.status == STATUS_RECORDING) { "A new record must start in RECORDING state." }
        require(record.durationMillis == null) { "An active recording must not have a finalized duration." }
        require(record.simSlotIndex >= 0) { "A valid SIM slot is required." }
        requirePrivateRecordingPath(record.filePath)
        dao.insert(record.toEntity())
    }

    override suspend fun appendCaptureDiagnostic(recordId: Long, diagnostic: String): Boolean =
        withContext(Dispatchers.IO) {
            dao.appendCaptureDiagnostic(recordId, diagnostic.take(MAX_DIAGNOSTIC_EVENT_LENGTH)) == 1
        }

    override suspend fun completeRecording(
        recordId: Long,
        completion: CallRecordCompletion,
    ): Boolean = withContext(Dispatchers.IO) {
        require(completion.durationMillis >= 0L) { "Recording duration cannot be negative." }
        require(completion.dataBytes > 0L) { "An empty audio file cannot be marked completed." }
        val record = dao.findById(recordId) ?: return@withContext false
        if (record.status != STATUS_RECORDING) return@withContext false
        val file = resolvePrivateRecordingPath(record.filePath) ?: return@withContext false
        if (!isValidFinalizedWav(file, record.sampleRate, record.channelCount, completion.dataBytes)) {
            return@withContext false
        }
        val digest = sha256(file)
        val sidecar = File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
        if (sidecar.exists()) {
            val expected = runCatching { sidecar.readText(Charsets.US_ASCII).trim() }.getOrNull()
                ?: return@withContext false
            if (expected != digest) return@withContext false
        }
        val updated = dao.markCompleted(
            recordId = recordId,
            durationMillis = completion.durationMillis,
            dataBytes = completion.dataBytes,
            peakSample = completion.peakSample,
            rmsSample = completion.rmsSample,
            isSilent = completion.isSilent,
            fileSha256 = digest,
        ) == 1
        if (updated && sidecar.exists()) runCatching { sidecar.delete() }
        updated
    }

    override suspend fun markRecordingFailed(recordId: Long, reason: String): Boolean =
        withContext(Dispatchers.IO) {
            dao.updateActiveStatus(recordId, STATUS_FAILED, reason.take(MAX_FAILURE_REASON_LENGTH)) == 1
        }

    override suspend fun deleteRecording(recordId: Long): Boolean = withContext(Dispatchers.IO) {
        val entity = dao.findById(recordId) ?: return@withContext false
        // The player screen can be opened for an active session; never unlink a file while
        // the capture backend may still be writing it.
        if (entity.status == STATUS_RECORDING) return@withContext false
        val file = resolvePrivateRecordingPath(entity.filePath)
        if (file != null) {
            val partial = File(file.parentFile, file.name + ".part")
            if (file.exists() && !file.delete()) return@withContext false
            runCatching { File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX).delete() }
            if (partial.exists() && !partial.delete()) return@withContext false
        }
        dao.deleteById(recordId) == 1
    }

    override suspend fun enforceStorageLimit(maxBytes: Long): Int = withContext(Dispatchers.IO) {
        require(maxBytes > 0L) { "Storage limit must be positive." }
        val completed = dao.getOldestCompleted()
        var usedBytes = completed.sumOf { record ->
            resolvePrivateRecordingPath(record.filePath)?.takeIf { it.isFile }?.length() ?: 0L
        }
        var removed = 0
        for (record in completed) {
            if (usedBytes <= maxBytes) break
            val file = resolvePrivateRecordingPath(record.filePath) ?: continue
            val size = if (file.isFile) file.length() else 0L
            if (file.exists() && !file.delete()) continue
            runCatching { File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX).delete() }
            if (dao.deleteById(record.id) == 1) {
                usedBytes = (usedBytes - size).coerceAtLeast(0L)
                removed++
            }
        }
        removed
    }

    override suspend fun countRecordings(): Int = withContext(Dispatchers.IO) {
        dao.countAll()
    }

    override suspend fun prepareForCapture() = withContext(Dispatchers.IO) {
        // The Room open callback recovers stale rows and abandoned .part files. A process can
        // still die after WAV promotion but before its Room insert commits; reconcile that gap.
        val referencedPaths = dao.getAllFilePaths()
            .mapNotNull(::resolvePrivateRecordingPath)
            .map { it.absolutePath }
            .toSet()
        val directory = recordingDirectory().canonicalFile
        directory.listFiles().orEmpty().forEach { candidate ->
            // Do not follow symlinks: recovery may only remove direct, app-owned WAV entries.
            if (candidate.absoluteFile != candidate.canonicalFile) return@forEach
            val file = resolvePrivateRecordingPath(candidate.absolutePath) ?: return@forEach
            if (!file.isFile || !file.extension.equals("wav", ignoreCase = true)) return@forEach
            if (file.absolutePath !in referencedPaths) {
                // Best effort. A failed unlink must not mutate Room state or block capture.
                if (file.delete()) {
                    runCatching { File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX).delete() }
                }
            }
        }
    }

    private fun requirePrivateRecordingPath(path: String) {
        val target = File(path).canonicalFile
        val root = recordingDirectory().canonicalFile
        require(target.parentFile == root) {
            "Recording files must be stored directly inside the app-private recordings directory."
        }
    }

    private fun resolvePrivateRecordingPath(path: String): File? = runCatching {
        val root = recordingDirectory().canonicalFile
        val supplied = File(path)
        val target = if (supplied.isAbsolute) supplied.canonicalFile else File(root, path).canonicalFile
        target.takeIf { it.parentFile == root }
    }.getOrNull()

    /**
     * Accept only the canonical PCM WAV emitted by WavPcmFileWriter. A non-empty file is not
     * sufficient: a process death or storage failure can leave a truncated header or payload.
     */
    private fun isValidFinalizedWav(
        file: File,
        expectedSampleRate: Int,
        expectedChannels: Int,
        expectedDataBytes: Long,
    ): Boolean {
        return runCatching {
            if (!file.isFile || expectedSampleRate <= 0 || expectedChannels !in 1..2) {
                return@runCatching false
            }
            RandomAccessFile(file, "r").use { wav ->
                val length = wav.length()
                val blockAlign = expectedChannels * BYTES_PER_SAMPLE
                if (expectedDataBytes <= 0L ||
                    expectedDataBytes % blockAlign != 0L ||
                    length != WAV_HEADER_BYTES + expectedDataBytes
                ) return@use false

                fun readAscii(size: Int): String {
                    val bytes = ByteArray(size)
                    wav.readFully(bytes)
                    return String(bytes, Charsets.US_ASCII)
                }
                fun readU16(): Int = wav.readUnsignedByte() or (wav.readUnsignedByte() shl 8)
                fun readU32(): Long =
                    wav.readUnsignedByte().toLong() or
                        (wav.readUnsignedByte().toLong() shl 8) or
                        (wav.readUnsignedByte().toLong() shl 16) or
                        (wav.readUnsignedByte().toLong() shl 24)

                wav.seek(0L)
                if (readAscii(4) != "RIFF" || readU32() != length - 8L || readAscii(4) != "WAVE") {
                    return@use false
                }
                if (readAscii(4) != "fmt " || readU32() != 16L) return@use false
                val audioFormat = readU16()
                val channels = readU16()
                val sampleRate = readU32()
                val byteRate = readU32()
                val actualBlockAlign = readU16()
                val bitsPerSample = readU16()
                if (audioFormat != PCM_FORMAT ||
                    channels != expectedChannels ||
                    sampleRate != expectedSampleRate.toLong() ||
                    byteRate != expectedSampleRate.toLong() * blockAlign ||
                    actualBlockAlign != blockAlign ||
                    bitsPerSample != BITS_PER_SAMPLE ||
                    readAscii(4) != "data" ||
                    readU32() != expectedDataBytes
                ) return@use false
                true
            }
        }.getOrDefault(false)
    }

    private fun recordingDirectory(): File = File(context.filesDir, "recordings")

    private fun CallRecord.toEntity() = CallRecordEntity(
        id = id,
        startedAtEpochMillis = startedAtEpochMillis,
        durationMillis = durationMillis,
        phoneNumber = phoneNumber,
        simSlotIndex = simSlotIndex,
        filePath = filePath,
        recordingMode = recordingMode,
        audioSource = audioSource,
        sampleRate = sampleRate,
        channelCount = channelCount,
        dataBytes = dataBytes,
        peakSample = peakSample,
        rmsSample = rmsSample,
        isSilent = isSilent,
        status = status,
        failureReason = failureReason,
        captureProfile = captureProfile,
        captureDiagnostics = captureDiagnostics,
        fallbackReason = fallbackReason,
        fileSha256 = fileSha256,
    )

    private fun CallRecordEntity.toDomain() = CallRecord(
        id = id,
        startedAtEpochMillis = startedAtEpochMillis,
        durationMillis = durationMillis,
        phoneNumber = phoneNumber,
        simSlotIndex = simSlotIndex,
        filePath = filePath,
        recordingMode = recordingMode,
        audioSource = audioSource,
        sampleRate = sampleRate,
        channelCount = channelCount,
        dataBytes = dataBytes,
        peakSample = peakSample,
        rmsSample = rmsSample,
        isSilent = isSilent,
        status = status,
        failureReason = failureReason,
        captureProfile = captureProfile,
        captureDiagnostics = captureDiagnostics,
        fallbackReason = fallbackReason,
        fileSha256 = fileSha256,
    )

    private fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val STATUS_RECORDING = "RECORDING"
        const val STATUS_FAILED = "FAILED"
        const val MAX_FAILURE_REASON_LENGTH = 500
        const val MAX_DIAGNOSTIC_EVENT_LENGTH = 500
        const val BYTES_PER_SAMPLE = 2
        const val BITS_PER_SAMPLE = 16
        const val PCM_FORMAT = 1
        const val WAV_HEADER_BYTES = 44L
    }
}
