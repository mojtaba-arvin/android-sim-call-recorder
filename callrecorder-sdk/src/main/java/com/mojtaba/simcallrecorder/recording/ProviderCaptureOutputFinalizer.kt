package com.mojtaba.simcallrecorder.recording

import com.mojtaba.simcallrecorder.sdk.CaptureAudioEncoding
import com.mojtaba.simcallrecorder.sdk.CaptureOutput
import com.mojtaba.simcallrecorder.sdk.CloseableCaptureOutput
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.File

/**
 * Converts an SDK provider's host-owned PCM stream into the same atomically finalized WAV format
 * used by the built-in capture strategies. Provider streams never choose a destination path.
 */
internal object ProviderCaptureOutputFinalizer {
    fun finalize(output: CaptureOutput, destination: File): WavCaptureResult {
        var stream: InputStream? = null
        try {
            require(output.audioFormat.encoding == CaptureAudioEncoding.PCM_SIGNED_16_BIT) {
                "Only signed 16-bit PCM provider output can be finalized as WAV."
            }
            require(output.byteCount > 0L) { "Provider output must contain at least one PCM frame." }

            val format = output.audioFormat
            stream = output.openStream()
            return WavPcmFileWriter.copyPcm(
                input = ExactLengthInputStream(stream, output.byteCount),
                destination = destination,
                sampleRate = format.sampleRateHz,
                channels = format.channelCount,
            )
        } catch (failure: Throwable) {
            File(destination.parentFile, destination.name + ".part").delete()
            throw failure
        } finally {
            runCatching { stream?.close() }
            (output as? CloseableCaptureOutput)?.let { runCatching { it.close() } }
        }
    }

    /**
     * Enforces the provider's declared length while streaming, without buffering the audio.
     * A short or oversized stream is rejected before the WAV can be promoted.
     */
    private class ExactLengthInputStream(
        input: InputStream,
        private val expectedBytes: Long,
    ) : FilterInputStream(input) {
        private var bytesRead = 0L

        override fun read(): Int {
            val value = super.read()
            if (value >= 0) recordBytes(1)
            else verifyLength()
            return value
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count > 0) recordBytes(count.toLong())
            else if (count < 0) verifyLength()
            return count
        }

        private fun recordBytes(count: Long) {
            if (count > expectedBytes - bytesRead) {
                throw IOException("Provider stream exceeded its declared byte count.")
            }
            bytesRead += count
        }

        private fun verifyLength() {
            if (bytesRead != expectedBytes) {
                throw IOException(
                    "Provider stream length mismatch: expected $expectedBytes bytes, received $bytesRead.",
                )
            }
        }
    }
}
