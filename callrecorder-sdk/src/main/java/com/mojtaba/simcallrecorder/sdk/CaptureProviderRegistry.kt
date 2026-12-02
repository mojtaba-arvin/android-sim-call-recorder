package com.mojtaba.simcallrecorder.sdk

import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves providers by their stable ID. A requested provider is either started or fails; there
 * is deliberately no "best available" fallback in this registry.
 */
@Singleton
class CaptureProviderRegistry @Inject constructor(
    providers: Set<@JvmSuppressWildcards CaptureProvider>,
) {
    private val providersById: Map<String, CaptureProvider>

    init {
        val indexed = providers.associateBy { it.descriptor.id }
        require(indexed.size == providers.size) {
            "Capture provider IDs must be unique within the host application."
        }
        providersById = indexed.toSortedMap()
    }

    fun providerIds(): Set<String> = providersById.keys

    suspend fun inspect(): List<CaptureProviderStatus> = providersById.values.map { provider ->
        val status = provider.inspect()
        require(status.descriptor == provider.descriptor) {
            "Provider status descriptor must match its registered descriptor."
        }
        status
    }

    suspend fun start(providerId: String, request: CaptureRequest): CaptureSession {
        val provider = providersById[providerId]
            ?: throw CaptureProviderException(
                CaptureProviderErrorCode.NOT_FOUND,
                "No capture provider is registered with ID '$providerId'.",
            )

        val status = provider.inspect()
        require(status.descriptor == provider.descriptor) {
            "Provider status descriptor must match its registered descriptor."
        }
        if (status.availability != CaptureProviderAvailability.AVAILABLE ||
            status.missingPermissions.isNotEmpty()
        ) {
            throw CaptureProviderException(
                CaptureProviderErrorCode.NOT_AVAILABLE,
                status.explanation ?: "The selected capture provider is not available.",
                recoverable = true,
            )
        }

        if (!request.authorization.recordingAuthorizationConfirmed) {
            throw CaptureProviderException(
                CaptureProviderErrorCode.AUTHORIZATION_REQUIRED,
                "Recording authorization must be confirmed before capture starts.",
            )
        }
        if (provider.descriptor.consentPolicy == CaptureConsentPolicy.ALL_PARTICIPANTS &&
            !request.authorization.participantConsentConfirmed
        ) {
            throw CaptureProviderException(
                CaptureProviderErrorCode.AUTHORIZATION_REQUIRED,
                "Required participant consent must be confirmed before capture starts.",
            )
        }

        // Intentionally do not catch and retry: provider failures must remain visible to callers.
        return provider.start(request)
    }
}
