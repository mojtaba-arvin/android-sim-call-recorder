package com.mojtaba.simcallrecorder.recording

import android.content.Context
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import com.mojtaba.simcallrecorder.recording.FinalizedAudioCapture
import com.mojtaba.simcallrecorder.recording.RecordingFileFactory
import com.mojtaba.simcallrecorder.recording.WavCaptureResult
import com.mojtaba.simcallrecorder.recording.WavPcmFileWriter
import com.mojtaba.simcallrecorder.sdk.privileged.PrivilegedCaptureTransport
import com.mojtaba.simcallrecorder.sdk.privileged.UnavailablePrivilegedCaptureTransport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
internal class PrivilegedAudioRecorderClient @Inject constructor(
    @ApplicationContext private val context: Context,
    transports: Set<@JvmSuppressWildcards PrivilegedCaptureTransport>,
) {
    private val transport: PrivilegedCaptureTransport = when (transports.size) {
        0 -> UnavailablePrivilegedCaptureTransport()
        1 -> transports.single()
        else -> error("Only one privileged capture transport may be installed.")
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val connectionStatus: StateFlow<String> = transport.connectionStatus
    val isCaptureReady: Boolean get() = transport.isCaptureReady
    val authorizedHostUid: Int? get() = transport.authorizedHostUid

    private val _captureStatus = MutableStateFlow("Idle")
    val captureStatus: StateFlow<String> = _captureStatus.asStateFlow()

    @Volatile private var copyJob: Job? = null
    @Volatile private var activeReadPipe: ParcelFileDescriptor? = null
    @Volatile private var activeFile: File? = null
    @Volatile private var lastCaptureResult: WavCaptureResult? = null
    @Volatile private var captureGeneration: Long = 0L

    @Volatile
    private var lastCaptureChannels: Int = 0

    @Volatile
    private var activeCaptureStartedAtEpochMillis: Long? = null

    @Volatile
    private var activeCaptureStartedElapsedRealtime: Long? = null

    init {
        // The optional transport owns Binder lifecycle. If it disappears during capture, an EOF
        // is not treated as a clean stop: invalidate the writer and discard any unconfirmed WAV.
        scope.launch {
            transport.connectionStatus.collect {
                if (!transport.isCaptureReady && activeReadPipe != null) {
                    val interruptedGeneration = ++captureGeneration
                    val reader = activeReadPipe.also { activeReadPipe = null }
                    val writer = copyJob.also { copyJob = null }
                    val files = listOfNotNull(activeFile, lastCaptureResult?.file).distinct()
                    activeFile = null
                    lastCaptureResult = null
                    lastCaptureChannels = 0
                    activeCaptureStartedAtEpochMillis = null
                    activeCaptureStartedElapsedRealtime = null
                    val discarded = discardUnconfirmedPrivilegedCapture(reader, writer, files)
                    if (captureGeneration == interruptedGeneration) {
                        _captureStatus.value = if (discarded) {
                            "Capture aborted: privileged transport disconnected; incomplete audio discarded."
                        } else {
                            "Capture interrupted: privileged transport disconnected; cleanup could not be fully confirmed."
                        }
                    }
                }
            }
        }
    }

    fun refreshConnectionStatus() = transport.refreshConnectionStatus()

    fun connectOrRequestPermission() = transport.connectOrRequestPermission()

    suspend fun startRecording(): File = withContext(Dispatchers.IO) {
        check(copyJob?.isActive != true) { "A recording is already active." }
        check(transport.isCaptureReady) { "Install, connect and authorize the optional privileged capture provider first." }

        // Never let a failed new start expose a previous session's file/result as current.
        val captureSessionId = ++captureGeneration
        lastCaptureResult = null
        activeFile = null
        lastCaptureChannels = 0
        activeCaptureStartedAtEpochMillis = null
        activeCaptureStartedElapsedRealtime = null
        _captureStatus.value = "Preparing VOICE_CALL capture…"
        val pipe = ParcelFileDescriptor.createPipe()
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        val destination = createRecordingFile()
        val startEpochMillis = System.currentTimeMillis()
        val startElapsedRealtime = SystemClock.elapsedRealtime()

        val channels = try {
            transport.startVoiceCallCapture(writeEnd, SAMPLE_RATE, PREFERRED_CHANNELS)
        } catch (exception: Exception) {
            runCatching { readEnd.close() }
            _captureStatus.value = "Capture request failed: ${exception.message}"
            activeCaptureStartedAtEpochMillis = null
            activeCaptureStartedElapsedRealtime = null
            throw exception
        } finally {
            runCatching { writeEnd.close() }
        }

        // The Binder may die after the start transaction returns but before the listener runs.
        // Never publish an active session unless the same remote endpoint is still alive.
        if (!transport.isCaptureReady) {
            runCatching { readEnd.close() }
            runCatching { destination.delete() }
            activeCaptureStartedAtEpochMillis = null
            activeCaptureStartedElapsedRealtime = null
            _captureStatus.value = "Capture aborted: Shizuku Binder disconnected during startup."
            error("The Shizuku recorder disconnected before capture startup was confirmed.")
        }

        if (channels !in 1..2) {
            runCatching { readEnd.close() }
            val reason = transport.lastError
            _captureStatus.value = "Capture failed: ${reason.ifBlank { "VOICE_CALL is unavailable on this device." }}"
            activeCaptureStartedAtEpochMillis = null
            activeCaptureStartedElapsedRealtime = null
            error(reason.ifBlank { "VOICE_CALL capture could not be started." })
        }

        activeReadPipe = readEnd
        activeFile = destination
        activeCaptureStartedAtEpochMillis = startEpochMillis
        activeCaptureStartedElapsedRealtime = startElapsedRealtime
        lastCaptureChannels = channels
        lastCaptureResult = null
        _captureStatus.value = "Recording active · ${channels}-channel VOICE_CALL · tap Stop to finish"

        copyJob = scope.launch {
            runCatching {
                WavPcmFileWriter.copyPcm(
                    input = ParcelFileDescriptor.AutoCloseInputStream(readEnd),
                    destination = destination,
                    sampleRate = SAMPLE_RATE,
                    channels = channels,
                )
            }.onSuccess { result ->
                if (captureGeneration == captureSessionId) {
                    lastCaptureResult = result
                    val audioAssessment = if (result.isSilent) {
                        "The WAV contains only digital silence; this device did not deliver usable call audio."
                    } else {
                        "Peak=${result.peakSample}, RMS=${result.rmsSample}. Both call directions still require device-level verification."
                    }
                    _captureStatus.value = "Saved ${result.file.name} · ${result.dataBytes} PCM bytes. $audioAssessment"
                } else {
                    runCatching { result.file.delete() }
                }
            }.onFailure { error ->
                if (captureGeneration == captureSessionId) {
                    _captureStatus.value = "Recording file was not saved: ${error.message}"
                }
            }
        }
        destination
    }

    suspend fun stopRecording(): FinalizedAudioCapture? = withContext(Dispatchers.IO) {
        val startedAtEpochMillis = activeCaptureStartedAtEpochMillis
        val startedAtElapsedRealtime = activeCaptureStartedElapsedRealtime
        val remoteStopSucceeded = transport.isCaptureReady && runCatching {
            transport.stopVoiceCallCapture()
        }.onFailure {
            _captureStatus.value = "Capture stop request failed: ${it.message}"
        }.isSuccess

        val reader = activeReadPipe
        val writerJob = copyJob
        // On a successful remote stop, let the pipe reach EOF so the copy coroutine can drain
        // every buffered PCM byte before closing the reader. Close early only if the binder died,
        // the stop transaction failed, or the writer did not finish within the bounded drain time.
        if (!remoteStopSucceeded) {
            reader?.let { runCatching { it.close() } }
        }
        val drained = writerJob?.let { job ->
            runCatching { withTimeout(PIPE_DRAIN_TIMEOUT_MS) { job.join() } }.isSuccess
        } ?: true
        if (!drained) {
            reader?.let { runCatching { it.close() } }
            if (writerJob != null) {
                runCatching { withTimeout(PIPE_CLOSE_TIMEOUT_MS) { writerJob.join() } }
                if (writerJob.isActive) writerJob.cancel()
            }
        }
        activeReadPipe = null
        copyJob = null

        val backendError = if (remoteStopSucceeded) {
            runCatching { transport.lastError }.getOrElse {
                "Could not verify the privileged recorder's final status: ${it.message}"
            }
        } else {
            null
        }
        val captureFailure = when {
            !drained -> "The PCM stream did not finish draining within the allowed timeout."
            else -> privilegedCaptureFailure(remoteStopSucceeded, backendError)
        }
        if (captureFailure != null) {
            val incompleteFile = lastCaptureResult?.file ?: activeFile
            captureGeneration++
            lastCaptureResult = null
            if (writerJob?.isActive == true && incompleteFile != null) {
                writerJob.invokeOnCompletion {
                    if (lastCaptureResult?.file == incompleteFile) lastCaptureResult = null
                    runCatching { incompleteFile.delete() }
                }
            }
            incompleteFile?.let { runCatching { it.delete() } }
            activeFile = null
            activeCaptureStartedAtEpochMillis = null
            activeCaptureStartedElapsedRealtime = null
            _captureStatus.value = "Capture failed; incomplete WAV discarded: $captureFailure"
            return@withContext null
        }

        val wav = lastCaptureResult
        val finalized = if (wav != null && startedAtEpochMillis != null && startedAtElapsedRealtime != null) {
            FinalizedAudioCapture(
                file = wav.file,
                startedAtEpochMillis = startedAtEpochMillis,
                durationMillis = (SystemClock.elapsedRealtime() - startedAtElapsedRealtime).coerceAtLeast(0L),
                sampleRate = SAMPLE_RATE,
                channelCount = if (wav.dataBytes > 0L) lastCaptureChannels else 0,
                dataBytes = wav.dataBytes,
                peakSample = wav.peakSample,
                rmsSample = wav.rmsSample,
                isSilent = wav.isSilent,
            )
        } else {
            null
        }

        activeCaptureStartedAtEpochMillis = null
        activeCaptureStartedElapsedRealtime = null
        if (finalized == null && _captureStatus.value.startsWith("Recording active")) {
            _captureStatus.value = "Capture stopped. No finalized WAV result was reported."
        }
        finalized
    }

    fun currentCaptureFile(): File? = lastCaptureResult?.file ?: activeFile

    fun currentCaptureStartedAtEpochMillis(): Long? = activeCaptureStartedAtEpochMillis

    fun currentCaptureChannels(): Int = lastCaptureChannels

    private fun createRecordingFile(): File =
        RecordingFileFactory.create(File(context.filesDir, "recordings"), "call")

    private companion object {
        const val SHIZUKU_PERMISSION_REQUEST = 5_713
        const val USER_SERVICE_VERSION = 2
        const val SHELL_UID = 2_000
        const val ROOT_UID = 0
        const val SAMPLE_RATE = 48_000
        const val PREFERRED_CHANNELS = 2
        const val PIPE_DRAIN_TIMEOUT_MS = 5_000L
        const val PIPE_CLOSE_TIMEOUT_MS = 2_000L
    }
}


/**
 * A finalized PCM container is not enough: the privileged backend must confirm a clean stop.
 * Otherwise an early AudioRecord failure can close the pipe and make a truncated stream look valid.
 */
internal fun privilegedCaptureFailure(remoteStopSucceeded: Boolean, backendError: String?): String? =
    when {
        !remoteStopSucceeded -> "The privileged recorder did not confirm a clean stop."
        !backendError.isNullOrBlank() -> backendError.trim()
        else -> null
    }


/**
 * A dead privileged Binder cannot acknowledge a clean AudioRecord stop. Close the PCM reader,
 * cancel its writer, and discard both the temporary/current file and any prematurely promoted WAV.
 * Returns false when descriptor closure, writer termination, or file deletion cannot be confirmed.
 */
internal suspend fun discardUnconfirmedPrivilegedCapture(
    reader: ParcelFileDescriptor?,
    writer: Job?,
    files: List<File>,
): Boolean {
    var clean = true
    if (reader != null && runCatching { reader.close() }.isFailure) clean = false
    if (writer != null) {
        writer.cancel()
        val stopped = withTimeoutOrNull(2_000L) {
            writer.join()
            true
        } ?: false
        if (!stopped) clean = false
    }
    files.distinct().forEach { file ->
        if (file.exists() && !runCatching { file.delete() }.getOrDefault(false)) {
            clean = false
        }
        val digestSidecar = File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX)
        if (digestSidecar.exists() && !runCatching { digestSidecar.delete() }.getOrDefault(false)) {
            clean = false
        }
    }
    return clean
}
