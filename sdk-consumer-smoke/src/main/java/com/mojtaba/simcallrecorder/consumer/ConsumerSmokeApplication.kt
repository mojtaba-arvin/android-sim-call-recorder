package com.mojtaba.simcallrecorder.consumer

import androidx.activity.ComponentActivity
import android.app.Application
import android.os.Bundle
import android.widget.TextView
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureProviderRegistry
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.SdkPermissionPurpose
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecordingServiceState
import com.mojtaba.simcallrecorder.sdk.SdkRecordingSummary
import com.mojtaba.simcallrecorder.sdk.SdkCallEvent
import com.mojtaba.simcallrecorder.sdk.SdkRecordingHandle
import com.mojtaba.simcallrecorder.sdk.SdkRecorderSettings
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdkEntryPoint
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@HiltAndroidApp
class ConsumerSmokeApplication : Application()

@AndroidEntryPoint
class ConsumerSmokeActivity : ComponentActivity() {
    @Inject lateinit var sdk: SimCallRecorderSdk

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Compile-time contract: only documented public SDK packages and SDK-owned public models.
        val entryPointSdk = EntryPointAccessors.fromApplication(
            applicationContext,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()
        check(entryPointSdk === sdk) { "Hilt injection and the documented SDK entry point must resolve the same singleton." }
        val providerRegistry: CaptureProviderRegistry = sdk.captureProviderRegistry
        val providerIds: Set<String> = providerRegistry.providerIds()
        val providerDescriptor = requireNotNull(providerRegistry.descriptor("example.consumer-smoke"))
        val providerRequest = CaptureRequest(
            audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1),
            authorization = CaptureAuthorization(
                recordingAuthorizationConfirmed = true,
                participantConsentConfirmed = true,
            ),
        )
        val providerStartIntent = sdk.createStartProviderRecordingIntent(providerDescriptor.id, providerRequest)
        val providerCancelIntent = sdk.createCancelProviderRecordingIntent()
        val status: StateFlow<SdkRecordingServiceState> = sdk.recordingStatus
        val automaticArmed: StateFlow<Boolean> = sdk.automaticRecordingArmed
        val recordings: StateFlow<List<SdkRecordingSummary>> = sdk.recordingSummaries
        val filtered: Flow<List<SdkRecordingSummary>> = sdk.observeLibraryRecordings()
        val callEvents: Flow<SdkCallEvent> = sdk.observeCallEvents()
        val openRecording: suspend (SdkRecordingHandle) -> java.io.InputStream? = sdk::openRecording
        val permissionNames: List<String> = sdk.permissionsFor(SdkPermissionPurpose.CALL_STATE)
        val missing: List<String> = sdk.missingPermissions(SdkPermissionPurpose.CALL_STATE)
        val mode: SdkRecordingMode = SdkRecordingMode.PRIVILEGED_CALL_AUDIO
        val strategy = sdk.captureStrategySnapshot()
        val sdkSettings: StateFlow<SdkRecorderSettings> = sdk.sdkSettings
        val stopIntent = sdk.createStopRecordingIntent()
        val startIntent = sdk.createArmAutomaticRecordingIntent(
            mode = mode,
            participantConsentConfirmed = true,
        )

        setContentView(
            TextView(this).apply {
                text = "SDK AAR consumer compile smoke: " +
                    "status=${status.value.name}, armed=${automaticArmed.value}, " +
                    "recordings=${recordings.value.size}, filtered=${filtered.javaClass.simpleName}, " +
                    "callEvents=${callEvents.javaClass.simpleName}, streamApi=${openRecording.javaClass.simpleName}, " +
                    "permissions=${permissionNames.size}, missing=${missing.size}, " +
                    "strategies=${strategy.options.size}, providers=${providerIds.size}, " +
                    "storageLimitMb=${sdkSettings.value.storageLimitMb}, " +
                    "intents=${stopIntent.action}/${startIntent.action}/${providerStartIntent.action}/${providerCancelIntent.action}"
            },
        )
    }
}
