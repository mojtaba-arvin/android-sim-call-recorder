package com.mojtaba.simcallrecorder.recording

import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureOutput
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProviderCaptureOutputFinalizerTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun finalizesDeclaredProviderPcmAsHostOwnedWaveFile() {
        val destination = File(temporaryFolder.root, "provider.wav")
        val pcm = byteArrayOf(0x01, 0x00, 0x02, 0x00)

        val result = ProviderCaptureOutputFinalizer.finalize(output(pcm, pcm.size.toLong()), destination)

        assertEquals(4L, result.dataBytes)
        assertEquals("RIFF", String(destination.readBytes(), 0, 4, Charsets.US_ASCII))
        assertArrayEquals(pcm, destination.readBytes().copyOfRange(44, 48))
    }

    @Test
    fun rejectsProviderStreamShorterThanItsDeclaredByteCount() {
        val destination = File(temporaryFolder.root, "short.wav")
        val pcm = byteArrayOf(0x01, 0x00)

        org.junit.Assert.assertThrows(IOException::class.java) {
            ProviderCaptureOutputFinalizer.finalize(output(pcm, 4L), destination)
        }

        assertFalse(destination.exists())
        assertFalse(File(destination.parentFile, destination.name + ".part").exists())
    }

    @Test
    fun rejectsProviderStreamLongerThanItsDeclaredByteCount() {
        val destination = File(temporaryFolder.root, "long.wav")
        val pcm = byteArrayOf(1, 0, 2, 0, 3, 0)

        org.junit.Assert.assertThrows(IOException::class.java) {
            ProviderCaptureOutputFinalizer.finalize(output(pcm, 4L), destination)
        }

        assertFalse(destination.exists())
        assertFalse(File(destination.parentFile, destination.name + ".part").exists())
    }

    @Test
    fun refusesEmptyProviderOutputBeforeCreatingAFile() {
        val destination = File(temporaryFolder.root, "empty.wav")

        org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
            ProviderCaptureOutputFinalizer.finalize(output(byteArrayOf(), 0L), destination)
        }

        assertFalse(destination.exists())
    }

    @Test
    fun preservesExistingDestinationWhenProviderStreamIsInterrupted() {
        val destination = File(temporaryFolder.root, "existing.wav")
        val original = byteArrayOf(9, 8, 7)
        destination.writeBytes(original)
        val interrupted = object : ByteArrayInputStream(byteArrayOf(1, 0)) {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (pos >= count) throw IOException("provider stream interrupted")
                return super.read(buffer, offset, length)
            }
        }

        org.junit.Assert.assertThrows(IOException::class.java) {
            ProviderCaptureOutputFinalizer.finalize(
                object : CaptureOutput {
                    override val audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1)
                    override val byteCount = 4L
                    override fun openStream() = interrupted
                },
                destination,
            )
        }

        assertArrayEquals(original, destination.readBytes())
        assertFalse(File(destination.parentFile, destination.name + ".part").exists())
        assertTrue(destination.exists())
    }

    private fun output(pcm: ByteArray, declaredBytes: Long) = object : CaptureOutput {
        override val audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1)
        override val byteCount = declaredBytes
        override fun openStream() = ByteArrayInputStream(pcm)
    }
}
