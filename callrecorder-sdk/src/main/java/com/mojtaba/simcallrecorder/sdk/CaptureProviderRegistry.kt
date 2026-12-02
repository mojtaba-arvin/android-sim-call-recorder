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
        require(status.descriptor.id == provider.descriptor.id) {
            "Provider status ID must match its registered descriptor ID."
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
        require(status.descriptor.id == provider.descriptor.id) {
            "Provider status ID must match its registered descriptor ID."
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

        when (provider.descriptor.consentPolicy) {
            CaptureConsentPolicy.NONE -> Unit
            CaptureConsentPolicy.RECORDING_AUTHORIZATION -> {
                if (!request.authorization.recordingAuthorizationConfirmed) {
                    throw CaptureProviderException(
                        CaptureProviderErrorCode.AUTHORIZATION_REQUIRED,
                        "Recording authorization must be confirmed before capture starts.",
                    )
                }
            }
            CaptureConsentPolicy.ALL_PARTICIPANTS -> {
                if (!request.authorization.recordingAuthorizationConfirmed ||
                    !request.authorization.participantConsentConfirmed
                ) {
                    throw CaptureProviderException(
                        CaptureProviderErrorCode.AUTHORIZATION_REQUIRED,
                        "Recording authorization and required participant consent must be confirmed.",
                    )
                }
            }
        }

        // Intentionally do not catch and retry: provider failures must remain visible to callers.
        return provider.start(request)
    }
}
