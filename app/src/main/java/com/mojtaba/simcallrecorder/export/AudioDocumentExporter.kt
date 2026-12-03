package com.mojtaba.simcallrecorder.export

import android.content.ContentResolver
import android.net.Uri
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal data class AudioExportReceipt(
    val byteCount: Long,
    val sha256: String,
)

/**
 * Streams a verified app-private PCM16 WAV to a user-selected SAF destination.
 * The source is never modified. The destination is read back and checked before success is reported.
 */
internal class AudioDocumentExporter(
    private val openSource: (File) -> InputStream = { FileInputStream(it) },
    private val openDestinationOutput: (Uri) -> OutputStream?,
    private val openDestinationInput: (Uri) -> InputStream?,
) {
    constructor(resolver: ContentResolver) : this(
        openSource = { FileInputStream(it) },
        openDestinationOutput = { resolver.openOutputStream(it, "wt") },
        openDestinationInput = { resolver.openInputStream(it) },
    )

    suspend fun export(
        source: File,
        expectedSha256: String?,
        destination: Uri,
        expectedDataBytes: Long? = null,
        expectedSampleRateHz: Int? = null,
        expectedChannelCount: Int? = null,
        expectedDurationMillis: Long? = null,
    ): AudioExportReceipt = withContext(Dispatchers.IO) {
        val verifiedSource = PcmWavVerifier.inspect(
            source,
            expectedSha256,
            expectedDataBytes,
            expectedSampleRateHz,
            expectedChannelCount,
            expectedDurationMillis,
        )
        val digest = MessageDigest.getInstance("SHA-256")
        var copiedBytes = 0L
        val output = openDestinationOutput(destination)
            ?: throw IOException("The selected destination could not be opened for writing.")
        output.use { sink ->
            openSource(source).use { input ->
                val buffer = ByteArray(COPY_BUFFER_BYTES)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (count == 0) continue
                    sink.write(buffer, 0, count)
                    digest.update(buffer, 0, count)
                    copiedBytes += count
                }
            }
            sink.flush()
        }

        val copiedSha256 = digest.digest().toHex()
        if (copiedBytes != verifiedSource.byteCount || copiedSha256 != verifiedSource.sha256) {
            throw IOException("The destination write was short or the source changed during export.")
        }

        // Recheck the source after the copy to detect concurrent mutation.
        PcmWavVerifier.inspect(
            source,
            verifiedSource.sha256,
            expectedDataBytes,
            expectedSampleRateHz,
            expectedChannelCount,
            expectedDurationMillis,
        )

        val destinationDigest = hashStream(
            openDestinationInput(destination)
                ?: throw IOException("The destination provider did not allow read-back verification."),
        )
        if (destinationDigest.byteCount != verifiedSource.byteCount ||
            destinationDigest.sha256 != verifiedSource.sha256
        ) {
            throw IOException("The exported WAV failed byte-count or SHA-256 read-back verification.")
        }
        AudioExportReceipt(destinationDigest.byteCount, destinationDigest.sha256)
    }

    private data class StreamDigest(val byteCount: Long, val sha256: String)

    private suspend fun hashStream(input: InputStream): StreamDigest {
        val digest = MessageDigest.getInstance("SHA-256")
        var count = 0L
        input.use { stream ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = stream.read(buffer)
                if (read < 0) break
                if (read == 0) continue
                digest.update(buffer, 0, read)
                count += read
            }
        }
        return StreamDigest(count, digest.digest().toHex())
    }

    private companion object {
        const val COPY_BUFFER_BYTES = 64 * 1024
    }
}

private data class VerifiedPcmWav(
    val byteCount: Long,
    val dataBytes: Long,
    val sampleRateHz: Int,
    val channelCount: Int,
    val durationMillis: Long,
    val sha256: String,
)

