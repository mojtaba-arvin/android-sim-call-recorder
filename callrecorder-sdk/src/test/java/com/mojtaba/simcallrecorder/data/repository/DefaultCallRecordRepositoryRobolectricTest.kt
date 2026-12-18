package com.mojtaba.simcallrecorder.data.repository

import androidx.room.Room
import com.mojtaba.simcallrecorder.data.local.AppDatabase
import com.mojtaba.simcallrecorder.data.local.StaleRecordingRecoveryCallback
import com.mojtaba.simcallrecorder.data.local.MIGRATION_1_2
import com.mojtaba.simcallrecorder.data.local.MIGRATION_2_3
import com.mojtaba.simcallrecorder.data.local.MIGRATION_3_4
import com.mojtaba.simcallrecorder.data.local.MIGRATION_4_5
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordCompletion
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DefaultCallRecordRepositoryRobolectricTest {
    private lateinit var database: AppDatabase
    private lateinit var repository: DefaultCallRecordRepository
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun createDatabase() {
        database = Room.inMemoryDatabaseBuilder(
            context,
            AppDatabase::class.java,
        ).allowMainThreadQueries().addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
        repository = DefaultCallRecordRepository(database.callRecordDao(), context)
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun createsCompletesFiltersAndDeletesPrivateRecording() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "repository-test.wav")
        val pcm = ByteArray(192_000).also { bytes ->
            for (index in bytes.indices step 2) bytes[index] = 120
            bytes[0] = 0x84.toByte()
            bytes[1] = 0x03
        }
        val capture = WavPcmFileWriter.copyPcm(ByteArrayInputStream(pcm), audio, 48_000, 2)
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 1,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
                captureProfile = "api=35; device=Test Emulator; recordAudio=true",
            ),
        )
        assertTrue(repository.appendCaptureDiagnostic(id, "[1000] session=7; clientSilenced=false"))
        assertTrue(repository.appendCaptureDiagnostic(id, "[2000] session=7; clientSilenced=true"))

        assertTrue(
            repository.completeRecording(
                id,
                CallRecordCompletion(
                    durationMillis = 2_500L, // Session elapsed time is not the WAV payload duration.
                    dataBytes = capture.dataBytes,
                    peakSample = capture.peakSample,
                    rmsSample = capture.rmsSample,
                    isSilent = capture.isSilent,
                ),
            ),
        )
        val results = repository.observeRecords(
            CallRecordFilter(simSlotIndex = 1, query = "VOICE_CALL"),
        ).first()

        assertEquals(1, results.size)
        assertEquals("COMPLETED", results.single().status)
        assertEquals(1_000L, results.single().durationMillis)
        assertEquals("api=35; device=Test Emulator; recordAudio=true", results.single().captureProfile)
        assertEquals("[1000] session=7; clientSilenced=false\n[2000] session=7; clientSilenced=true", results.single().captureDiagnostics)
        assertFalse(results.single().isSilent ?: true)

        val verifiedStream = repository.openVerifiedRecording(id)
        assertNotNull(verifiedStream)
        val verifiedBytes = verifiedStream!!.use { it.readBytes() }
        assertEquals("RIFF", String(verifiedBytes, 0, 4, Charsets.US_ASCII))
        assertEquals(results.single().fileSha256, java.security.MessageDigest.getInstance("SHA-256")
            .digest(verifiedBytes).joinToString("") { "%02x".format(it) })
        assertEquals(null, repository.openVerifiedRecording(id + 99_999L))

        assertTrue(repository.deleteRecording(id))
        assertFalse(audio.exists())
        assertEquals(0, repository.countRecordings())
    }

    @Test
    fun manualAcousticRecordingCanPersistWithoutInventingASimSlot() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "manual-acoustic-recording.wav")
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = -1,
                filePath = audio.absolutePath,
                recordingMode = "SPEAKERPHONE_MIC",
                audioSource = "MIC",
                sampleRate = 16_000,
                channelCount = 1,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )

        assertEquals(-1, database.callRecordDao().findById(id)?.simSlotIndex)
    }

    @Test
    fun refusesToCompleteWhenFinalizedWavIsMissingOrMalformed() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "invalid-finalization.wav")
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )
        val completion = CallRecordCompletion(
            durationMillis = 1_000L,
            dataBytes = 4L,
            peakSample = 2,
            rmsSample = 1,
            isSilent = false,
        )

        assertFalse(repository.completeRecording(id, completion))
        assertEquals("RECORDING", database.callRecordDao().findById(id)?.status)

        audio.writeBytes(ByteArray(48))
        assertFalse(repository.completeRecording(id, completion))
        assertEquals("RECORDING", database.callRecordDao().findById(id)?.status)
    }

    @Test
    fun rejectsValidWavWhenItsFormatDoesNotMatchPersistedCaptureMetadata() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "metadata-mismatch.wav")
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )
        val completion = CallRecordCompletion(
            durationMillis = 1_000L,
            dataBytes = 4L,
            peakSample = 2,
            rmsSample = 1,
            isSilent = false,
        )

        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(byteArrayOf(1, 0, 2, 0)),
            audio,
            sampleRate = 44_100,
            channels = 2,
        )
        assertFalse(repository.completeRecording(id, completion))

        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(byteArrayOf(1, 0)),
            audio,
            sampleRate = 48_000,
            channels = 1,
        )
        assertFalse(repository.completeRecording(id, completion))

        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(byteArrayOf(1, 0, 2, 0)),
            audio,
            sampleRate = 48_000,
            channels = 2,
        )
        assertTrue(repository.completeRecording(id, completion))
        assertEquals("COMPLETED", database.callRecordDao().findById(id)?.status)
    }

    @Test
    fun rejectsCorruptedRiffAndDataChunkLengths() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "corrupt-header.wav")
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )
        val completion = CallRecordCompletion(
            durationMillis = 1_000L,
            dataBytes = 4L,
            peakSample = 2,
            rmsSample = 1,
            isSilent = false,
        )
        fun writeValidWav() {
            WavPcmFileWriter.copyPcm(
                ByteArrayInputStream(byteArrayOf(1, 0, 2, 0)),
                audio,
                sampleRate = 48_000,
                channels = 2,
            )
        }

        writeValidWav()
        java.io.RandomAccessFile(audio, "rw").use { file ->
            file.seek(0L)
            file.write("NOPE".toByteArray(Charsets.US_ASCII))
        }
        assertFalse(repository.completeRecording(id, completion))

        writeValidWav()
        java.io.RandomAccessFile(audio, "rw").use { file ->
            file.seek(40L)
            file.write(byteArrayOf(8, 0, 0, 0))
        }
        assertFalse(repository.completeRecording(id, completion))
        assertEquals("RECORDING", database.callRecordDao().findById(id)?.status)
    }

    @Test
    fun refusesCompletionWhenPayloadChangesAfterWriterDigestWasStaged() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "tampered-before-commit.wav")
        val capture = WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(byteArrayOf(1, 0, 2, 0)),
            audio,
            sampleRate = 48_000,
            channels = 2,
        )
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )
        java.io.RandomAccessFile(audio, "rw").use { file ->
            file.seek(44L)
            file.write(9)
        }

        assertFalse(
            repository.completeRecording(
                id,
                CallRecordCompletion(
                    durationMillis = 1_000L,
                    dataBytes = capture.dataBytes,
                    peakSample = capture.peakSample,
                    rmsSample = capture.rmsSample,
                    isSilent = capture.isSilent,
                ),
            ),
        )
        assertEquals("RECORDING", database.callRecordDao().findById(id)?.status)
        assertTrue(File(folder, audio.name + ".sha256").isFile)
    }

    @Test
    fun activeRecordingCannotBeDeletedWhileCaptureMayStillBeWriting() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val audio = File(folder, "active.wav").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val id = repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = audio.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )

        assertFalse(repository.deleteRecording(id))
        assertTrue(audio.exists())
        assertEquals("RECORDING", database.callRecordDao().findById(id)?.status)
    }

    @Test
    fun rejectsPathsOutsideThePrivateRecordingDirectory() = runBlocking {
        val failure = runCatching {
            repository.createActiveRecording(
                CallRecord(
                    startedAtEpochMillis = 100_000L,
                    durationMillis = null,
                    phoneNumber = null,
                    simSlotIndex = 0,
                    filePath = File(context.cacheDir, "outside.wav").absolutePath,
                    recordingMode = "SHIZUKU_VOICE_CALL",
                    audioSource = "VOICE_CALL",
                    sampleRate = 48_000,
                    channelCount = 2,
                    dataBytes = 0L,
                    peakSample = 0,
                    rmsSample = 0,
                    isSilent = null,
                    status = "RECORDING",
                    failureReason = null,
                ),
            )
        }.exceptionOrNull()

        assertTrue(failure is IllegalArgumentException)
        assertEquals(0, repository.countRecordings())
    }

    @Test
    fun storageLimitDeletesOldestCompletedFilesOnly() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val oldestFile = File(folder, "oldest.wav")
        val newestFile = File(folder, "newest.wav")
        val oldestCapture = WavPcmFileWriter.copyPcm(ByteArrayInputStream(ByteArray(4) { 1 }), oldestFile, 48_000, 2)
        val newestCapture = WavPcmFileWriter.copyPcm(ByteArrayInputStream(ByteArray(8) { 2 }), newestFile, 48_000, 2)

        suspend fun createCompleted(file: File, start: Long, capture: com.mojtaba.simcallrecorder.recording.WavCaptureResult): Long {
            val id = repository.createActiveRecording(
                CallRecord(
                    startedAtEpochMillis = start,
                    durationMillis = null,
                    phoneNumber = null,
                    simSlotIndex = 0,
                    filePath = file.absolutePath,
                    recordingMode = "SHIZUKU_VOICE_CALL",
                    audioSource = "VOICE_CALL",
                    sampleRate = 48_000,
                    channelCount = 2,
                    dataBytes = 0,
                    peakSample = 0,
                    rmsSample = 0,
                    isSilent = null,
                    status = "RECORDING",
                    failureReason = null,
                ),
            )
            assertTrue(
                repository.completeRecording(
                    id,
                    CallRecordCompletion(
                        durationMillis = 1_000,
                        dataBytes = capture.dataBytes,
                        peakSample = capture.peakSample,
                        rmsSample = capture.rmsSample,
                        isSilent = capture.isSilent,
                    ),
                ),
            )
            return id
        }

        val oldestId = createCompleted(oldestFile, 1_000L, oldestCapture)
        val newestId = createCompleted(newestFile, 2_000L, newestCapture)

        assertEquals(1, repository.enforceStorageLimit(newestFile.length()))
        assertFalse(oldestFile.exists())
        assertTrue(newestFile.exists())
        assertEquals(null, database.callRecordDao().findById(oldestId))
        assertEquals("COMPLETED", database.callRecordDao().findById(newestId)?.status)
    }

    @Test
    fun prepareForCaptureRunsFirstOpenRecoveryBeforeAnewSessionCanStart() = runBlocking {
        val databaseName = "process-recovery-test.db"
        val databaseFile = context.getDatabasePath(databaseName)
        databaseFile.delete()
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val promotedWav = File(folder, "promoted-before-commit.wav")
        WavPcmFileWriter.copyPcm(
            ByteArrayInputStream(byteArrayOf(1, 0, 2, 0)),
            promotedWav,
            sampleRate = 48_000,
            channels = 2,
        )
        val orphanPart = File(folder, "orphan-from-crash.wav.part")
            .apply { writeBytes(byteArrayOf(3, 4, 5)) }

        val previousProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseName,
        ).allowMainThreadQueries().addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5).build()
        val previousProcessRepository = DefaultCallRecordRepository(
            previousProcessDatabase.callRecordDao(),
            context,
        )
        val staleId = previousProcessRepository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 10L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = promotedWav.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )
        previousProcessDatabase.close()

        val currentProcessDatabase = Room.databaseBuilder(
            context,
            AppDatabase::class.java,
            databaseName,
        )
            .allowMainThreadQueries()
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
            .addCallback(StaleRecordingRecoveryCallback(folder))
            .build()
        try {
            val currentProcessRepository = DefaultCallRecordRepository(
                currentProcessDatabase.callRecordDao(),
                context,
            )

            // This is the same barrier the foreground service awaits before creating a backend.
            currentProcessRepository.prepareForCapture()

            val recovered = currentProcessDatabase.callRecordDao().findById(staleId)
            assertEquals("RECOVERED", recovered?.status)
            assertEquals(64, recovered?.fileSha256?.length)
            assertFalse(File(folder, promotedWav.name + ".sha256").exists())
            assertTrue("A promoted WAV must survive the Room-commit crash window.", promotedWav.isFile)
            assertEquals("RIFF", promotedWav.readBytes().let { String(it, 0, 4, Charsets.US_ASCII) })
            assertFalse("An orphaned partial WAV from the old process must be removed.", orphanPart.exists())

            // Re-entry in the same process must not classify a new session as stale.
            val livePart = File(folder, "live-session.wav.part").apply { writeBytes(byteArrayOf(6, 7)) }
            val liveId = currentProcessRepository.createActiveRecording(
                CallRecord(
                    startedAtEpochMillis = 20L,
                    durationMillis = null,
                    phoneNumber = null,
                    simSlotIndex = 0,
                    filePath = File(folder, "live-session.wav").absolutePath,
                    recordingMode = "SPEAKERPHONE_MIC",
                    audioSource = "MIC",
                    sampleRate = 16_000,
                    channelCount = 1,
                    dataBytes = 0,
                    peakSample = 0,
                    rmsSample = 0,
                    isSilent = null,
                    status = "RECORDING",
                    failureReason = null,
                ),
            )
            currentProcessRepository.prepareForCapture()

            assertEquals("RECORDING", currentProcessDatabase.callRecordDao().findById(liveId)?.status)
            assertTrue("Same-process recovery re-entry must preserve the live partial file.", livePart.exists())
        } finally {
            currentProcessDatabase.close()
            databaseFile.delete()
        }
    }

    @Test
    fun prepareForCaptureRemovesOnlyUnreferencedFinalWavs() = runBlocking {
        val folder = File(context.filesDir, "recordings").apply { mkdirs() }
        val referencedWav = File(folder, "active-session.wav").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        val orphanWav = File(folder, "orphan-after-room-insert-race.WAV").apply {
            writeBytes(byteArrayOf(4, 5, 6))
        }
        val unrelatedFile = File(folder, "operator-notes.txt").apply {
            writeText("must not be removed by recording recovery")
        }
        val nestedDirectory = File(folder, "exports").apply { mkdirs() }
        val nestedWav = File(nestedDirectory, "nested.wav").apply {
            writeBytes(byteArrayOf(7, 8, 9))
        }

        repository.createActiveRecording(
            CallRecord(
                startedAtEpochMillis = 100_000L,
                durationMillis = null,
                phoneNumber = null,
                simSlotIndex = 0,
                filePath = referencedWav.absolutePath,
                recordingMode = "SHIZUKU_VOICE_CALL",
                audioSource = "VOICE_CALL",
                sampleRate = 48_000,
                channelCount = 2,
                dataBytes = 0L,
                peakSample = 0,
                rmsSample = 0,
                isSilent = null,
                status = "RECORDING",
                failureReason = null,
            ),
        )

        repository.prepareForCapture()

        assertTrue("Every Room-referenced WAV must be preserved, including active rows.", referencedWav.exists())
        assertFalse("A promoted WAV with no Room row is an orphan and must be removed.", orphanWav.exists())
        assertTrue("Recovery must not delete unrelated files.", unrelatedFile.exists())
        assertTrue("Recovery must not recurse into unrelated subdirectories.", nestedWav.exists())
    }

}
