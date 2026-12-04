package com.mojtaba.simcallrecorder.recording

import android.content.Context
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureProviderRegistry
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Adapts the public provider stream contract to the SDK's existing foreground-service recording
 * lifecycle. The provider never chooses a destination path and never writes Room metadata.
 */
@Singleton
internal class ExternalCaptureProviderBackend @Inject constructor(
    private val registry: CaptureProviderRegistry,
    @ApplicationContext private val context: Context,
) : CallAudioRecordingBackend {
    override val mode: RecordingMode = RecordingMode.EXTERNAL_PROVIDER
    override val displayName: String = "External capture provider"
    override val audioSourceLabel: String = "EXTERNAL_PROVIDER"

    private val mutex = Mutex()
    private var activeSession: com.mojtaba.simcallrecorder.sdk.CaptureSession? = null
    private var destination: File? = null
    private var startedAtEpochMillis: Long = 0L

    override suspend fun start(request: RecordingStartRequest): File = mutex.withLock {
        check(activeSession == null) { "An external provider recording is already active." }
        val providerId = request.providerId?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("An explicit provider ID is required.")
        val sampleRate = request.providerSampleRateHz
            ?: throw IllegalArgumentException("Provider sample rate is required.")
        val channels = request.providerChannelCount
            ?: throw IllegalArgumentException("Provider channel count is required.")
        val format = CaptureAudioFormat(sampleRateHz = sampleRate, channelCount = channels)
        val session = withTimeout(PROVIDER_START_TIMEOUT_MILLIS) {
            registry.start(
            providerId,
            CaptureRequest(
                audioFormat = format,
                authorization = CaptureAuthorization(
                    recordingAuthorizationConfirmed = request.recordingAuthorizationConfirmed,
                    participantConsentConfirmed = request.participantConsentConfirmed,
                ),
            ),
            )
        }
        val file = try {
            RecordingFileFactory.create(File(context.filesDir, "recordings"), "provider")
        } catch (failure: Throwable) {
            runCatching { withTimeout(PROVIDER_CANCEL_TIMEOUT_MILLIS) { session.cancel() } }
            throw failure
        }
        activeSession = session
        destination = file
        startedAtEpochMillis = System.currentTimeMillis()
        file
    }

    override suspend fun stop(): FinalizedAudioCapture? = mutex.withLock {
        val session = activeSession ?: return@withLock null
        val file = destination ?: run {
            activeSession = null
            runCatching { withTimeout(PROVIDER_CANCEL_TIMEOUT_MILLIS) { session.cancel() } }
            return@withLock null
        }
        val startedAt = startedAtEpochMillis
        activeSession = null
        destination = null
        try {
            val output = withTimeout(PROVIDER_STOP_TIMEOUT_MILLIS) { session.stop() } ?: run {
                file.delete()
                return@withLock null
            }
            val copied = ProviderCaptureOutputFinalizer.finalize(output, file)
            val sidecar = File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
            val expectedDigest = sidecar.takeIf(File::isFile)?.readText(Charsets.US_ASCII)?.trim()
            val metadata = FinalizedWavInspector.inspect(file, expectedDigest)
            FinalizedAudioCapture(
                file = file,
                startedAtEpochMillis = startedAt,
                durationMillis = metadata.durationMillis,
                sampleRate = metadata.sampleRateHz,
                channelCount = metadata.channelCount,
                dataBytes = copied.dataBytes,
                peakSample = metadata.peakSample,
                rmsSample = metadata.rmsSample,
                isSilent = metadata.isSilent,
            )
        } catch (failure: Throwable) {
            file.delete()
            File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX).delete()
            throw failure
        }
    }

    override suspend fun cancel() = mutex.withLock {
        val session = activeSession
        val file = destination
        activeSession = null
        destination = null
        try {
            if (session != null) withTimeout(PROVIDER_CANCEL_TIMEOUT_MILLIS) { session.cancel() }
        } finally {
            file?.delete()
            file?.let { File(it.parentFile, it.name + WavPcmFileWriter.DIGEST_SUFFIX).delete() }
            file?.let { File(it.parentFile, it.name + ".part").delete() }
        }
    }

    private companion object {
        const val PROVIDER_START_TIMEOUT_MILLIS = 15_000L
        const val PROVIDER_STOP_TIMEOUT_MILLIS = 30_000L
        const val PROVIDER_CANCEL_TIMEOUT_MILLIS = 5_000L
    }
}
