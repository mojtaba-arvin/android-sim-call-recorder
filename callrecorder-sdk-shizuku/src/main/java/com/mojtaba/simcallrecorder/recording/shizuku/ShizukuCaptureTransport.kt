package com.mojtaba.simcallrecorder.recording.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.os.ParcelFileDescriptor
import androidx.annotation.MainThread
import com.mojtaba.simcallrecorder.sdk.CaptureAudioEncoding
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureCapability
import com.mojtaba.simcallrecorder.sdk.CapturePermission
import com.mojtaba.simcallrecorder.sdk.CaptureProvider
import com.mojtaba.simcallrecorder.sdk.CaptureProviderAvailability
import com.mojtaba.simcallrecorder.sdk.CaptureProviderDescriptor
import com.mojtaba.simcallrecorder.sdk.CaptureProviderStatus
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.CaptureSession
import com.mojtaba.simcallrecorder.sdk.CaptureOutput
import com.mojtaba.simcallrecorder.sdk.CloseableCaptureOutput
import com.mojtaba.simcallrecorder.sdk.PrivilegedCaptureTransport
import com.mojtaba.simcallrecorder.sdk.shizuku.ShizukuProviderControl
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Optional Shizuku implementation. The core SDK sees only PrivilegedCaptureTransport and the
 * public CaptureProvider SPI; Shizuku classes, AIDL and manifest ownership live in this artifact.
 */