/** Strictly accepts the same canonical RIFF/WAVE PCM16 layout as the offline import store. */
private object PcmWavVerifier {
    suspend fun inspect(
        file: File,
        expectedSha256: String?,
        expectedDataBytes: Long?,
        expectedSampleRateHz: Int?,
        expectedChannelCount: Int?,
        expectedDurationMillis: Long?,
    ): VerifiedPcmWav {
        if (!file.isFile || !file.canRead() || file.length() !in (HEADER_BYTES + 1)..MAX_RIFF_FILE_BYTES) {
            throw IOException("The source WAV is missing, unreadable, empty or outside the RIFF size limit.")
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

            val length = wav.length()
            wav.seek(0L)
            if (ascii(4) != "RIFF" || u32() != length - 8L || ascii(4) != "WAVE") {
                throw IOException("The source is not a complete RIFF/WAVE file.")
            }
            if (ascii(4) != "fmt " || u32() != 16L) {
                throw IOException("Only canonical 16-byte PCM format chunks can be exported.")
            }
            val encoding = u16()
            val channels = u16()
            val sampleRate = u32()
            val byteRate = u32()
            val blockAlign = u16()
            val bitsPerSample = u16()
            val expectedAlign = channels * BYTES_PER_SAMPLE
            if (encoding != PCM_ENCODING || channels !in 1..2 ||
                sampleRate !in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE ||
                bitsPerSample != BITS_PER_SAMPLE || blockAlign != expectedAlign ||
                byteRate != sampleRate * expectedAlign
            ) {
                throw IOException("Only mono/stereo signed 16-bit PCM WAV is supported.")
            }
            if (ascii(4) != "data") throw IOException("Unsupported WAV chunk layout.")
            val dataBytes = u32()
            if (dataBytes <= 0L || dataBytes % blockAlign != 0L ||
                length != HEADER_BYTES + dataBytes
            ) {
                throw IOException("The WAV payload is empty, truncated, misaligned or contains trailing chunks.")
            }
            val durationMillis = dataBytes * 1_000L / byteRate
            if ((expectedDataBytes != null && dataBytes != expectedDataBytes) ||
                (expectedSampleRateHz != null && sampleRate.toInt() != expectedSampleRateHz) ||
                (expectedChannelCount != null && channels != expectedChannelCount) ||
                (expectedDurationMillis != null && durationMillis != expectedDurationMillis)
            ) {
                throw IOException("The WAV header or payload does not match the persisted library metadata.")
            }
        }

        val actualSha256 = sha256(file)
        if (expectedSha256 != null && actualSha256 != expectedSha256) {
            throw IOException("The source WAV does not match its finalized SHA-256.")
        }
        val header = RandomAccessFile(file, "r").use { wav ->
            wav.seek(22L)
            val channels = wav.readUnsignedByte() or (wav.readUnsignedByte() shl 8)
            val sampleRate = wav.readUnsignedByte().toLong() or
                (wav.readUnsignedByte().toLong() shl 8) or
                (wav.readUnsignedByte().toLong() shl 16) or
                (wav.readUnsignedByte().toLong() shl 24)
            wav.seek(40L)
            val dataBytes = wav.readUnsignedByte().toLong() or
                (wav.readUnsignedByte().toLong() shl 8) or
                (wav.readUnsignedByte().toLong() shl 16) or
                (wav.readUnsignedByte().toLong() shl 24)
            Triple(dataBytes, sampleRate.toInt(), channels)
        }
        val durationMillis = header.first * 1_000L / (header.second.toLong() * header.third * BYTES_PER_SAMPLE)
        return VerifiedPcmWav(file.length(), header.first, header.second, header.third, durationMillis, actualSha256)
    }

    private suspend fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().toHex()
    }

    private const val HEADER_BYTES = 44L
    private const val MAX_RIFF_FILE_BYTES = 0xffff_ffffL + 8L
    private const val PCM_ENCODING = 1
    private const val BYTES_PER_SAMPLE = 2
    private const val BITS_PER_SAMPLE = 16
    private const val MIN_SAMPLE_RATE = 8_000L
    private const val MAX_SAMPLE_RATE = 192_000L
}

private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
