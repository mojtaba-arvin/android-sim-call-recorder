package com.mojtaba.simcallrecorder.sdk

import java.io.InputStream

/** Audio sources a provider can supply. These describe a source, not a compatibility guarantee. */
enum class CaptureCapability {
    ACOUSTIC_MICROPHONE,
    PLATFORM_VOICE_RECOGNITION,
    PRIVILEGED_CALL_AUDIO,
}

/** Provider readiness is separate from permission grants and physical-device acceptance. */
enum class CaptureProviderAvailability {
    AVAILABLE,
    REQUIRES_PERMISSION,
    REQUIRES_USER_ACTION,
    UNAVAILABLE,
}

enum class CapturePermission {
    MICROPHONE,
    CALL_STATE,
    NOTIFICATION_ACCESS,
    PROVIDER_DEFINED,
}

enum class CaptureConsentPolicy {
    RECORDING_AUTHORIZATION,
    ALL_PARTICIPANTS,
}

enum class CaptureAudioEncoding {
    PCM_SIGNED_16_BIT,
}

data class CaptureAudioFormat(
    val sampleRateHz: Int,
    val channelCount: Int,
    val encoding: CaptureAudioEncoding = CaptureAudioEncoding.PCM_SIGNED_16_BIT,
) {
    init {
        require(sampleRateHz in 8_000..192_000) { "Sample rate must be between 8 kHz and 192 kHz." }
        require(channelCount in 1..2) { "Only mono or stereo PCM is currently supported." }
    }
}

data class CaptureProviderDescriptor(
    /** Stable reverse-domain or vendor-prefixed identifier; never use a display name as an ID. */
    val id: String,
    val displayName: String,
    val version: Int = 1,
    val capabilities: Set<CaptureCapability>,
    val consentPolicy: CaptureConsentPolicy = CaptureConsentPolicy.ALL_PARTICIPANTS,
) {
    init {
        require(id.matches(Regex("[a-z0-9][a-z0-9._-]{1,127}"))) {
            "Provider IDs must be stable lowercase identifiers (2–128 characters)."
        }
        require(displayName.isNotBlank()) { "Provider display name must not be blank." }
        require(version > 0) { "Provider version must be positive." }
        require(capabilities.isNotEmpty()) { "A provider must declare at least one capability." }
    }
}

data class CaptureProviderStatus(
    val descriptor: CaptureProviderDescriptor,
    val availability: CaptureProviderAvailability,
    val missingPermissions: Set<CapturePermission> = emptySet(),
    val explanation: String? = null,
)

data class CaptureAuthorization(
    /** The user confirmed they are authorized to initiate this recording. */
    val recordingAuthorizationConfirmed: Boolean,
    /** All required participants have provided the consent required by the host's policy. */
    val participantConsentConfirmed: Boolean,
)

data class CaptureRequest(
    val audioFormat: CaptureAudioFormat,
    val authorization: CaptureAuthorization,
)

/**
 * Third-party capture extension point.
 *
 * Implementations must be cancellation-cooperative, release platform resources on stop/cancel,
 * and never silently switch to another audio source. Availability only describes provider
 * readiness; it does not establish that both cellular call directions are audible.
 */
interface CaptureProvider {
    val descriptor: CaptureProviderDescriptor

    suspend fun inspect(): CaptureProviderStatus

    /** Starts only this provider. The SDK registry never retries another provider on failure. */
    suspend fun start(request: CaptureRequest): CaptureSession
}

/** A single started provider session. stop() finalizes output; cancel() discards it. */
interface CaptureSession {
    suspend fun stop(): CaptureOutput?
    suspend fun cancel()
}

/**
 * Provider output is a stream, not a filesystem path. The host owns the destination and must
 * validate and copy the stream before publishing a library item.
 */
interface CaptureOutput {
    val audioFormat: CaptureAudioFormat
    val byteCount: Long

    /** Returns a fresh stream positioned at byte zero. Caller owns and must close the stream. */
    fun openStream(): InputStream
}

/** Optional cleanup hook for outputs backed by temporary files or other host-managed resources. */
interface CloseableCaptureOutput : CaptureOutput, AutoCloseable

enum class CaptureProviderErrorCode {
    NOT_FOUND,
    NOT_AVAILABLE,
    AUTHORIZATION_REQUIRED,
    PROVIDER_FAILURE,
    INVALID_OUTPUT,
}

class CaptureProviderException(
    val code: CaptureProviderErrorCode,
    message: String,
    val recoverable: Boolean = false,
    cause: Throwable? = null,
) : Exception(message, cause)
