package com.mojtaba.simcallrecorder

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.content.ContextCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecordingFilter
import com.mojtaba.simcallrecorder.sdk.SdkRecordingStatus
import com.mojtaba.simcallrecorder.sdk.SdkRecordingServiceState
import com.mojtaba.simcallrecorder.sdk.SdkAudioSource
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdkEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Exercises the real Android foreground Service and Activity lifecycle with an emulator microphone.
 *
 * The OFFHOOK event is intentionally synthetic: these tests validate Android Service ownership,
 * Activity recreation, and WAV/Room teardown, not cellular telephony or two-way call audio.
 */
@RunWith(AndroidJUnit4::class)
class ForegroundServiceLifecycleInstrumentedTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext

    @get:Rule
    val recordAudioPermissionRule: GrantPermissionRule =
        GrantPermissionRule.grant(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.READ_PHONE_STATE,
        )

    @Test
    fun activeCaptureSurvivesActivityRecreationAndServiceDestructionFinalizesRecord() = runBlocking {
        val sdk = EntryPointAccessors.fromApplication(
            context.applicationContext,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()

        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                executeShellCommand("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
            }
            scenario.onActivity { activity ->
                ContextCompat.startForegroundService(
                    activity,
                    sdk.createArmAutomaticRecordingIntent(
                        SdkRecordingMode.SPEAKERPHONE_MIC,
                        participantConsentConfirmed = true,
                    ),
                )
            }
            withTimeout(30_000) { sdk.automaticRecordingArmed.first { it } }
            scenario.onActivity { activity ->
                activity.startService(
                    sdk.createStartRecordingIntent(
                        mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                        callHandle = null,
                        participantConsentConfirmed = true,
                    )
                        .putExtra("com.mojtaba.simcallrecorder.extra.AUTOMATIC_TRIGGER", true)
                        .putExtra("com.mojtaba.simcallrecorder.extra.TEST_DISABLE_CALL_END_WATCH", true),
                )
            }

            val activeStatus = awaitStatus(sdk) { it == SdkRecordingServiceState.RECORDING }
            assertEquals(SdkRecordingServiceState.RECORDING, activeStatus)
            val activeNotificationText = awaitNotificationText { it.startsWith("Recording active") }
            assertTrue(
                "The foreground notification must expose the actual selected backend.",
                activeNotificationText.contains("Speakerphone + MIC acoustic capture"),
            )
            assertTrue(
                "The notification must retain why Shizuku was not selected.",
                activeNotificationText.contains("fallback: Shizuku"),
            )
            val activeRecord = sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                records.any { it.status == SdkRecordingStatus.RECORDING }
            }.single { it.status == SdkRecordingStatus.RECORDING }
            assertEquals(SdkRecordingMode.SPEAKERPHONE_MIC, activeRecord.recordingMode)
            assertEquals(SdkAudioSource.MICROPHONE, activeRecord.audioSource)

            // Recreating the UI must not stop or replace the independent foreground Service.
            scenario.recreate()
            val afterRecreation = awaitStatus(sdk) { it == SdkRecordingServiceState.RECORDING }
            assertEquals(activeStatus, afterRecreation)

            // Give AudioRecord/WAV writer enough time to persist real PCM before teardown.
            delay(1_500)

            // This bypasses the normal ACTION_STOP path and exercises Service.onDestroy().
            scenario.onActivity { activity ->
                activity.stopService(sdk.createStopRecordingIntent())
            }

            val completed = withTimeout(30_000) {
                sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                    records.any { it.status == SdkRecordingStatus.COMPLETED && it.byteCount > 0L }
                }
            }
            assertTrue(
                "Service destruction must finalize a non-empty WAV and commit its Room row.",
                completed.any { it.status == SdkRecordingStatus.COMPLETED && it.byteCount > 0L },
            )
        } finally {
            // Do not leak a foreground Service if an assertion fails midway through the test.
            context.stopService(sdk.createStopRecordingIntent())
            scenario.close()
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun automaticMonitoringDisarmsWhenMicrophoneAppOpIsDenied() = runBlocking {
        val sdk = EntryPointAccessors.fromApplication(
            context.applicationContext,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        try {
            // Use the same package-manager grant path as the lifecycle test above. Runtime
            // permission state and AppOps state are distinct gates, so assert both before
            // testing the later revocation transition.
            executeShellCommand(
                "pm grant ${context.packageName} ${Manifest.permission.POST_NOTIFICATIONS}",
            )
            executeShellCommand("appops set --uid ${context.packageName} POST_NOTIFICATION allow")
            executeShellCommand("appops set --uid ${context.packageName} RECORD_AUDIO allow")
            assertEquals(
                PackageManager.PERMISSION_GRANTED,
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO),
            )
            val microphoneAppOp = executeShellCommand(
                "appops get ${context.packageName} RECORD_AUDIO",
            )
            assertTrue(
                "RECORD_AUDIO AppOps must be allowed before arming; got: $microphoneAppOp",
                microphoneAppOp.contains("allow", ignoreCase = true),
            )
            scenario.onActivity { activity ->
                ContextCompat.startForegroundService(
                    activity,
                    sdk.createArmAutomaticRecordingIntent(
                        SdkRecordingMode.SPEAKERPHONE_MIC,
                        participantConsentConfirmed = true,
                    ),
                )
            }
            val armed = withTimeoutOrNull(20_000) {
                sdk.automaticRecordingArmed.first { it }
            }
            assertTrue(
                "Automatic monitoring did not arm; status=${sdk.recordingStatus.value}, " +
                    "appOp=$microphoneAppOp",
                armed == true,
            )
            scenario.onActivity { activity ->
                activity.startService(
                    sdk.createStartRecordingIntent(
                        mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                        callHandle = null,
                        participantConsentConfirmed = true,
                    ).putExtra(
                        "com.mojtaba.simcallrecorder.extra.AUTOMATIC_TRIGGER",
                        true,
                    ),
                )
            }
            val activeStatus = withTimeoutOrNull(20_000) {
                sdk.recordingStatus.first { it == SdkRecordingServiceState.RECORDING }
            }
            assertTrue(
                "Automatic trigger did not start capture; status=${sdk.recordingStatus.value}",
                activeStatus == SdkRecordingServiceState.RECORDING,
            )
            val activeRecord = sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                records.any { it.status == SdkRecordingStatus.RECORDING }
            }.single { it.status == SdkRecordingStatus.RECORDING }

            executeShellCommand("appops set --uid ${context.packageName} RECORD_AUDIO ignore")
            val revokedAppOp = executeShellCommand(
                "appops get ${context.packageName} RECORD_AUDIO",
            )
            assertTrue(
                "RECORD_AUDIO AppOps revocation did not take effect; got: $revokedAppOp",
                revokedAppOp.contains("ignore", ignoreCase = true),
            )

            val disarmed = withTimeoutOrNull(20_000) {
                sdk.automaticRecordingArmed.first { !it }
            }
            assertTrue(
                "Microphone AppOps revocation did not disarm automatic monitoring; " +
                    "status=${sdk.recordingStatus.value}",
                disarmed == false,
            )
            val stoppedRecord = withTimeout(30_000) {
                sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                    records.any { it.startedAtEpochMillis == activeRecord.startedAtEpochMillis && it.status != SdkRecordingStatus.RECORDING }
                }.single { it.startedAtEpochMillis == activeRecord.startedAtEpochMillis }
            }
            assertFalse("Permission revocation must leave automatic monitoring disarmed.", sdk.automaticRecordingArmed.value)
            assertTrue("Permission revocation must stop the active recording.", stoppedRecord.status != SdkRecordingStatus.RECORDING)
        } finally {
            executeShellCommand("appops set ${context.packageName} RECORD_AUDIO allow")
            executeShellCommand("appops set ${context.packageName} POST_NOTIFICATION allow")
            context.stopService(sdk.createStopRecordingIntent())
            scenario.close()
        }
    }

    private fun activeNotificationText(): String? =
        context.getSystemService(NotificationManager::class.java)
            .activeNotifications
            .asSequence()
            .mapNotNull { it.notification.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() }
            .firstOrNull()

    private suspend fun awaitNotificationText(predicate: (String) -> Boolean): String =
        withTimeout(30_000) {
            while (true) {
                val text = activeNotificationText()
                if (text != null && predicate(text)) return@withTimeout text
                delay(100)
            }
            error("Notification text did not reach the expected state.")
        }

    private fun executeShellCommand(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(
            instrumentation.uiAutomation.executeShellCommand(command),
        ).bufferedReader().use { it.readText() }

    private suspend fun awaitStatus(
        sdk: SimCallRecorderSdk,
        predicate: (SdkRecordingServiceState) -> Boolean,
    ): SdkRecordingServiceState = withTimeout(30_000) {
        sdk.recordingStatus.first(predicate)
    }


}
