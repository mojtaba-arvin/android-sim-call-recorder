package com.mojtaba.simcallrecorder.consumer.shizuku

import android.app.Application
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.shizuku.ShizukuProviderControl
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ShizukuConsumerSmokeApplication : Application()

@AndroidEntryPoint
class ShizukuConsumerSmokeActivity : ComponentActivity() {
    @Inject lateinit var sdk: SimCallRecorderSdk
    @Inject lateinit var shizukuControl: ShizukuProviderControl

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val providerId = "com.mojtaba.simcallrecorder.shizuku"
        check(providerId in sdk.captureProviderRegistry.providerIds()) {
            "The optional AAR must register the Shizuku CaptureProvider."
        }
        val request = CaptureRequest(
            audioFormat = CaptureAudioFormat(sampleRateHz = 48_000, channelCount = 1),
            authorization = CaptureAuthorization(
                recordingAuthorizationConfirmed = true,
                participantConsentConfirmed = true,
            ),
        )
        val startIntent = sdk.createStartProviderRecordingIntent(providerId, request)
        val stopIntent = sdk.createStopRecordingIntent()
        val cancelIntent = sdk.createCancelProviderRecordingIntent()
        shizukuControl.refreshConnectionStatus()

        setContentView(
            TextView(this).apply {
                text = "Optional Shizuku AAR consumer compile smoke: " +
                    "provider=${sdk.captureProviderRegistry.descriptor(providerId)?.displayName}, " +
                    "connection=${shizukuControl.connectionStatus.value}, " +
                    "start=${startIntent.action}, stop=${stopIntent.action}, cancel=${cancelIntent.action}"
            },
        )
    }
}