@Singleton
internal class ShizukuCaptureTransport @Inject constructor(
    @ApplicationContext private val context: Context,
) : PrivilegedCaptureTransport, CaptureProvider, ShizukuProviderControl {
    override val descriptor = CaptureProviderDescriptor(
        id = PROVIDER_ID,
        displayName = "Shizuku privileged VOICE_CALL",
        capabilities = setOf(CaptureCapability.PRIVILEGED_CALL_AUDIO),
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _connectionStatus = MutableStateFlow("Not connected")
    override val connectionStatus: StateFlow<String> = _connectionStatus.asStateFlow()

    @Volatile private var remote: IPrivilegedCallRecorder? = null
    @Volatile private var serviceConnection: ServiceConnection? = null
    private val captureActive = AtomicBoolean(false)
    @Volatile private var activeReadPipe: ParcelFileDescriptor? = null
    @Volatile private var activeCopyJob: Job? = null
    @Volatile private var activeTemporaryPcm: File? = null

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(context, PrivilegedCallRecorderUserService::class.java),
        )
            .daemon(false)
            .processNameSuffix("voice-call-capture")
            .version(USER_SERVICE_VERSION)
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refreshConnectionStatus()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        val staleConnection = serviceConnection
        remote = null
        serviceConnection = null
        captureActive.set(false)
        val reader = activeReadPipe.also { activeReadPipe = null }
        val writer = activeCopyJob.also { activeCopyJob = null }
        val temporaryFile = activeTemporaryPcm.also { activeTemporaryPcm = null }
        if (reader != null || writer?.isActive == true || temporaryFile != null) {
            _connectionStatus.value = "Shizuku stopped; cleaning up the unconfirmed capture."
            scope.launch {
                val clean = discardUnconfirmedPrivilegedCapture(reader, writer, listOfNotNull(temporaryFile))
                _connectionStatus.value = if (clean) {
                    "Shizuku stopped; incomplete PCM capture was discarded."
                } else {
                    "Shizuku stopped; incomplete capture cleanup could not be fully confirmed."
                }
            }
        } else {
            _connectionStatus.value = "Shizuku stopped. Restart Shizuku and reconnect."
        }
        if (staleConnection != null) {
            runCatching { Shizuku.unbindUserService(userServiceArgs, staleConnection, true) }
        }
    }

    private val permissionResultListener = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == SHIZUKU_PERMISSION_REQUEST) {
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindUserService()
            } else {
                _connectionStatus.value = "Shizuku permission was denied."
            }
        }
    }

    init {
        runCatching { Shizuku.addBinderReceivedListenerSticky(binderReceivedListener) }
        runCatching { Shizuku.addBinderDeadListener(binderDeadListener) }
        runCatching { Shizuku.addRequestPermissionResultListener(permissionResultListener) }
    }

    override val isCaptureReady: Boolean
        get() {
            val service = remote ?: return false
            if (!runCatching { service.asBinder().isBinderAlive }.getOrDefault(false)) return false
            val uid = runCatching { service.hostUid }.getOrDefault(-1)
            return (uid == SHELL_UID || uid == ROOT_UID) &&
                runCatching { service.isCaptureReady }.getOrDefault(false)
        }

    override val authorizedHostUid: Int?
        get() {
            val service = remote ?: return null
            if (!runCatching { service.asBinder().isBinderAlive }.getOrDefault(false)) return null
            val uid = runCatching { service.hostUid }.getOrNull() ?: return null
            return uid.takeIf { isCaptureReady && (it == SHELL_UID || it == ROOT_UID) }
        }

    override val lastError: String
        get() = runCatching { remote?.lastError }.getOrNull().orEmpty()

    override fun refreshConnectionStatus() {
        val existing = remote
        if (existing != null && runCatching { existing.asBinder().isBinderAlive }.getOrDefault(false)) {
            val uid = runCatching { existing.hostUid }.getOrDefault(-1)
            if (uid == SHELL_UID || uid == ROOT_UID) {
                val ready = runCatching { existing.isCaptureReady }.getOrDefault(false)
                val identity = if (uid == ROOT_UID) "root UID 0" else "shell UID 2000"
                _connectionStatus.value = if (ready) {
                    "Connected · $identity · audio attribution ready"
                } else {
                    "Connected · $identity · VOICE_CALL permission or audio attribution unavailable; capture disabled"
                }
                return
            }
            remote = null
            serviceConnection = null
        }
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            _connectionStatus.value = "Shizuku is not running. Start it, then reconnect here."
            return
        }
        if (runCatching { Shizuku.isPreV11() }.getOrDefault(true)) {
            _connectionStatus.value = "This Shizuku server version is not supported."
            return
        }
        val permission = runCatching { Shizuku.checkSelfPermission() }
            .getOrDefault(PackageManager.PERMISSION_DENIED)
        _connectionStatus.value = if (permission == PackageManager.PERMISSION_GRANTED) {
            "Shizuku is ready. Tap Connect to start the authorized capture service."
        } else {
            "Shizuku authorization is required."
        }
    }

    @MainThread
    override fun connectOrRequestPermission() {
        if (!runCatching { Shizuku.pingBinder() }.getOrDefault(false)) {
            _connectionStatus.value = "Shizuku is not running. Start it, then tap Connect again."
            return
        }
        val permission = runCatching { Shizuku.checkSelfPermission() }
            .getOrDefault(PackageManager.PERMISSION_DENIED)
        if (permission != PackageManager.PERMISSION_GRANTED) {
            _connectionStatus.value = "Waiting for Shizuku authorization…"
            runCatching { Shizuku.requestPermission(SHIZUKU_PERMISSION_REQUEST) }
                .onFailure { _connectionStatus.value = "Could not request Shizuku permission: ${it.message}" }
            return
        }
        bindUserService()
    }

    @MainThread
    private fun bindUserService() {
        if (remote != null || serviceConnection != null) return
        _connectionStatus.value = "Connecting to the Shizuku recorder process…"

        val newConnection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
                if (binder == null || !binder.isBinderAlive) {
                    remote = null
                    serviceConnection = null
                    _connectionStatus.value = "Shizuku returned an invalid recorder binder."
                    return
                }
                val api = IPrivilegedCallRecorder.Stub.asInterface(binder)
                val uid = runCatching { api.hostUid }.getOrDefault(-1)
                if (uid != SHELL_UID && uid != ROOT_UID) {
                    remote = null
                    serviceConnection = null
                    _connectionStatus.value = "Recorder process has unexpected UID $uid; capture is disabled."
                    runCatching { Shizuku.unbindUserService(userServiceArgs, this, true) }
                    return
                }
                remote = api
                val ready = runCatching { api.isCaptureReady }.getOrDefault(false)
                val identity = if (uid == ROOT_UID) "root UID 0" else "shell UID 2000"
                _connectionStatus.value = if (ready) {
                    "Connected · $identity · audio attribution ready"
                } else {
                    "Connected · $identity · VOICE_CALL permission or audio attribution unavailable; capture disabled"
                }
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                remote = null
                serviceConnection = null
                captureActive.set(false)
                _connectionStatus.value = "Shizuku recorder process disconnected."
            }
        }

        serviceConnection = newConnection
        runCatching {
            Shizuku.bindUserService(userServiceArgs, newConnection)
        }.onFailure {
            serviceConnection = null
            _connectionStatus.value = "Could not bind Shizuku recorder: ${it.message}"
        }
    }

    override suspend fun startVoiceCallCapture(
        output: ParcelFileDescriptor,
        sampleRate: Int,
        preferredChannels: Int,
    ): Int = withContext(Dispatchers.IO) {
        check(isCaptureReady) { "Connect and authorize the Shizuku recorder first." }
        check(captureActive.compareAndSet(false, true)) { "A privileged capture session is already active." }
        try {
            val api = remote ?: error("The Shizuku recorder disconnected.")
            val channels = api.startVoiceCallCapture(output, sampleRate, preferredChannels)
            if (channels !in 1..2) {
                throw IllegalStateException(
                    runCatching { api.lastError }.getOrNull().orEmpty()
                        .ifBlank { "VOICE_CALL is unavailable on this device." },
                )
            }
            check(remote === api && isCaptureReady) {
                "The Shizuku recorder disconnected during capture startup."
            }
            channels
        } catch (failure: Throwable) {
            captureActive.set(false)
            throw failure
        }
    }

    override suspend fun stopVoiceCallCapture(): Unit = withContext(Dispatchers.IO) {
        val api = remote ?: run {
            captureActive.set(false)
            throw IllegalStateException("The Shizuku recorder disconnected before it confirmed a clean stop.")
        }
        try {
            check(runCatching { api.asBinder().isBinderAlive }.getOrDefault(false)) {
                "The Shizuku recorder Binder is no longer alive."
            }
            api.stopVoiceCallCapture()
            val error = runCatching { api.lastError }.getOrNull().orEmpty()
            privilegedCaptureFailure(remoteStopSucceeded = true, backendError = error)?.let {
                throw IllegalStateException(it)
            }
        } finally {
            captureActive.set(false)
        }
    }

    override suspend fun inspect(): CaptureProviderStatus {
        refreshConnectionStatus()
        return if (isCaptureReady) {
            CaptureProviderStatus(descriptor, CaptureProviderAvailability.AVAILABLE)
        } else {
            CaptureProviderStatus(
                descriptor = descriptor,
                availability = CaptureProviderAvailability.REQUIRES_USER_ACTION,
                missingPermissions = setOf(CapturePermission.PROVIDER_DEFINED),
                explanation = connectionStatus.value,
            )
        }
    }

    override suspend fun start(request: CaptureRequest): CaptureSession {
        require(request.authorization.recordingAuthorizationConfirmed) {
            "Recording authorization must be confirmed before privileged capture."
        }
        require(request.authorization.participantConsentConfirmed) {
            "All required participant consent must be confirmed before privileged capture."
        }
        require(request.audioFormat.encoding == CaptureAudioEncoding.PCM_SIGNED_16_BIT) {
            "Shizuku capture currently supports signed 16-bit PCM only."
        }

        val temporaryPcm = File.createTempFile("shizuku-provider-", ".pcm", context.cacheDir)
        val pipe = try {
            ParcelFileDescriptor.createPipe()
        } catch (failure: Throwable) {
            temporaryPcm.delete()
            throw failure
        }
        val readEnd = pipe[0]
        val writeEnd = pipe[1]
        activeReadPipe = readEnd
        activeTemporaryPcm = temporaryPcm
        val actualChannels = try {
            startVoiceCallCapture(
                output = writeEnd,
                sampleRate = request.audioFormat.sampleRateHz,
                preferredChannels = request.audioFormat.channelCount,
            )
        } catch (failure: Throwable) {
            discardUnconfirmedPrivilegedCapture(readEnd, null, listOf(temporaryPcm))
            clearActiveCapture(readEnd, null, temporaryPcm)
            throw failure
        } finally {
            runCatching { writeEnd.close() }
        }

        if (actualChannels != request.audioFormat.channelCount) {
            runCatching { stopVoiceCallCapture() }
            discardUnconfirmedPrivilegedCapture(readEnd, null, listOf(temporaryPcm))
            clearActiveCapture(readEnd, null, temporaryPcm)
            throw IllegalStateException(
                "Shizuku returned $actualChannels channel(s), but the requested provider format requires ${request.audioFormat.channelCount}.",
            )
        }

        val copyJob = scope.async(Dispatchers.IO) {
            ParcelFileDescriptor.AutoCloseInputStream(readEnd).use { input ->
                FileOutputStream(temporaryPcm).use { output -> input.copyTo(output) }
            }
        }
        activeCopyJob = copyJob

        return object : CaptureSession {
            private val terminal = AtomicBoolean(false)

            override suspend fun stop(): CaptureOutput? {
                if (!terminal.compareAndSet(false, true)) return null
                try {
                    stopVoiceCallCapture()
                    withTimeout(PROVIDER_PIPE_DRAIN_TIMEOUT_MILLIS) { copyJob.await() }
                    val byteCount = temporaryPcm.length()
                    val bytesPerFrame = request.audioFormat.channelCount * 2L
                    if (byteCount <= 0L || byteCount % bytesPerFrame != 0L) {
                        throw IOException("Shizuku returned an empty or incomplete PCM frame stream.")
                    }
                    val output = object : CloseableCaptureOutput {
                        private val closed = AtomicBoolean(false)
                        override val audioFormat: CaptureAudioFormat = request.audioFormat
                        override val byteCount: Long = byteCount
                        override fun openStream() = FileInputStream(temporaryPcm)
                        override fun close() {
                            if (closed.compareAndSet(false, true)) temporaryPcm.delete()
                        }
                    }
                    clearActiveCapture(readEnd, copyJob, temporaryPcm)
                    return output
                } catch (failure: Throwable) {
                    discardUnconfirmedPrivilegedCapture(readEnd, copyJob, listOf(temporaryPcm))
                    clearActiveCapture(readEnd, copyJob, temporaryPcm)
                    throw failure
                }
            }

            override suspend fun cancel() {
                if (!terminal.compareAndSet(false, true)) return
                try {
                    runCatching { stopVoiceCallCapture() }
                } finally {
                    discardUnconfirmedPrivilegedCapture(readEnd, copyJob, listOf(temporaryPcm))
                    clearActiveCapture(readEnd, copyJob, temporaryPcm)
                }
            }
        }
    }

    private fun clearActiveCapture(reader: ParcelFileDescriptor, writer: Job?, file: File) {
        if (activeReadPipe === reader) activeReadPipe = null
        if (activeCopyJob === writer) activeCopyJob = null
        if (activeTemporaryPcm == file) activeTemporaryPcm = null
    }

    private companion object {
        const val PROVIDER_ID = "com.mojtaba.simcallrecorder.shizuku"
        const val SHIZUKU_PERMISSION_REQUEST = 5_713
        const val USER_SERVICE_VERSION = 2
        const val SHELL_UID = 2_000
        const val ROOT_UID = 0
        const val PROVIDER_PIPE_DRAIN_TIMEOUT_MILLIS = 5_000L
    }
}
