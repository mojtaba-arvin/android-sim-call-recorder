package com.mojtaba.simcallrecorder.recording

import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureCapability
import com.mojtaba.simcallrecorder.sdk.CaptureOutput
import com.mojtaba.simcallrecorder.sdk.CaptureProvider
import com.mojtaba.simcallrecorder.sdk.CaptureProviderAvailability
import com.mojtaba.simcallrecorder.sdk.CaptureProviderDescriptor
import com.mojtaba.simcallrecorder.sdk.CaptureProviderRegistry
import com.mojtaba.simcallrecorder.sdk.CaptureProviderStatus
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.CaptureSession
import java.io.ByteArrayInputStream
import java.io.File
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class ExternalCaptureProviderBackendTest {
    private lateinit var context: android.content.Context
    private lateinit var directory: File

    @Before
    fun cleanProviderRecordingDirectory() {
        context = RuntimeEnvironment.getApplication()
        directory = File(context.filesDir, "recordings")
        directory.deleteRecursively()
    }

    @Test
    fun providerOutputIsFinalizedAndOwnedByTheSdkRecordingDirectory() = runTest {
        val provider = FakeProvider(pcm = byteArrayOf(1, 0, 2, 0))
        val backend = backend(provider)
        val file = backend.start(request())

        assertFalse(file.exists())
        assertTrue(file.canonicalPath.startsWith(directory.canonicalPath + File.separator))
        val finalized = backend.stop()!!

        assertEquals(RecordingMode.EXTERNAL_PROVIDER, backend.mode)
        assertEquals(4L, finalized.dataBytes)
        assertEquals(16_000, finalized.sampleRate)
        assertEquals(1, finalized.channelCount)
        assertTrue(file.isFile)
        assertEquals("RIFF", String(file.readBytes(), 0, 4, Charsets.US_ASCII))
        assertArrayEquals(byteArrayOf(1, 0, 2, 0), file.readBytes().copyOfRange(44, 48))
        assertTrue(provider.stopped)
        assertFalse(provider.cancelled)
        assertTrue(File(file.parentFile, file.name + WavPcmFileWriter.DIGEST_SUFFIX).isFile)
    }

    @Test
    fun providerSpecificConsentPolicyCanRequireAuthorizationWithoutParticipantFlag() = runTest {
        val provider = FakeProvider(
            pcm = byteArrayOf(1, 0, 2, 0),
            consentPolicy = com.mojtaba.simcallrecorder.sdk.CaptureConsentPolicy.RECORDING_AUTHORIZATION,
        )
        val backend = backend(provider)
        backend.start(request().copy(participantConsentConfirmed = false))
        val finalized = backend.stop()

        assertEquals(4L, finalized?.dataBytes)
        assertTrue(provider.stopped)
    }

    @Test
    fun cancellationDiscardsProviderSessionAndDoesNotPromoteAWav() = runTest {
        val provider = FakeProvider(pcm = byteArrayOf(1, 0, 2, 0))
        val backend = backend(provider)
        val file = backend.start(request())

        backend.cancel()

        assertTrue(provider.cancelled)
        assertFalse(provider.stopped)
        assertFalse(file.exists())
        assertFalse(File(file.parentFile, file.name + ".part").exists())
    }

    @Test
    fun shortProviderOutputFailsClosedAndDoesNotLeaveAPlayableFile() = runTest {
        val provider = FakeProvider(pcm = byteArrayOf(1, 0), declaredByteCount = 4L)
        val backend = backend(provider)
        val file = backend.start(request())

        assertTrue(runCatching { backend.stop() }.isFailure)
        assertFalse(file.exists())
        assertFalse(File(file.parentFile, file.name + ".part").exists())
    }

    private fun backend(provider: FakeProvider) = ExternalCaptureProviderBackend(
        registry = CaptureProviderRegistry(setOf(provider)),
        context = context,
    )

    private fun request() = RecordingStartRequest(
        mode = RecordingMode.EXTERNAL_PROVIDER,
        callState = CallState.IDLE,
        simSlotIndex = -1,
        participantConsentConfirmed = true,
        providerId = FakeProvider.ID,
        providerSampleRateHz = 16_000,
        providerChannelCount = 1,
        recordingAuthorizationConfirmed = true,
    )

    private class FakeProvider(
        private val pcm: ByteArray,
        private val declaredByteCount: Long = pcm.size.toLong(),
        private val consentPolicy: com.mojtaba.simcallrecorder.sdk.CaptureConsentPolicy =
            com.mojtaba.simcallrecorder.sdk.CaptureConsentPolicy.ALL_PARTICIPANTS,
    ) : CaptureProvider {
        override val descriptor = CaptureProviderDescriptor(
            id = ID,
            displayName = "Test provider",
            capabilities = setOf(CaptureCapability.ACOUSTIC_MICROPHONE),
            consentPolicy = consentPolicy,
        )
        var stopped = false
        var cancelled = false

        override suspend fun inspect() = CaptureProviderStatus(
            descriptor = descriptor,
            availability = CaptureProviderAvailability.AVAILABLE,
        )

        override suspend fun start(request: CaptureRequest): CaptureSession {
            require(request.audioFormat == CaptureAudioFormat(16_000, 1))
            require(request.authorization.recordingAuthorizationConfirmed)
            if (descriptor.consentPolicy == com.mojtaba.simcallrecorder.sdk.CaptureConsentPolicy.ALL_PARTICIPANTS) {
                require(request.authorization.participantConsentConfirmed)
            }
            return object : CaptureSession {
                override suspend fun stop(): CaptureOutput {
                    stopped = true
                    return object : CaptureOutput {
                        override val audioFormat = request.audioFormat
                        override val byteCount = declaredByteCount
                        override fun openStream() = ByteArrayInputStream(pcm)
                    }
                }

                override suspend fun cancel() {
                    cancelled = true
                }
            }
        }

        companion object {
            const val ID = "test.external-provider"
        }
    }
}
