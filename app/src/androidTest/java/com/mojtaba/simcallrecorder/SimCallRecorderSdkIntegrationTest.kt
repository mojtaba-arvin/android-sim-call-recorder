package com.mojtaba.simcallrecorder

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mojtaba.simcallrecorder.sdk.CaptureAudioFormat
import com.mojtaba.simcallrecorder.sdk.CaptureAuthorization
import com.mojtaba.simcallrecorder.sdk.CaptureRequest
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdkEntryPoint
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import dagger.hilt.android.EntryPointAccessors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SimCallRecorderSdkIntegrationTest {
    @Test
    @Suppress("DEPRECATION")
    fun mergedManifestDeclaresAudioRoutingPermission() {
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext
        val packageInfo = context.packageManager.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS,
        )

        assertTrue(
            packageInfo.requestedPermissions
                ?.contains(Manifest.permission.MODIFY_AUDIO_SETTINGS) == true,
        )
    }

    @Test
    fun publicFacadeIsAvailableAndExposesLiveEngineState() {
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext.applicationContext
        val sdk = EntryPointAccessors.fromApplication(
            context,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()

        assertNotNull(sdk)
        assertNotNull(sdk.recordingStatus.value)
        assertNotNull(sdk.automaticRecordingArmed.value)
        assertNotNull(sdk.audioInputDiagnostics.value)
        assertNotNull(sdk.captureProviderRegistry)
        assertNotNull(sdk.recordingSummaries.value)
        assertNotNull(sdk.observeLibraryRecordings())
        assertNotNull(sdk.observeCallEvents())
    }
    @Test
    fun debugProcessDeathHarnessRequiresShellDumpPermission() {
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext
        val activity = context.packageManager.getActivityInfo(
            android.content.ComponentName(
                context,
                ProcessDeathHarnessActivity::class.java,
            ),
            0,
        )

        assertTrue(activity.exported)
        org.junit.Assert.assertEquals(Manifest.permission.DUMP, activity.permission)

        val receiver = context.packageManager.getReceiverInfo(
            android.content.ComponentName(
                context,
                ProcessDeathHarnessReceiver::class.java,
            ),
            0,
        )
        assertTrue(receiver.exported)
        org.junit.Assert.assertEquals(Manifest.permission.DUMP, receiver.permission)
    }

    @Test
    fun manualSpeakerphoneCaptureDoesNotRequireCallHandleButPrivilegedModeDoes() {
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext.applicationContext
        val sdk = EntryPointAccessors.fromApplication(
            context,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()

        val manual = sdk.createStartRecordingIntent(
            mode = SdkRecordingMode.SPEAKERPHONE_MIC,
            callHandle = null,
            participantConsentConfirmed = true,
        )
        assertTrue(manual.component?.className?.endsWith("CallRecordingForegroundService") == true)
        assertEquals(-1, manual.getIntExtra("com.mojtaba.simcallrecorder.extra.SIM_SLOT_INDEX", -2))
        assertEquals("OFFHOOK", manual.getStringExtra("com.mojtaba.simcallrecorder.extra.CALL_STATE"))
        assertTrue(manual.getBooleanExtra("com.mojtaba.simcallrecorder.extra.PARTICIPANT_CONSENT", false))

        try {
            sdk.createStartRecordingIntent(
                mode = SdkRecordingMode.PRIVILEGED_CALL_AUDIO,
                callHandle = null,
                participantConsentConfirmed = true,
            )
            throw AssertionError("Privileged call audio must reject a missing call handle.")
        } catch (_: IllegalStateException) {
            // Expected: privileged call audio requires a live opaque call capability.
        }
    }

    @Test
    fun publicFacadeBuildsProviderStartAndCancelIntentsForTheSdkService() {
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext.applicationContext
        val sdk = EntryPointAccessors.fromApplication(
            context,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()
        val request = CaptureRequest(
            audioFormat = CaptureAudioFormat(sampleRateHz = 16_000, channelCount = 1),
            authorization = CaptureAuthorization(
                recordingAuthorizationConfirmed = true,
                participantConsentConfirmed = false,
            ),
        )

        val start = sdk.createStartProviderRecordingIntent("test.external-provider", request)
        assertTrue(start.component?.className?.endsWith("CallRecordingForegroundService") == true)
        assertEquals("com.mojtaba.simcallrecorder.action.START_PROVIDER_CAPTURE", start.action)
        assertEquals("test.external-provider", start.getStringExtra("com.mojtaba.simcallrecorder.extra.PROVIDER_ID"))
        assertEquals(16_000, start.getIntExtra("com.mojtaba.simcallrecorder.extra.PROVIDER_SAMPLE_RATE", -1))
        assertEquals(1, start.getIntExtra("com.mojtaba.simcallrecorder.extra.PROVIDER_CHANNEL_COUNT", -1))
        assertTrue(start.getBooleanExtra("com.mojtaba.simcallrecorder.extra.PROVIDER_RECORDING_AUTHORIZATION", false))
        assertTrue(!start.getBooleanExtra("com.mojtaba.simcallrecorder.extra.PARTICIPANT_CONSENT", true))

        val cancel = sdk.createCancelProviderRecordingIntent()
        assertEquals("com.mojtaba.simcallrecorder.action.CANCEL_PROVIDER_CAPTURE", cancel.action)
    }

}
