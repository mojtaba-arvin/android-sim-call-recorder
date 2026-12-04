package com.mojtaba.simcallrecorder.sdk.privileged

import android.os.ParcelFileDescriptor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Provider-neutral transport for an explicitly authorized privileged audio-capture process.
 * The core SDK depends on this contract only; an optional artifact owns any platform-specific
 * implementation, permissions, manifest components and runtime dependencies.
 */
interface PrivilegedCaptureTransport {
    val connectionStatus: StateFlow<String>
    val isCaptureReady: Boolean
    val authorizedHostUid: Int?
    val lastError: String

    fun refreshConnectionStatus()
    fun connectOrRequestPermission()
    suspend fun startVoiceCallCapture(
        output: ParcelFileDescriptor,
        sampleRate: Int,
        preferredChannels: Int,
    ): Int
    suspend fun stopVoiceCallCapture()
}

/** Used by a core-only consumer when no optional privileged provider artifact is installed. */
internal class UnavailablePrivilegedCaptureTransport : PrivilegedCaptureTransport {
    private val status = MutableStateFlow(
        "Shizuku capture is not installed. Add the optional callrecorder-sdk-shizuku artifact.",
    )
    override val connectionStatus: StateFlow<String> = status.asStateFlow()
    override val isCaptureReady: Boolean = false
    override val authorizedHostUid: Int? = null
    override val lastError: String = "The optional privileged capture provider is not installed."

    override fun refreshConnectionStatus() = Unit
    override fun connectOrRequestPermission() = Unit

    override suspend fun startVoiceCallCapture(
        output: ParcelFileDescriptor,
        sampleRate: Int,
        preferredChannels: Int,
    ): Int = throw UnsupportedOperationException(lastError)

    override suspend fun stopVoiceCallCapture() = Unit
}
