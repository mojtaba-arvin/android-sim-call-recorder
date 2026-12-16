package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.Composable
import com.mojtaba.simcallrecorder.OptionalGhifIntegration
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

internal const val GHIF_TELEMETRY_CONTRACT_STABLE = true
internal const val GHIF_TELEMETRY_DEPLOYMENT_QUALIFIED = false

class GhifIntegrationImpl(context: Context) : OptionalGhifIntegration {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val queue = GhifTelemetryQueue(appContext)
    private val tokenStore = GhifSessionStore(appContext)
    private val uploadStateStore = GhifUploadStateStore(appContext)
    private val api: GhifApiClient? = runCatching {
        val metadata = appContext.packageManager
            .getApplicationInfo(appContext.packageName, 128)
            .metaData
        val baseUrl = metadata?.getString(GHIF_API_METADATA)?.takeIf(String::isNotBlank)
            ?: return@runCatching null
        GhifApiClient(baseUrl)
    }.getOrNull()
    private val auth: GhifAuthRepository? = api?.let {
        GhifAuthRepository(it, tokenStore, GhifInstallationIdentity(appContext), queue)
    }
    private val launchEventRecorded = AtomicBoolean(false)
    private val foregroundFlushInProgress = AtomicBoolean(false)

    val isConfigured: Boolean
        get() = api != null && auth != null

    val telemetryAvailable: Boolean
        get() = GHIF_TELEMETRY_CONTRACT_STABLE && GHIF_TELEMETRY_DEPLOYMENT_QUALIFIED && isConfigured

    fun telemetryEnabled(): Boolean =
        telemetryAvailable && preferences.getBoolean(TELEMETRY_OPT_IN, false)

    internal fun inspectSession(): GhifSessionProjection? = requireAuth().inspectSession()

    fun registerFcmPushToken(token: String): GhifPushTokenRegistration =
        withGhifAccess { requireApi().registerPushToken(it, "fcm", "android", token) }

    fun revokeFcmPushToken() {
        try {
            withGhifAccess { requireApi().revokePushToken(it, "fcm") }
        } catch (failure: GhifApiException) {
            if (failure.statusCode != 404 && failure.statusCode != 409) throw failure
        }
    }

    internal fun requestOtp(phone: String): GhifOtpChallenge = requireApi().requestOtp(phone)

    internal fun verifyOtp(challengeId: String, code: String): GhifSessionProjection? {
        requireAuth().verifyOtp(challengeId, code, "Ghif Android")
        if (!preferences.edit().putBoolean(TELEMETRY_OPT_IN, false).commit()) {
            queue.discardPending()
            throw IllegalStateException("Unable to reset telemetry consent for the new account session.")
        }
        return requireAuth().inspectSession()
    }

    internal fun uploadRecording(uri: Uri): GhifRecording {
        val file = copyRecordingToPrivateQueue(uri)
        val durationMs = recordingDurationMs(file)
        return try {
            val result = GhifRecordingUploader(
                requireApi(),
                uploadStateStore,
                { requireAuth().currentAccessToken() },
                { requireAuth().refreshAccessToken() },
            ).upload(file, durationMs)
            if (!preferences.edit().putString(LAST_RECORDING_ID, result.id).commit()) {
                throw IllegalStateException("Unable to persist the uploaded recording reference.")
            }
            file.delete()
            result
        } catch (failure: Exception) {
            throw failure
        }
    }

    fun lastRecordingId(): String? = preferences.getString(LAST_RECORDING_ID, null)

    internal fun recordingProcessingStatus(recordingId: String): GhifRecordingProcessingStatus =
        withRecordingAccess { requireApi().getRecordingProcessingStatus(it, recordingId) }

    internal fun recordingProcessingResult(recordingId: String): GhifRecordingProcessingResult =
        withRecordingAccess { requireApi().getRecordingProcessingResult(it, recordingId) }

    private fun <T> withRecordingAccess(action: (String) -> T): T = withGhifAccess(action)

    private fun <T> withGhifAccess(action: (String) -> T): T {
        val token = requireAuth().currentAccessToken()
        return try {
            action(token)
        } catch (failure: GhifApiException) {
            if (failure.statusCode != 401) throw failure
            action(requireAuth().refreshAccessToken())
        }
    }

