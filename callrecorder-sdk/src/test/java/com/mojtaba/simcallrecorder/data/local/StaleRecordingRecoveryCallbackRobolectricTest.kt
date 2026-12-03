package com.mojtaba.simcallrecorder.data.local

import androidx.room.Room
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter
import java.io.ByteArrayInputStream
import com.mojtaba.simcallrecorder.data.local.entity.CallRecordEntity
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class StaleRecordingRecoveryCallbackRobolectricTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private lateinit var databaseFile: File
    private lateinit var recordingDirectory: File
    private var database: AppDatabase? = null

    @Before
    fun setUp() {
        databaseFile = context.getDatabasePath("stale-recovery-test.db")
        databaseFile.parentFile?.mkdirs()
        databaseFile.delete()
        recordingDirectory = File(context.filesDir, "stale-recovery-recordings").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        database?.close()
        databaseFile.delete()
        recordingDirectory.deleteRecursively()
    }

    @Test
    fun firstOpenMarksPriorSessionsInterruptedAndRemovesOnlyStalePartFiles() = runBlocking {
        val activeWav = File(recordingDirectory, "active.wav")
        val activePart = File(recordingDirectory, "active.wav.part").apply { writeBytes(byteArrayOf(1, 2)) }
        // Models abrupt process death after the WAV header was created and PCM writing began:
        // the header still advertises an empty data chunk while PCM payload bytes are already present.
        val orphanPart = File(recordingDirectory, "orphan.wav.part").apply {
            writeBytes(partialWavFromInterruptedPcmWrite())
        }
        assertTrue(orphanPart.readBytes().let { String(it, 0, 4, Charsets.US_ASCII) == "RIFF" })
        assertFalse(File(recordingDirectory, "orphan.wav").exists())
        val completedPart = File(recordingDirectory, "completed.wav.part").apply { writeBytes(byteArrayOf(5, 6)) }
        val completedWav = File(recordingDirectory, "completed.wav").apply { writeBytes(byteArrayOf(7, 8)) }
        // Models a crash after the temporary file was promoted but before the Room commit.
        val promotedBeforeCommitWav = File(recordingDirectory, "promoted-before-commit.wav")
        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(ByteArray(192_000)),
            promotedBeforeCommitWav,
            sampleRate = 48_000,
            channels = 2,
        )
        // A previously interrupted row can still own a fully promoted, digest-staged WAV.
        // Recovery must trust the verified file + sidecar, not one exact failure-reason string.
        val interruptedWithPromotedWav = File(recordingDirectory, "interrupted-promoted.wav")
        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(ByteArray(192_000)),
            interruptedWithPromotedWav,
            sampleRate = 48_000,
            channels = 2,
        )
        val unrelated = File(recordingDirectory, "notes.txt").apply { writeText("keep") }

        // Seed a database as the previous process would have left it, without recovery callback.
        val previousProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseFile.name,
        ).allowMainThreadQueries().build()
        try {
            previousProcessDatabase.callRecordDao().insert(
                record(activeWav, status = "RECORDING", startedAt = 100L),
            )
            previousProcessDatabase.callRecordDao().insert(
                record(completedWav, status = "COMPLETED", startedAt = 200L),
            )
            previousProcessDatabase.callRecordDao().insert(
                record(promotedBeforeCommitWav, status = "RECORDING", startedAt = 300L),
            )
            previousProcessDatabase.callRecordDao().insert(
                record(interruptedWithPromotedWav, status = "INTERRUPTED", startedAt = 400L)
                    .copy(failureReason = "Service stop interrupted metadata finalization"),
            )
        } finally {
            previousProcessDatabase.close()
        }

        database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .addCallback(StaleRecordingRecoveryCallback(recordingDirectory))
            .build()

        val records = database!!.callRecordDao().observeAll().first()

        assertEquals(4, records.size)
        assertEquals("INTERRUPTED", records.single { it.startedAtEpochMillis == 100L }.status)
        assertEquals("COMPLETED", records.single { it.startedAtEpochMillis == 200L }.status)
        val recovered = records.single { it.startedAtEpochMillis == 300L }
        assertEquals("RECOVERED", recovered.status)
        assertEquals(1_000L, recovered.durationMillis)
        assertEquals(192_000L, recovered.dataBytes)
        assertEquals(48_000, recovered.sampleRate)
        assertEquals(2, recovered.channelCount)
        assertEquals(true, recovered.isSilent)
        assertEquals(64, recovered.fileSha256?.length)
        assertEquals("Recovered after interruption; WAV integrity verified", recovered.failureReason)
        assertFalse(activePart.exists())
        assertFalse(orphanPart.exists())
        assertFalse(completedPart.exists())
        assertTrue(completedWav.exists())
        assertTrue(promotedBeforeCommitWav.exists())
        assertEquals("RIFF", promotedBeforeCommitWav.readBytes().let { String(it, 0, 4, Charsets.US_ASCII) })
        assertFalse(File(recordingDirectory, promotedBeforeCommitWav.name + ".sha256").exists())
        val recoveredInterrupted = records.single { it.startedAtEpochMillis == 400L }
        assertEquals("RECOVERED", recoveredInterrupted.status)
        assertEquals(64, recoveredInterrupted.fileSha256?.length)
        assertEquals("Recovered after interruption; WAV integrity verified", recoveredInterrupted.failureReason)
        assertFalse(File(recordingDirectory, interruptedWithPromotedWav.name + ".sha256").exists())
        assertTrue(interruptedWithPromotedWav.isFile)
        assertTrue(unrelated.exists())
    }

    @Test
    fun recoveryAcceptsPrivateDirectoryAliasesButRejectsFinalComponentSymlinks() = runBlocking {
        val aliasDirectory = File(context.cacheDir, "recordings-private-alias")
        Files.deleteIfExists(aliasDirectory.toPath())
        Files.createSymbolicLink(aliasDirectory.toPath(), recordingDirectory.canonicalFile.toPath())
        try {
            val aliasedWav = File(aliasDirectory, "aliased-promoted.wav")
            WavPcmFileWriter.copyPcm(
                ByteArrayInputStream(ByteArray(32_000)),
                aliasedWav,
                sampleRate = 16_000,
                channels = 1,
            )
            assertTrue(aliasedWav.isFile)
            assertTrue(aliasedWav.absoluteFile != aliasedWav.canonicalFile)
            assertEquals(recordingDirectory.canonicalFile, aliasedWav.canonicalFile.parentFile)

            val symlinkTarget = File(recordingDirectory, "symlink-target.wav")
            WavPcmFileWriter.copyPcm(
                ByteArrayInputStream(ByteArray(32_000)),
                symlinkTarget,
                sampleRate = 16_000,
                channels = 1,
            )
            val finalComponentSymlink = File(recordingDirectory, "final-component-link.wav")
            Files.createSymbolicLink(finalComponentSymlink.toPath(), symlinkTarget.toPath())

            val previousProcessDatabase = Room.databaseBuilder(
                context,
                AppDatabase::class.java,
                databaseFile.name,
            ).allowMainThreadQueries().build()
            try {
                previousProcessDatabase.callRecordDao().insert(
                    record(aliasedWav, status = "INTERRUPTED", startedAt = 500L)
                        .copy(failureReason = "Service stop interrupted metadata finalization"),
                )
                previousProcessDatabase.callRecordDao().insert(
                    record(finalComponentSymlink, status = "INTERRUPTED", startedAt = 600L)
                        .copy(failureReason = "Service stop interrupted metadata finalization"),
                )
            } finally {
                previousProcessDatabase.close()
            }

            database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.name)
                .allowMainThreadQueries()
                .addCallback(StaleRecordingRecoveryCallback(recordingDirectory))
                .build()

            val rows = database!!.callRecordDao().observeAll().first()
            val recovered = rows.single { it.startedAtEpochMillis == 500L }
            val symlinkRow = rows.single { it.startedAtEpochMillis == 600L }
            assertEquals("RECOVERED", recovered.status)
            assertEquals(64, recovered.fileSha256?.length)
            assertTrue(aliasedWav.isFile)
            assertFalse(File(recordingDirectory, aliasedWav.name + ".sha256").exists())

            assertEquals("INTERRUPTED", symlinkRow.status)
            assertTrue(symlinkTarget.isFile)
            assertTrue(File(recordingDirectory, symlinkTarget.name + ".sha256").isFile)
        } finally {
            Files.deleteIfExists(aliasDirectory.toPath())
        }
    }

    @Test
    fun payloadTamperingAfterPromotionPreventsCrashRecovery() = runBlocking {
        val promoted = File(recordingDirectory, "tampered.wav")
        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(ByteArray(192_000)),
            promoted,
            sampleRate = 48_000,
            channels = 2,
        )
        // Preserve the RIFF header and exact byte count while changing a PCM payload byte.
        java.io.RandomAccessFile(promoted, "rw").use { wav ->
            wav.seek(44L)
            wav.write(1)
        }
        val sidecar = File(recordingDirectory, promoted.name + ".sha256")
        assertTrue(sidecar.isFile)

        val previousProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseFile.name,
        ).allowMainThreadQueries().build()
        try {
            previousProcessDatabase.callRecordDao().insert(
                record(promoted, status = "RECORDING", startedAt = 350L),
            )
        } finally {
            previousProcessDatabase.close()
        }

        database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .addCallback(StaleRecordingRecoveryCallback(recordingDirectory))
            .build()

        val row = database!!.callRecordDao().observeAll().first().single()
        assertEquals("INTERRUPTED", row.status)
        assertTrue(promoted.isFile)
        assertTrue(sidecar.isFile)
        assertEquals(null, row.fileSha256)
    }

    @Test
    fun repeatedOpenDoesNotInterruptOrDeleteFilesFromANewSessionInTheSameProcess() = runBlocking {
        val previousWav = File(recordingDirectory, "previous.wav")
        val previousProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseFile.name,
        ).allowMainThreadQueries().build()
        try {
            previousProcessDatabase.callRecordDao().insert(
                record(previousWav, status = "RECORDING", startedAt = 100L),
            )
        } finally {
            previousProcessDatabase.close()
        }

        val callback = StaleRecordingRecoveryCallback(recordingDirectory)
        database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .addCallback(callback)
            .build()

        // First open represents process startup and must recover the previous process.
        assertEquals(
            "INTERRUPTED",
            database!!.callRecordDao().observeAll().first().single().status,
        )

        // A new capture begins later in this same process.
        val newSessionWav = File(recordingDirectory, "new-session.wav")
        val newSessionPart = File(recordingDirectory, "new-session.wav.part")
            .apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val newSessionId = database!!.callRecordDao().insert(
            record(newSessionWav, status = "RECORDING", startedAt = 200L),
        )

        // Room may call onOpen again after reopening its connection. Recovery must stay
        // process-scoped: it must not classify this live session as stale or delete its part.
        callback.onOpen(database!!.openHelper.writableDatabase)

        assertEquals("RECORDING", database!!.callRecordDao().findById(newSessionId)?.status)
        assertTrue(newSessionPart.exists())
    }

    @Test
    fun concurrentRecoveryAndNewCaptureCannotDeleteOrInterruptTheNewSession() {
        val staleWav = File(recordingDirectory, "stale.wav")
        val stalePart = File(recordingDirectory, "stale.wav.part").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val previousProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseFile.name,
        ).allowMainThreadQueries().build()
        try {
            runBlocking {
                previousProcessDatabase.callRecordDao().insert(
                    record(staleWav, status = "RECORDING", startedAt = 100L),
                )
            }
        } finally {
            previousProcessDatabase.close()
        }

        database = Room.databaseBuilder(context, AppDatabase::class.java, databaseFile.name)
            .allowMainThreadQueries()
            .addCallback(StaleRecordingRecoveryCallback(recordingDirectory))
            .build()

        val executor = Executors.newFixedThreadPool(2)
        val ready = CountDownLatch(2)
        val start = CountDownLatch(1)
        val newPart = File(recordingDirectory, "new-session.wav.part")
        try {
            val recovery = executor.submit<Int> {
                runBlocking {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    database!!.callRecordDao().countAll()
                }
            }
            val capture = executor.submit<Long> {
                runBlocking {
                    ready.countDown()
                    check(start.await(5, TimeUnit.SECONDS))
                    // This is the service's prepareForCapture() barrier. A backend may only create
                    // its temporary PCM file after this database open/recovery operation returns.
                    database!!.callRecordDao().countAll()
                    newPart.writeBytes(byteArrayOf(4, 5, 6))
                    database!!.callRecordDao().insert(
                        record(File(recordingDirectory, "new-session.wav"), status = "RECORDING", startedAt = 200L),
                    )
                }
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS))
            start.countDown()
            recovery.get(10, TimeUnit.SECONDS)
            val newRecordId = capture.get(10, TimeUnit.SECONDS)

            val records = runBlocking { database!!.callRecordDao().observeAll().first() }
            assertEquals("INTERRUPTED", records.single { it.startedAtEpochMillis == 100L }.status)
            assertEquals("RECORDING", records.single { it.id == newRecordId }.status)
            assertFalse(stalePart.exists())
            assertTrue(newPart.exists())
        } finally {
            executor.shutdownNow()
        }
    }

    private fun partialWavFromInterruptedPcmWrite() = byteArrayOf(
        0x52, 0x49, 0x46, 0x46, 0x24, 0, 0, 0,
        0x57, 0x41, 0x56, 0x45,
        0x66, 0x6d, 0x74, 0x20, 0x10, 0, 0, 0,
        0x01, 0, 0x01, 0,
        0x80.toByte(), 0x3e, 0, 0, 0, 0x7d, 0, 0,
        0x02, 0, 0x10, 0,
        0x64, 0x61, 0x74, 0x61, 0, 0, 0, 0,
        0x01, 0,
    )

    private fun record(file: File, status: String, startedAt: Long) = CallRecordEntity(
        startedAtEpochMillis = startedAt,
        durationMillis = if (status == "COMPLETED") 1_000L else null,
        phoneNumber = null,
        simSlotIndex = 0,
        filePath = file.absolutePath,
        recordingMode = "SPEAKERPHONE_MIC",
        audioSource = "MIC",
        sampleRate = 16_000,
        channelCount = 1,
        dataBytes = 0L,
        peakSample = 0,
        rmsSample = 0,
        isSilent = null,
        status = status,
        failureReason = null,
    )
}
