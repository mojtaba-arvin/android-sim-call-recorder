package com.mojtaba.simcallrecorder.sdk

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CaptureProviderRegistryTest {
    private val request = CaptureRequest(
        audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1),
        authorization = CaptureAuthorization(
            recordingAuthorizationConfirmed = true,
            participantConsentConfirmed = true,
        ),
    )

    @Test
    fun startsOnlyTheExplicitlySelectedProvider() = runTest {
        val first = FakeProvider("example.first")
        val second = FakeProvider("example.second")
        val registry = CaptureProviderRegistry(setOf(first, second))

        registry.start("example.second", request)

        assertEquals(0, first.startCount)
        assertEquals(1, second.startCount)
    }

    @Test
    fun unavailableExplicitProviderFailsWithoutFallback() = runTest {
        val unavailable = FakeProvider("example.unavailable", CaptureProviderAvailability.UNAVAILABLE)
        val available = FakeProvider("example.available")
        val registry = CaptureProviderRegistry(setOf(unavailable, available))

        try {
            registry.start("example.unavailable", request)
            fail("Expected the selected provider to fail closed.")
        } catch (error: CaptureProviderException) {
            assertEquals(CaptureProviderErrorCode.NOT_AVAILABLE, error.code)
        }

        assertEquals(0, unavailable.startCount)
        assertEquals(0, available.startCount)
    }

    @Test
    fun requiresAuthorizationAndParticipantConsent() = runTest {
        val provider = FakeProvider("example.consent")
        val registry = CaptureProviderRegistry(setOf(provider))
        val unauthorized = request.copy(
            authorization = CaptureAuthorization(
                recordingAuthorizationConfirmed = true,
                participantConsentConfirmed = false,
            ),
        )

        try {
            registry.start("example.consent", unauthorized)
            fail("Expected participant consent to be required.")
        } catch (error: CaptureProviderException) {
            assertEquals(CaptureProviderErrorCode.AUTHORIZATION_REQUIRED, error.code)
        }
        assertEquals(0, provider.startCount)
    }

    @Test
    fun unknownProviderDoesNotSelectAnotherProvider() = runTest {
        val provider = FakeProvider("example.registered")
        val registry = CaptureProviderRegistry(setOf(provider))

        try {
            registry.start("example.missing", request)
            fail("Expected an unknown provider error.")
        } catch (error: CaptureProviderException) {
            assertEquals(CaptureProviderErrorCode.NOT_FOUND, error.code)
        }
        assertEquals(0, provider.startCount)
    }

    @Test
    fun reportsRegisteredProviderStatus() = runTest {
        val provider = FakeProvider("example.status")
        val registry = CaptureProviderRegistry(setOf(provider))

        val status = registry.inspect().single()

        assertEquals("example.status", status.descriptor.id)
        assertEquals(CaptureProviderAvailability.AVAILABLE, status.availability)
        assertTrue(registry.providerIds().contains("example.status"))
        assertFalse(registry.providerIds().contains("example.missing"))
    }

    @Test
    fun exposesProviderDescriptorForForegroundServiceTypeSelection() {
        val provider = FakeProvider("example.descriptor")
        val registry = CaptureProviderRegistry(setOf(provider))

        assertEquals(provider.descriptor, registry.descriptor("example.descriptor"))
        assertNull(registry.descriptor("example.missing"))
    }

    @Test
    fun providerFailureIsPropagatedWithoutTryingAnotherProvider() = runTest {
        val failing = FakeProvider("example.failing", startFailure = true)
        val available = FakeProvider("example.other")
        val registry = CaptureProviderRegistry(setOf(failing, available))

        try {
            registry.start("example.failing", request)
            fail("Expected the selected provider failure to propagate.")
        } catch (error: CaptureProviderException) {
            assertEquals(CaptureProviderErrorCode.PROVIDER_FAILURE, error.code)
        }

        assertEquals(1, failing.startCount)
        assertEquals(0, available.startCount)
    }

    @Test
    fun serializesSessionsPerProviderUntilTheFirstSessionIsCancelled() = runTest {
        val provider = FakeProvider("example.serial")
        val registry = CaptureProviderRegistry(setOf(provider))
        val firstSession = registry.start("example.serial", request)

        val secondStart = async { registry.start("example.serial", request) }
        runCurrent()
        assertFalse("A second session must wait while the first is active.", secondStart.isCompleted)
        assertEquals(1, provider.startCount)

        firstSession.cancel()
        val secondSession = secondStart.await()
        assertEquals(2, provider.startCount)
        secondSession.stop()
    }

    @Test
    fun stoppingASessionReleasesItsSlotExactlyOnce() = runTest {
        val provider = FakeProvider("example.stop")
        val registry = CaptureProviderRegistry(setOf(provider))
        val firstSession = registry.start("example.stop", request)

        assertEquals(0L, firstSession.stop()!!.byteCount)
        assertNull(firstSession.stop())
        val secondSession = registry.start("example.stop", request)
        assertEquals(2, provider.startCount)
        secondSession.cancel()
    }

    @Test
    fun failedProviderStartReleasesItsSessionSlot() = runTest {
        val provider = FakeProvider("example.retry", startFailure = true)
        val registry = CaptureProviderRegistry(setOf(provider))

        try {
            registry.start("example.retry", request)
            fail("Expected provider start to fail.")
        } catch (error: CaptureProviderException) {
            assertEquals(CaptureProviderErrorCode.PROVIDER_FAILURE, error.code)
        }

        // A later call must not remain blocked by a lock leaked from the failed start.
        val nextAttempt = async { registry.start("example.retry", request) }
        runCurrent()
        assertTrue(nextAttempt.isCompleted)
        assertEquals(2, provider.startCount)
        nextAttempt.await().cancel()
    }

    @Test
    fun duplicateProviderIdsAreRejectedAtRegistryConstruction() {
        try {
            CaptureProviderRegistry(setOf(FakeProvider("example.duplicate"), FakeProvider("example.duplicate")))
            fail("Expected duplicate provider IDs to be rejected.")
        } catch (error: IllegalArgumentException) {
            assertTrue(error.message.orEmpty().contains("unique"))
        }
    }

    private class FakeProvider(
        id: String,
        private val availability: CaptureProviderAvailability = CaptureProviderAvailability.AVAILABLE,
        startFailure: Boolean = false,
    ) : CaptureProvider {
        private var failNextStart = startFailure
        override val descriptor = CaptureProviderDescriptor(
            id = id,
            displayName = id,
            capabilities = setOf(CaptureCapability.ACOUSTIC_MICROPHONE),
        )
        var startCount = 0

        override suspend fun inspect() = CaptureProviderStatus(descriptor, availability)

        override suspend fun start(request: CaptureRequest): CaptureSession {
            startCount++
            if (failNextStart) {
                failNextStart = false
                throw CaptureProviderException(CaptureProviderErrorCode.PROVIDER_FAILURE, "fixture failure")
            }
            return object : CaptureSession {
                override suspend fun stop(): CaptureOutput = object : CaptureOutput {
                    override val audioFormat = request.audioFormat
                    override val byteCount = 0L
                    override fun openStream(): InputStream = ByteArrayInputStream(byteArrayOf())
                }
                override suspend fun cancel() = Unit
            }
        }
    }
}
