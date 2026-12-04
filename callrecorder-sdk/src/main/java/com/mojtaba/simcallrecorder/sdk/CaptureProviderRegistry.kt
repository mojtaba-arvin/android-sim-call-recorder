package com.mojtaba.simcallrecorder.sdk

import kotlinx.coroutines.sync.Mutex
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Resolves providers by their stable ID. A requested provider is either started or fails; there
 * is deliberately no "best available" fallback in this registry.
 *
 * At most one session per provider ID may be active at a time. Different provider IDs are
 * independent. A provider's slot is released only after its session's stop/cancel operation
 * returns or throws; callers must always terminate sessions they start.
 */
@Singleton
class CaptureProviderRegistry @Inject constructor(
    providers: Set<@JvmSuppressWildcards CaptureProvider>,
) {
    private val providersById: Map<String, CaptureProvider>
    private val sessionLocks: Map<String, Mutex>

    init {
        val indexed = providers.associateBy { it.descriptor.id }
        require(indexed.size == providers.size) {
            "Capture provider IDs must be unique within the host application."
        }
        providersById = indexed.toSortedMap()
        sessionLocks = providersById.keys.associateWith { Mutex() }
    }

    fun providerIds(): Set<String> = providersById.keys

    /** Read the registered capability declaration before foreground-service type promotion. */
    fun descriptor(providerId: String): CaptureProviderDescriptor? = providersById[providerId]?.descriptor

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
        val sessionLock = sessionLocks.getValue(providerId)
        sessionLock.lock()
        try {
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

            // Do not catch and retry: provider failures remain visible to callers.
            return SessionLease(provider.start(request), sessionLock)
        } catch (failure: Throwable) {
            sessionLock.unlock()
            throw failure
        }
    }

    /**
     * Holds the provider's exclusive session slot until stop/cancel has completed. The terminal
     * operation is single-shot: concurrent or repeated terminal calls cannot double-release the
     * lock or invoke provider cleanup twice.
     */
    private class SessionLease(
        private val delegate: CaptureSession,
        private val lock: Mutex,
    ) : CaptureSession {
        private val terminalLock = Any()
        private var terminal = false

        override suspend fun stop(): CaptureOutput? {
            if (!claimTerminal()) return null
            return try {
                delegate.stop()
            } finally {
                lock.unlock()
            }
        }

        override suspend fun cancel() {
            if (!claimTerminal()) return
            try {
                delegate.cancel()
            } finally {
                lock.unlock()
            }
        }

        private fun claimTerminal(): Boolean = synchronized(terminalLock) {
            if (terminal) false else {
                terminal = true
                true
            }
        }
    }
}
