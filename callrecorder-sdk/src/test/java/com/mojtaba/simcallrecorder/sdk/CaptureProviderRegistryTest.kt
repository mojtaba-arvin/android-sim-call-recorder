package com.mojtaba.simcallrecorder.sdk

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

    private class FakeProvider(
        id: String,
        private val availability: CaptureProviderAvailability = CaptureProviderAvailability.AVAILABLE,
    ) : CaptureProvider {
        override val descriptor = CaptureProviderDescriptor(
            id = id,
            displayName = id,
            capabilities = setOf(CaptureCapability.ACOUSTIC_MICROPHONE),
        )
        var startCount = 0

        override suspend fun inspect() = CaptureProviderStatus(descriptor, availability)

        override suspend fun start(request: CaptureRequest): CaptureSession {
            startCount++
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
