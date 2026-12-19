package com.mojtaba.simcallrecorder.external.core

import android.app.Application
import android.os.Bundle
import android.widget.TextView
import androidx.activity.ComponentActivity
import com.mojtaba.simcallrecorder.sdk.*
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

@HiltAndroidApp
class ExternalConsumerApplication : Application()

@AndroidEntryPoint
class ExternalConsumerActivity : ComponentActivity() {
    @Inject lateinit var sdk: SimCallRecorderSdk
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val entryPointSdk = EntryPointAccessors.fromApplication(applicationContext, SimCallRecorderSdkEntryPoint::class.java).simCallRecorderSdk()
        check(entryPointSdk === sdk)
        val status: StateFlow<SdkRecordingServiceState> = sdk.recordingStatus
        val summaries: StateFlow<List<SdkRecordingSummary>> = sdk.recordingSummaries
        val settings: StateFlow<SdkRecorderSettings> = sdk.sdkSettings
        val events: Flow<SdkCallEvent> = sdk.observeCallEvents()
        val open: suspend (SdkRecordingHandle) -> java.io.InputStream? = sdk::openRecording
        val permissions = sdk.permissionsFor(SdkPermissionPurpose.CALL_STATE)
        setContentView(TextView(this).apply {
            text = "Core AAR: ${status.value.name}; recordings=${summaries.value.size}; limit=${settings.value.storageLimitMb}; events=${events.javaClass.simpleName}; stream=${open.javaClass.simpleName}; permissions=${permissions.size}"
        })
    }
}
