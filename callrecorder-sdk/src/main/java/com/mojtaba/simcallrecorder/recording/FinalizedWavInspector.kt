package com.mojtaba.simcallrecorder.recording

import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.math.sqrt

/** Metadata proven directly by a complete canonical PCM16 RIFF/WAVE file. */
internal data class FinalizedWavMetadata(
    val sampleRateHz: Int,
    val channelCount: Int,
    val dataBytes: Long,
    val durationMillis: Long,
    val peakSample: Int,
    val rmsSample: Int,
    val isSilent: Boolean,
    val sha256: String,
)

/**
 * Strict inspector shared by crash recovery and finalized-file integrity checks.
 * It never repairs or rewrites a file; malformed or unsupported files are rejected.
 */
internal object FinalizedWavInspector {
    fun inspect(file: File, expectedSha256: String? = null): FinalizedWavMetadata {
        require(file.isFile && file.length() in (HEADER_BYTES + 1)..MAX_RIFF_FILE_BYTES) {
            "WAV file is missing, empty, or outside the RIFF size limit."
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
            require(ascii(4) == "RIFF" && u32() == length - 8L && ascii(4) == "WAVE") {
                "Invalid RIFF/WAVE header or file length."
            }
            require(ascii(4) == "fmt " && u32() == 16L) {
                "Only canonical 16-byte PCM format chunks are supported."
            }
            val encoding = u16()
            val channels = u16()
            val sampleRate = u32()
            val byteRate = u32()
            val blockAlign = u16()
            val bitsPerSample = u16()
            require(
                encoding == PCM_ENCODING &&
                    channels in 1..2 &&
                    sampleRate in MIN_SAMPLE_RATE..MAX_SAMPLE_RATE &&
                    bitsPerSample == BITS_PER_SAMPLE
            ) { "Only mono/stereo signed 16-bit PCM WAV is supported." }
            val expectedAlign = channels * BYTES_PER_SAMPLE
            require(blockAlign == expectedAlign && byteRate == sampleRate * expectedAlign) {
                "WAV byte rate or block alignment is inconsistent."
            }
            require(ascii(4) == "data") { "Unsupported WAV chunk layout." }
            val dataBytes = u32()
            require(
                dataBytes > 0L &&
                    dataBytes % blockAlign == 0L &&
                    length == HEADER_BYTES + dataBytes
            ) { "WAV payload is empty, truncated, misaligned, or contains trailing chunks." }

            var peak = 0
            var sumSquares = 0.0
            var sampleCount = 0L
            val buffer = ByteArray(BUFFER_BYTES)
            wav.seek(HEADER_BYTES)
            var remaining = dataBytes
            while (remaining > 0L) {
                val requested = minOf(buffer.size.toLong(), remaining).toInt()
                wav.readFully(buffer, 0, requested)
                var index = 0
                while (index + 1 < requested) {
                    val raw = (buffer[index].toInt() and 0xff) or
                        ((buffer[index + 1].toInt() and 0xff) shl 8)
                    val sample = if (raw >= 0x8000) raw - 0x1_0000 else raw
                    peak = maxOf(peak, kotlin.math.abs(sample))
                    sumSquares += sample.toDouble() * sample.toDouble()
                    sampleCount++
                    index += BYTES_PER_SAMPLE
                }
                remaining -= requested
            }
            val durationMillis = dataBytes * 1_000L / byteRate
            val rms = if (sampleCount == 0L) 0 else sqrt(sumSquares / sampleCount).toInt()
            val actualSha256 = sha256(file)
            require(expectedSha256 == null || actualSha256 == expectedSha256) {
                "WAV payload SHA-256 does not match the pre-promotion digest."
            }
            return FinalizedWavMetadata(
                sampleRateHz = sampleRate.toInt(),
                channelCount = channels,
                dataBytes = dataBytes,
                durationMillis = durationMillis,
                peakSample = peak,
                rmsSample = rms,
                isSilent = peak == 0,
                sha256 = actualSha256,
            )
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private const val HEADER_BYTES = 44L
    private const val MAX_RIFF_FILE_BYTES = 0xffff_ffffL + 8L
    private const val PCM_ENCODING = 1
    private const val BYTES_PER_SAMPLE = 2
    private const val BITS_PER_SAMPLE = 16
    private const val BUFFER_BYTES = 64 * 1024
    private const val MIN_SAMPLE_RATE = 8_000L
    private const val MAX_SAMPLE_RATE = 192_000L
}
