package com.mojtaba.simcallrecorder.data.repository

import android.content.Context
import android.util.Log
import com.mojtaba.simcallrecorder.data.local.dao.CallRecordDao
import com.mojtaba.simcallrecorder.data.local.entity.CallRecordEntity
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordCompletion
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import com.mojtaba.simcallrecorder.domain.repository.CallRecordRepository
import com.mojtaba.simcallrecorder.recording.FinalizedWavInspector
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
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
        require(
            record.simSlotIndex >= 0 ||
                (record.simSlotIndex == -1 && record.recordingMode in setOf("EXTERNAL_PROVIDER", "SPEAKERPHONE_MIC")),
        ) {
            "A valid SIM slot is required for call-associated recordings; manual acoustic and external-provider recordings use the explicit -1 sentinel."
        }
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
        val sidecar = File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
        val expectedDigest = if (sidecar.exists()) {
            runCatching { sidecar.readText(Charsets.US_ASCII).trim() }.getOrNull()
                ?: return@withContext false
        } else {
            null // Legacy WAVs finalized before the sidecar protocol remain readable.
        }
        val metadata = runCatching {
            FinalizedWavInspector.inspect(file, expectedDigest)
        }.getOrNull() ?: return@withContext false
        if (metadata.sampleRateHz != record.sampleRate ||
            metadata.channelCount != record.channelCount ||
            metadata.dataBytes != completion.dataBytes ||
            metadata.peakSample != completion.peakSample ||
            metadata.rmsSample != completion.rmsSample ||
            metadata.isSilent != completion.isSilent
        ) return@withContext false

        val updated = dao.markCompleted(
            recordId = recordId,
            durationMillis = metadata.durationMillis,
            dataBytes = metadata.dataBytes,
            peakSample = metadata.peakSample,
            rmsSample = metadata.rmsSample,
            isSilent = metadata.isSilent,
            fileSha256 = metadata.sha256,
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

    override suspend fun openVerifiedRecording(recordId: Long): InputStream? = withContext(Dispatchers.IO) {
        val record = dao.findById(recordId) ?: return@withContext null
        if (record.status !in setOf("COMPLETED", "RECOVERED")) return@withContext null
        val expectedDigest = record.fileSha256
            ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
            ?: return@withContext null
        val file = resolvePrivateRecordingPath(record.filePath)
            ?.takeIf { it.isFile && it.extension.equals("wav", ignoreCase = true) }
            ?: return@withContext null
        val metadata = runCatching { FinalizedWavInspector.inspect(file, expectedDigest) }.getOrNull()
            ?: return@withContext null
        if (metadata.sha256 != expectedDigest) return@withContext null
        file.inputStream()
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
        Log.i("CaptureRecoveryBarrier", "PREPARE_FOR_CAPTURE begin")
        // The Room open callback recovers stale rows and abandoned .part files. A process can
        // still die after WAV promotion but before its Room insert commits; reconcile that gap.
        val referencedPaths = dao.getAllFilePaths()
            .mapNotNull(::resolvePrivateRecordingPath)
            .map { it.absolutePath }
            .toSet()
        Log.i("CaptureRecoveryBarrier", "PREPARE_FOR_CAPTURE database_paths_loaded count=${referencedPaths.size}")
        val directory = recordingDirectory().canonicalFile
        val candidates = directory.listFiles().orEmpty()
        Log.i("CaptureRecoveryBarrier", "PREPARE_FOR_CAPTURE directory_scanned count=${candidates.size}")
        candidates.forEach { candidate ->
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
        Log.i("CaptureRecoveryBarrier", "PREPARE_FOR_CAPTURE complete")
        Unit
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

    private companion object {
        const val STATUS_RECORDING = "RECORDING"
        const val STATUS_FAILED = "FAILED"
        const val MAX_FAILURE_REASON_LENGTH = 500
        const val MAX_DIAGNOSTIC_EVENT_LENGTH = 500
    }
}
