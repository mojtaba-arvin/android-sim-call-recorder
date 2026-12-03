package com.mojtaba.simcallrecorder.export

import android.net.Uri
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.runner.RunWith
import org.junit.Test
import org.junit.rules.TemporaryFolder
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AudioDocumentExporterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun successfulExportVerifiesSourceAndDestinationBytes() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        val output = RetainedOutputStream()
        val realExporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = { output },
            openDestinationInput = { ByteArrayInputStream(output.toByteArray()) },
        )

        val receipt = realExporter.export(
            source = source,
            expectedSha256 = sha256(sourceBytes),
            destination = Uri.parse("content://test/export"),
            expectedDataBytes = 32_000L,
            expectedSampleRateHz = 16_000,
            expectedChannelCount = 1,
            expectedDurationMillis = 1_000L,
        )

        assertEquals(sourceBytes.size.toLong(), receipt.byteCount)
        assertEquals(sha256(sourceBytes), receipt.sha256)
        assertArrayEquals(sourceBytes, output.toByteArray())
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun outputStreamFailureDoesNotMutateSource() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        var opened = false
        val exporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = {
                opened = true
                object : OutputStream() {
                    override fun write(value: Int) { throw IOException("disk full") }
                    override fun write(bytes: ByteArray, offset: Int, length: Int) {
                        throw IOException("disk full")
                    }
                }
            },
            openDestinationInput = { ByteArrayInputStream(byteArrayOf()) },
        )

        try {
            exporter.export(source, sha256(sourceBytes), Uri.parse("content://test/failure"))
            fail("Expected destination write failure.")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("disk full"))
        }
        assertTrue(opened)
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun silentShortWriteIsDetectedByReadBackVerification() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        val output = RetainedOutputStream()
        val exporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = { output },
            openDestinationInput = { ByteArrayInputStream(output.toByteArray().take(48).toByteArray()) },
        )

        try {
            exporter.export(source, sha256(sourceBytes), Uri.parse("content://test/short"))
            fail("Expected short destination to fail read-back verification.")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("read-back"))
        }
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun sourceDigestMismatchFailsBeforeOpeningDestination() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        var destinationOpened = false
        val exporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = {
                destinationOpened = true
                RetainedOutputStream()
            },
            openDestinationInput = { ByteArrayInputStream(byteArrayOf()) },
        )

        try {
            exporter.export(source, "0".repeat(64), Uri.parse("content://test/mismatch"))
            fail("Expected source digest mismatch.")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("SHA-256"))
        }
        assertTrue(!destinationOpened)
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun cancellationClosesStreamsAndPreservesOriginalSource() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        var sourceClosed = false
        var outputClosed = false
        val exporter = AudioDocumentExporter(
            openSource = {
                object : ByteArrayInputStream(sourceBytes) {
                    private var reads = 0
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        if (reads++ > 0) throw CancellationException("test cancellation")
                        return super.read(buffer, offset, minOf(length, 32))
                    }
                    override fun close() {
                        sourceClosed = true
                        super.close()
                    }
                }
            },
            openDestinationOutput = {
                object : RetainedOutputStream() {
                    override fun close() {
                        outputClosed = true
                        super.close()
                    }
                }
            },
            openDestinationInput = { ByteArrayInputStream(byteArrayOf()) },
        )

        val exportJob = launch {
            exporter.export(source, sha256(sourceBytes), Uri.parse("content://test/cancel"))
        }
        exportJob.join()
        assertTrue(exportJob.isCancelled)
        assertTrue(sourceClosed)
        assertTrue(outputClosed)
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun mismatchWithPersistedRecordingMetadataFailsBeforeDestinationIsOpened() = runTest {
        val sourceBytes = pcmWav()
        val source = sourceFile(sourceBytes)
        var destinationOpened = false
        val exporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = {
                destinationOpened = true
                RetainedOutputStream()
            },
            openDestinationInput = { ByteArrayInputStream(byteArrayOf()) },
        )

        try {
            exporter.export(
                source = source,
                expectedSha256 = null,
                destination = Uri.parse("content://test/metadata-mismatch"),
                expectedDataBytes = 1L,
                expectedSampleRateHz = 16_000,
                expectedChannelCount = 1,
                expectedDurationMillis = 1_000L,
            )
            fail("Expected persisted metadata mismatch.")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("persisted library metadata"))
        }
        assertTrue(!destinationOpened)
        assertArrayEquals(sourceBytes, source.readBytes())
    }

    @Test
    fun malformedWavIsRejectedBeforeDestinationIsOpened() = runTest {
        val source = sourceFile("not a wav".toByteArray())
        var destinationOpened = false
        val exporter = AudioDocumentExporter(
            openSource = { FileInputStream(it) },
            openDestinationOutput = {
                destinationOpened = true
                RetainedOutputStream()
            },
            openDestinationInput = { ByteArrayInputStream(byteArrayOf()) },
        )

        try {
            exporter.export(source, null, Uri.parse("content://test/invalid"))
            fail("Expected malformed WAV rejection.")
        } catch (expected: IOException) {
            assertTrue(expected.message!!.contains("WAV"))
        }
        assertTrue(!destinationOpened)
    }

    private fun sourceFile(bytes: ByteArray): File =
        temporaryFolder.newFile("source.wav").apply { writeBytes(bytes) }

    private fun pcmWav(): ByteArray {
        val payload = ByteArray(32_000) { index -> (index % 127).toByte() }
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

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private open class RetainedOutputStream(
        private val onClose: ((ByteArray) -> Unit)? = null,
    ) : ByteArrayOutputStream() {
        override fun close() {
            onClose?.invoke(toByteArray())
            super.close()
        }
    }
}