    private fun copyRecordingToPrivateQueue(uri: Uri): File {
        val mimeType = appContext.contentResolver.getType(uri)?.lowercase()
        if (mimeType != null && mimeType !in SUPPORTED_WAV_MIME_TYPES) {
            throw IllegalArgumentException("Only WAV recordings can be uploaded to Ghif.")
        }
        val directory = File(appContext.filesDir, "ghif-upload-queue")
        if (!directory.exists() && !directory.mkdirs()) {
            throw IllegalStateException("Unable to create the private Ghif upload queue.")
        }
        val temporary = File(directory, "." + UUID.randomUUID() + ".tmp")
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        try {
            val input = appContext.contentResolver.openInputStream(uri)
                ?: throw IllegalArgumentException("The selected recording cannot be opened.")
            input.use { source ->
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > MAX_RECORDING_BYTES) {
                            throw IllegalArgumentException("Recording exceeds the 512 MiB upload limit.")
                        }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                    }
                    output.fd.sync()
                }
            }
            if (size < MIN_RECORDING_BYTES) {
                throw IllegalArgumentException("The selected recording is empty or truncated.")
            }
            val sha256 = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
            val destination = File(directory, sha256 + ".wav")
            if (destination.exists()) {
                if (destination.length() != size || sha256(destination) != sha256) {
                    throw IllegalStateException("A private queued recording conflicts with its content hash.")
                }
                temporary.delete()
                return destination
            }
            if (!temporary.renameTo(destination)) {
                throw IllegalStateException("Unable to persist the selected recording for retry.")
            }
            return destination
        } catch (failure: Exception) {
            temporary.delete()
            throw failure
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(COPY_BUFFER_BYTES)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun recordingDurationMs(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                ?: throw IllegalArgumentException("The WAV recording duration could not be verified.")
            if (duration !in 1L..MAX_RECORDING_DURATION_MS) {
                throw IllegalArgumentException("Recording duration is outside the supported range.")
            }
            duration
        } finally {
            retriever.release()
        }
    }

    fun setTelemetryOptIn(enabled: Boolean) {
        if (enabled && !telemetryAvailable) {
            throw IllegalStateException("Telemetry requires a stable Ghif event contract and qualified deployment.")
        }
        if (enabled) {
            requireAuth().inspectSession()
                ?: throw IllegalStateException("Sign in before enabling product telemetry.")
            if (!preferences.edit().putBoolean(TELEMETRY_OPT_IN, true).commit()) {
                throw IllegalStateException("The telemetry preference could not be saved.")
            }
        } else {
            if (!preferences.edit().putBoolean(TELEMETRY_OPT_IN, false).commit()) {
                throw IllegalStateException("The telemetry preference could not be saved.")
            }
            queue.discardPending()
        }
    }

    fun signOut() {
        var failure: Exception? = null
        if (telemetryEnabled()) {
            try {
                telemetryRepository(enabled = true).onLogout()
            } catch (caught: Exception) {
                failure = caught
            }
        }
        if (api != null && auth != null) {
            try {
                revokeFcmPushToken()
            } catch (caught: Exception) {
                if (failure == null) failure = caught
            }
        }
        try {
            requireAuth().logout()
        } catch (caught: Exception) {
            if (failure == null) failure = caught
        }
        val preferenceCleared = preferences.edit()
            .putBoolean(TELEMETRY_OPT_IN, false)
            .remove(LAST_RECORDING_ID)
            .commit()
        try {
            queue.discardPending()
        } catch (caught: Exception) {
            if (failure == null) failure = caught
        }
        if (!preferenceCleared && failure == null) {
            failure = IllegalStateException("Unable to clear local Ghif account preferences.")
        }
        failure?.let { throw it }
    }

    override fun onForeground() {
        if (!telemetryEnabled() || !foregroundFlushInProgress.compareAndSet(false, true)) return
        try {
            val session = runCatching { requireAuth().inspectSession() }.getOrNull() ?: return
            val telemetry = telemetryRepository(enabled = true)
            if (launchEventRecorded.compareAndSet(false, true)) {
                try {
                    if (!telemetry.appOpened(session.sessionId, appVersion(), "launcher")) {
                        launchEventRecorded.set(false)
                    }
                } catch (failure: Exception) {
                    launchEventRecorded.set(false)
                    throw failure
                }
            }
            telemetry.flush()
        } finally {
            foregroundFlushInProgress.set(false)
        }
    }

    @Composable
    override fun Content() {
        GhifAccountSettingsScreen(this)
    }

    private fun telemetryRepository(enabled: Boolean): GhifTelemetryRepository {
        val client = requireApi()
        return GhifTelemetryRepository(client, client, tokenStore, queue, enabled = enabled)
    }

    private fun requireApi(): GhifApiClient =
        api ?: throw IllegalStateException("This Ghif build has no valid HTTPS API origin configured.")

    private fun requireAuth(): GhifAuthRepository =
        auth ?: throw IllegalStateException("Ghif account services are not configured in this build.")

    private fun appVersion(): String =
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "0.1.0"

    private companion object {
        const val PREFERENCES = "ghif_product_preferences"
        const val TELEMETRY_OPT_IN = "telemetry_opt_in"
        const val LAST_RECORDING_ID = "last_recording_id"
        const val COPY_BUFFER_BYTES = 1024 * 1024
        const val MIN_RECORDING_BYTES = 16L
        const val MAX_RECORDING_BYTES = 536_870_912L
        const val MAX_RECORDING_DURATION_MS = 14_400_000L
        val SUPPORTED_WAV_MIME_TYPES = setOf("audio/wav", "audio/x-wav", "audio/wave")
        const val GHIF_API_METADATA = "com.mojtaba.simcallrecorder.GHIF_API_BASE_URL"
    }
}
