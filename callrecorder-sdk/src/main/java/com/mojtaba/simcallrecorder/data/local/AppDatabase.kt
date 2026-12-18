package com.mojtaba.simcallrecorder.data.local

import android.util.Log
import androidx.room.Database
import androidx.room.RoomDatabase
import java.io.File
import androidx.sqlite.db.SupportSQLiteDatabase
import com.mojtaba.simcallrecorder.data.local.dao.CallRecordDao
import com.mojtaba.simcallrecorder.data.local.entity.CallRecordEntity
import com.mojtaba.simcallrecorder.recording.FinalizedWavInspector
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter

@Database(
    entities = [CallRecordEntity::class],
    version = 5,
    exportSchema = true,
)
internal abstract class AppDatabase : RoomDatabase() {
    abstract fun callRecordDao(): CallRecordDao

    companion object {
        /** Allows records screens to read while the recording service commits completion metadata. */
        val JOURNAL_MODE = JournalMode.WRITE_AHEAD_LOGGING
    }
}

/**
 * Marks sessions left active by a previous app process as interrupted, then recovers any
 * already-promoted WAV whose complete PCM structure and digest can be verified. This must not
 * run from Activity.onCreate: an Activity can be recreated while a foreground service is writing.
 *
 * Room may invoke onOpen again if its database connection is reopened. Keep the recovery
 * idempotent for the lifetime of this callback (the database is a process singleton).
 */
