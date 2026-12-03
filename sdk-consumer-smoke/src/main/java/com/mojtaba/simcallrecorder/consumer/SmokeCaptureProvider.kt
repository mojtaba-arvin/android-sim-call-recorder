package com.mojtaba.simcallrecorder.consumer

import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureCapability
import com.mojtaba.simcallrecorder.sdk.CaptureOutput
import com.mojtaba.simcallrecorder.sdk.CaptureProvider
import com.mojtaba.simcallrecorder.sdk.CaptureProviderAvailability
import com.mojtaba.simcallrecorder.sdk.CaptureProviderDescriptor
import com.mojtaba.simcallrecorder.sdk.CaptureProviderStatus
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.CaptureSession
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import java.io.ByteArrayInputStream
import java.io.InputStream
import javax.inject.Inject

/** Minimal third-party implementation compiled from the consumer module, not SDK internals. */
class SmokeCaptureProvider @Inject constructor() : CaptureProvider {
    override val descriptor = CaptureProviderDescriptor(
        id = "example.consumer-smoke",
        displayName = "Consumer compile-only provider",
        capabilities = setOf(CaptureCapability.ACOUSTIC_MICROPHONE),
    )

    override suspend fun inspect() = CaptureProviderStatus(
        descriptor = descriptor,
        availability = CaptureProviderAvailability.AVAILABLE,
    )

    override suspend fun start(request: CaptureRequest): CaptureSession {
        require(request.authorization.recordingAuthorizationConfirmed)
        require(request.authorization.participantConsentConfirmed)
        val pcmSilence = ByteArray(request.audioFormat.sampleRateHz * request.audioFormat.channelCount * 2)
        return object : CaptureSession {
            override suspend fun stop(): CaptureOutput = object : CaptureOutput {
                override val audioFormat: CaptureAudioFormat = request.audioFormat
                override val byteCount: Long = pcmSilence.size.toLong()
                override fun openStream(): InputStream = ByteArrayInputStream(pcmSilence)
            }
            override suspend fun cancel() = Unit
        }
    }
}

@Module
@InstallIn(SingletonComponent::class)
abstract class ConsumerCaptureProviderModule {
    @Binds
    @IntoSet
    abstract fun bindSmokeProvider(provider: SmokeCaptureProvider): CaptureProvider
}
