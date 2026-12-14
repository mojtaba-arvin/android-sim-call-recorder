package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import androidx.compose.runtime.Composable
import com.mojtaba.simcallrecorder.OptionalGhifIntegration
import java.util.concurrent.atomic.AtomicBoolean

internal const val GHIF_TELEMETRY_CONTRACT_STABLE = false
internal const val GHIF_TELEMETRY_DEPLOYMENT_QUALIFIED = false

class GhifIntegrationImpl(context: Context) : OptionalGhifIntegration {
    private val appContext = context.applicationContext
    private val preferences = appContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
    private val queue = GhifTelemetryQueue(appContext)
    private val tokenStore = GhifSessionStore(appContext)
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

    internal fun requestOtp(phone: String): GhifOtpChallenge = requireApi().requestOtp(phone)

    internal fun verifyOtp(challengeId: String, code: String): GhifSessionProjection? {
        requireAuth().verifyOtp(challengeId, code, "Ghif Android")
        if (!preferences.edit().putBoolean(TELEMETRY_OPT_IN, false).commit()) {
            queue.discardPending()
            throw IllegalStateException("Unable to reset telemetry consent for the new account session.")
        }
        return requireAuth().inspectSession()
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
        try {
            if (telemetryEnabled()) telemetryRepository(enabled = true).onLogout()
            requireAuth().logout()
        } catch (caught: Exception) {
            failure = caught
        }
        val preferenceCleared = preferences.edit().putBoolean(TELEMETRY_OPT_IN, false).commit()
        try {
            queue.discardPending()
        } catch (caught: Exception) {
            if (failure == null) failure = caught
        }
        if (!preferenceCleared && failure == null) {
            failure = IllegalStateException("Unable to clear the local telemetry preference.")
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
        const val GHIF_API_METADATA = "com.mojtaba.simcallrecorder.GHIF_API_BASE_URL"
    }
}