internal class StaleRecordingRecoveryCallback(
    private val recordingDirectory: File? = null,
) : RoomDatabase.Callback() {
    private val recoveryLock = Any()
    private var recoveryCompleted = false

    private fun cleanupStalePartialFiles(db: SupportSQLiteDatabase) {
        val root = recordingDirectory?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return
        db.query("SELECT filePath FROM call_records WHERE status = 'RECORDING'").use { cursor ->
            val partialFiles = buildList {
                while (cursor.moveToNext()) {
                    val target = runCatching { File(cursor.getString(0)).canonicalFile }.getOrNull()
                        ?: continue
                    if (target.parentFile != root || !target.name.endsWith(".wav")) continue
                    val partial = File(root, target.name + ".part")
                    if (runCatching { partial.canonicalFile.parentFile == root }.getOrDefault(false)) {
                        add(partial)
                    }
                }
            }
            partialFiles.forEach { partial -> runCatching { if (partial.isFile) partial.delete() } }
        }

        // The foreground service forces this database's first open before starting any backend.
        // Therefore every .wav.part present during this one-time process recovery belongs to a
        // previous process, including the crash window before its RECORDING row was inserted.
        root.listFiles()
            .orEmpty()
            .filter {
                it.isFile && (it.name.endsWith(".wav.part") || it.name.endsWith(".wav.sha256.part"))
            }
            .forEach { partial ->
                runCatching {
                    val canonical = partial.canonicalFile
                    if (canonical.parentFile == root && canonical.isFile) canonical.delete()
                }
            }
        // A digest staged before WAV promotion is orphaned if the process died before rename.
        root.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".wav.sha256") }
            .forEach { sidecar ->
                val wav = File(root, sidecar.name.removeSuffix(".sha256"))
                if (!wav.isFile) runCatching { sidecar.delete() }
            }
    }

    /**
     * A finalized WAV is fsynced and atomically promoted before Room completion is committed.
     * If the process died in that narrow window, validate the exact file and reconcile only
     * rows carrying this callback's interruption reason. Invalid/missing files remain hidden.
     */
    private fun recoverPromotedWavs(db: SupportSQLiteDatabase) {
        val root = recordingDirectory?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return
        db.query(
            "SELECT id, filePath, failureReason FROM call_records WHERE status = 'INTERRUPTED'",
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val suppliedPath = cursor.getString(1)
                val previousFailureReason = cursor.getString(2)
                Log.i(
                    RECOVERY_TAG,
                    "RECOVERY_CANDIDATE id=$id failureReasonPresent=${!previousFailureReason.isNullOrBlank()}",
                )
                fun skipped(reason: String) {
                    Log.w(
                        RECOVERY_TAG,
                        "RECOVERY_SKIPPED id=$id reason=$reason " +
                            "failureReasonPresent=${!previousFailureReason.isNullOrBlank()}",
                    )
                }
                val supplied = File(suppliedPath)
                val file = runCatching { supplied.canonicalFile }.getOrNull()
                if (file == null) {
                    skipped("wav_path_resolution_failed")
                    continue
                }
                // Recovery is restricted to direct regular files owned by this app directory.
                if (file.parentFile != root || supplied.name != file.name) {
                    skipped("wav_path_not_owned")
                    continue
                }
                if (!file.isFile) {
                    skipped("wav_missing")
                    continue
                }
                val sidecar = File(root, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
                val canonicalSidecar = runCatching { sidecar.canonicalFile }.getOrNull()
                if (canonicalSidecar == null || canonicalSidecar.parentFile != root ||
                    sidecar.name != canonicalSidecar.name
                ) {
                    skipped("digest_sidecar_path_not_owned")
                    continue
                }
                if (!canonicalSidecar.isFile) {
                    skipped("digest_sidecar_missing")
                    continue
                }
                val expectedSha256 = runCatching {
                    canonicalSidecar.readText(Charsets.US_ASCII).trim()
                }.getOrNull()
                if (expectedSha256 == null || !expectedSha256.matches(Regex("[0-9a-f]{64}"))) {
                    skipped("digest_sidecar_malformed")
                    continue
                }
                val metadata = try {
                    FinalizedWavInspector.inspect(file, expectedSha256)
                } catch (failure: Exception) {
                    skipped("wav_inspection_failed:${failure.javaClass.simpleName}")
                    continue
                }
                db.execSQL(
                    """
                    UPDATE call_records
                    SET durationMillis = ?,
                        dataBytes = ?,
                        sampleRate = ?,
                        channelCount = ?,
                        peakSample = ?,
                        rmsSample = ?,
                        isSilent = ?,
                        fileSha256 = ?,
                        status = 'RECOVERED',
                        failureReason = 'Recovered after interruption; WAV integrity verified'
                    WHERE id = ?
                      AND status = 'INTERRUPTED'
                    """.trimIndent(),
                    arrayOf<Any?>(
                        metadata.durationMillis,
                        metadata.dataBytes,
                        metadata.sampleRateHz,
                        metadata.channelCount,
                        metadata.peakSample,
                        metadata.rmsSample,
                        if (metadata.isSilent) 1 else 0,
                        metadata.sha256,
                        id,
                    ),
                )
                Log.i(RECOVERY_TAG, "RECOVERY_PROMOTED id=$id verifiedSha256=true")
            }
        }
    }

    /** Sidecars are staging records; Room owns the durable digest after commit. */
    private fun cleanupCommittedDigestSidecars(db: SupportSQLiteDatabase) {
        val root = recordingDirectory?.let { runCatching { it.canonicalFile }.getOrNull() } ?: return
        db.query("SELECT filePath FROM call_records WHERE status IN ('COMPLETED', 'RECOVERED')").use { cursor ->
            while (cursor.moveToNext()) {
                val supplied = File(cursor.getString(0))
                val file = runCatching { supplied.canonicalFile }.getOrNull() ?: continue
                if (file.parentFile != root || supplied.name != file.name) continue
                val sidecar = File(root, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
                if (sidecar.isFile) runCatching { sidecar.delete() }
            }
        }
    }

    override fun onOpen(db: SupportSQLiteDatabase) {
        super.onOpen(db)
        synchronized(recoveryLock) {
            Log.i(RECOVERY_TAG, "RECOVERY_ON_OPEN alreadyCompleted=$recoveryCompleted")
            if (!recoveryCompleted) {
                Log.i(RECOVERY_TAG, "RECOVERY_STAGE cleanupStalePartialFiles begin")
                cleanupStalePartialFiles(db)
                Log.i(RECOVERY_TAG, "RECOVERY_STAGE cleanupStalePartialFiles complete")
                db.execSQL(
                    """
                    UPDATE call_records
                    SET status = 'INTERRUPTED',
                        failureReason = '$PROCESS_INTERRUPTED_REASON'
                    WHERE status = 'RECORDING'
                    """.trimIndent(),
                )
                Log.i(RECOVERY_TAG, "RECOVERY_STAGE recoverPromotedWavs begin")
                recoverPromotedWavs(db)
                Log.i(RECOVERY_TAG, "RECOVERY_STAGE recoverPromotedWavs complete")
                cleanupCommittedDigestSidecars(db)
                Log.i(RECOVERY_TAG, "RECOVERY_STAGE cleanupCommittedDigestSidecars complete")
                recoveryCompleted = true
            }
        }
    }

    private companion object {
        const val PROCESS_INTERRUPTED_REASON = "Process stopped before finalization"
        const val RECOVERY_TAG = "StaleRecordingRecovery"
    }
}
