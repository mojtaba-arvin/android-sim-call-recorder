package com.mojtaba.simcallrecorder.library

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ImportedAudioStoreTest {
    @Before
    fun clearPrivateLibraryBetweenTests() {
        val filesDir = RuntimeEnvironment.getApplication().filesDir
        File(filesDir, "imported-audio").deleteRecursively()
        listOf(
            "imported-audio-library.json",
            "imported-audio-library.json.bak",
            "imported-audio-library.json.new",
        ).forEach { File(filesDir, it).delete() }
    }

    @Test
    fun importsValidatedPcmWavIntoPrivateLibraryWithVerifiedDigest() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir) { 1234L }
        val bytes = pcmWav()
        val item = store.importFromStream(ByteArrayInputStream(bytes), "voice note.wav")
        assertEquals(ImportedAudioOrigin.USER_SELECTED_DOCUMENT, item.origin)
        assertEquals("voice note.wav", item.displayName)
        assertEquals(bytes.size.toLong(), item.byteCount)
        assertEquals(16_000, item.sampleRateHz)
        assertEquals(1, item.channelCount)
        assertEquals(1L, item.durationMillis)
        assertEquals(64, item.sha256.length)
        assertEquals(item, store.list().single())
        assertNotNull(store.fileFor(item.id))
    }

    @Test
    fun identicalImportsAndDuplicateNamesRemainSeparateWithoutOverwriting() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val first = store.importFromStream(ByteArrayInputStream(pcmWav()), "same name.wav")
        val second = store.importFromStream(ByteArrayInputStream(pcmWav()), "same name.wav")

        assertNotEquals(first.id, second.id)
        assertEquals(first.displayName, second.displayName)
        assertEquals(first.sha256, second.sha256)
        assertEquals(2, store.list().size)
        assertNotEquals(store.fileFor(first.id), store.fileFor(second.id))
    }

    @Test
    fun streamsLargeWavWithoutMaterializingTheWholeInput() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val payloadBytes = 8 * 1024 * 1024
        val item = store.importFromStream(GeneratedPcmWavInputStream(payloadBytes), "large.wav")
        val file = store.fileFor(item.id)!!

        assertEquals(44L + payloadBytes, item.byteCount)
        assertEquals(44L + payloadBytes, file.length())
        assertEquals(262_144L, item.durationMillis)
        assertEquals(64, item.sha256.length)
    }

    @Test
    fun corruptMetadataDoesNotDeleteOrRewritePrivateAudioFiles() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val originalBytes = pcmWav()
        val store = ImportedAudioStore(context.filesDir)
        val item = store.importFromStream(ByteArrayInputStream(originalBytes), "preserve.wav")
        val file = store.fileFor(item.id)!!
        File(context.filesDir, "imported-audio-library.json").writeText("{not-json")

        val reopenedStore = ImportedAudioStore(context.filesDir)
        assertTrue(runCatching { reopenedStore.list() }.isFailure)
        assertTrue(file.isFile)
        assertEquals(originalBytes.toList(), file.readBytes().toList())
    }

    @Test
    fun cancellationDuringCopyLeavesNoPublishedWavOrPartial() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val cancelledStream = object : InputStream() {
            private var emitted = false

            override fun read(): Int {
                if (!emitted) {
                    emitted = true
                    return 0
                }
                throw CancellationException("Import cancelled.")
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (!emitted) {
                    emitted = true
                    buffer[offset] = 0
                    return 1
                }
                throw CancellationException("Import cancelled.")
            }
        }

        val failure = runCatching {
            store.importFromStream(cancelledStream, "cancelled.wav")
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertTrue(store.list().isEmpty())
        assertTrue(File(context.filesDir, "imported-audio").listFiles().orEmpty().none {
            it.name.endsWith(".part") || it.name.endsWith(".wav")
        })
    }

    @Test
    fun recoversValidPromotedWavWhenFirstMetadataCommitWasInterrupted() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val directory = File(context.filesDir, "imported-audio").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val orphan = File(directory, "$id.wav").apply { writeBytes(pcmWav()) }

        val store = ImportedAudioStore(context.filesDir)
        val recovered = store.list().single()

        assertEquals(id, recovered.id)
        assertEquals("Recovered import ${id.take(8)}.wav", recovered.displayName)
        assertEquals(ImportedAudioOrigin.USER_SELECTED_DOCUMENT, recovered.origin)
        assertEquals(orphan.length(), recovered.byteCount)
        assertEquals(64, recovered.sha256.length)
        assertTrue(orphan.isFile)
        assertEquals(recovered, store.list().single())
    }

    @Test
    fun rejectsMalformedWavWithoutPublishingPartialItem() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        runCatching { store.importFromStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), "broken.wav") }
            .onSuccess { error("Malformed audio unexpectedly imported.") }
        assertTrue(store.list().isEmpty())
        assertTrue(File(context.filesDir, "imported-audio").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun interruptedCopiesAndUnreferencedFinalFilesAreRemovedOnRecovery() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val directory = File(context.filesDir, "imported-audio").apply { mkdirs() }
        val partial = File(directory, "abandoned.wav.part").apply { writeBytes(byteArrayOf(1, 2)) }
        val orphan = File(directory, "orphan.wav").apply { writeBytes(pcmWav()) }
        val store = ImportedAudioStore(context.filesDir)
        assertTrue(store.list().isEmpty())
        assertFalse(partial.exists())
        assertFalse(orphan.exists())
    }

    @Test
    fun tamperedImportedFileIsHiddenAndPreservedAsAnInvalidTombstone() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val item = store.importFromStream(ByteArrayInputStream(pcmWav()), "valid.wav")
        val file = store.fileFor(item.id)!!
        file.appendBytes(byteArrayOf(9))
        assertTrue(store.list().isEmpty())
        assertNull(store.fileFor(item.id))
        assertTrue(file.isFile)
        assertTrue(store.list().isEmpty())
        assertTrue(file.isFile)
    }

    @Test
    fun deletesImportedItemWithoutCallRecordMetadata() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val item = store.importFromStream(ByteArrayInputStream(pcmWav()), "delete.wav")
        assertTrue(store.delete(item.id))
        assertTrue(store.list().isEmpty())
        assertFalse(File(File(context.filesDir, "imported-audio"), item.id + ".wav").exists())
    }

    @Test
    fun metadataAndVerifiedPrivateCopySurviveStoreRecreation() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val firstStore = ImportedAudioStore(context.filesDir) { 5678L }
        val imported = firstStore.importFromStream(ByteArrayInputStream(pcmWav()), "persistent.wav")

        val reopenedStore = ImportedAudioStore(context.filesDir)
        assertEquals(imported, reopenedStore.list().single())
        assertNotNull(reopenedStore.fileFor(imported.id))
    }

    @Test
    fun rejectsNonPcmEncodingAndTruncatedPayload() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val floatingPoint = pcmWav().also { it[20] = 3 }
        val truncated = pcmWav().copyOf(pcmWav().size - 2)

        assertTrue(runCatching {
            store.importFromStream(ByteArrayInputStream(floatingPoint), "float.wav")
        }.isFailure)
        assertTrue(runCatching {
            store.importFromStream(ByteArrayInputStream(truncated), "truncated.wav")
        }.isFailure)
        assertTrue(store.list().isEmpty())
    }

    @Test
    fun interruptedInputStreamLeavesNoVisiblePartialImport() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val broken = object : java.io.InputStream() {
            private var delivered = false
            override fun read(): Int {
                if (!delivered) {
                    delivered = true
                    return 1
                }
                throw java.io.IOException("simulated source failure")
            }
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (!delivered) {
                    delivered = true
                    buffer[offset] = 1
                    return 1
                }
                throw java.io.IOException("simulated source failure")
            }
        }

        assertTrue(runCatching { store.importFromStream(broken, "interrupted.wav") }.isFailure)
        assertTrue(store.list().isEmpty())
        assertTrue(File(context.filesDir, "imported-audio").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun atomicMetadataBackupIsRestoredAfterInterruptedReplacement() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val item = store.importFromStream(ByteArrayInputStream(pcmWav()), "atomic.wav")
        val metadata = File(context.filesDir, "imported-audio-library.json")
        val backup = File(metadata.path + ".bak")
        metadata.copyTo(backup, overwrite = true)
        assertTrue(metadata.delete())

        val reopenedStore = ImportedAudioStore(context.filesDir)
        assertEquals(item, reopenedStore.list().single())
        assertTrue(metadata.isFile)
    }

    @Test
    fun enforcesExactFourHourPcmDurationBoundaryWithoutRounding() {
        val byteRate = 32_000L
        val maximumPayload = byteRate * 4L * 60L * 60L

        assertTrue(isWithinMaximumWavDuration(maximumPayload, byteRate))
        assertFalse(isWithinMaximumWavDuration(maximumPayload + 1L, byteRate))
        assertFalse(isWithinMaximumWavDuration(0L, byteRate))
        assertFalse(isWithinMaximumWavDuration(maximumPayload, 0L))
    }

    /** Generates a large canonical WAV incrementally; only the 44-byte header is retained. */
    private class GeneratedPcmWavInputStream(payloadBytes: Int) : InputStream() {
        private val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + payloadBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(16_000)
            putInt(32_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(payloadBytes)
        }.array()
        private val totalBytes = header.size + payloadBytes
        private var position = 0

        override fun read(): Int {
            if (position >= totalBytes) return -1
            val value = if (position < header.size) header[position].toInt() and 0xff else 0
            position++
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (position >= totalBytes) return -1
            val count = minOf(length, totalBytes - position)
            val headerCount = minOf(count, (header.size - position).coerceAtLeast(0))
            if (headerCount > 0) {
                header.copyInto(buffer, offset, position, position + headerCount)
            }
            if (headerCount < count) {
                buffer.fill(0, offset + headerCount, offset + count)
            }
            position += count
            return count
        }
    }

    private fun pcmWav(): ByteArray {
        val payload = ByteArray(32) { (it + 1).toByte() }
        return ByteBuffer.allocate(44 + payload.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + payload.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(16_000)
            putInt(32_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(payload.size)
            put(payload)
        }.array()
    }
}
