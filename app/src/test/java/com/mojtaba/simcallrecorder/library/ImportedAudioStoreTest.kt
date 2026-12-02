package com.mojtaba.simcallrecorder.library

import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ImportedAudioStoreTest {
    @Test
    fun importsValidatedPcmWavIntoPrivateLibraryWithVerifiedDigest() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir) { 1234L }
        val bytes = pcmWav()
        val item = store.importFromStream(ByteArrayInputStream(bytes), "voice note.wav")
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
    fun tamperedImportedFileIsHiddenAndRemovedFromCommittedMetadata() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = ImportedAudioStore(context.filesDir)
        val item = store.importFromStream(ByteArrayInputStream(pcmWav()), "valid.wav")
        val file = store.fileFor(item.id)!!
        file.appendBytes(byteArrayOf(9))
        assertTrue(store.list().isEmpty())
        assertNull(store.fileFor(item.id))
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
