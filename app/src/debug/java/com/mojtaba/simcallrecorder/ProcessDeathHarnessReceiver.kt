package com.mojtaba.simcallrecorder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdkEntryPoint
import dagger.hilt.android.EntryPointAccessors

/**
 * Debug-only shell-triggered background-start probe. A broadcast receiver is used instead of
 * backgrounding an Activity so the process is started in the background state by the system.
 */
internal class ProcessDeathHarnessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_TEST_BACKGROUND_FGS_DENIAL) return
        val app = context.applicationContext
        val sdk = EntryPointAccessors.fromApplication(
            app,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()
        check(!sdk.automaticRecordingArmed.value) {
            "The background FGS probe requires automatic monitoring to be disarmed before the request."
        }
        val beforeRows = sdk.recordingSummaries.value
            .map { it.startedAtEpochMillis to it.status }
            .toSet()
        val beforeFiles = captureFileSnapshot(app.filesDir)
        SecureRecordingStateStore(app).setArmRequested(false)
        val startIntent = sdk.createArmAutomaticRecordingIntent(
            SdkRecordingMode.SPEAKERPHONE_MIC,
            participantConsentConfirmed = true,
        )

        val denialReason = try {
            ContextCompat.startForegroundService(app, startIntent)
            null
        } catch (denied: SecurityException) {
            denied.message ?: "SecurityException"
        } catch (denied: IllegalStateException) {
            denied.message ?: "IllegalStateException"
        }

        if (denialReason == null) {
            SecureRecordingStateStore(app).setArmRequested(false)
            app.startService(sdk.createStopRecordingIntent())
            Log.e(TAG, "FGS_START_ALLOWED_UNEXPECTEDLY")
            return
        }

        val afterRows = sdk.recordingSummaries.value
            .map { it.startedAtEpochMillis to it.status }
            .toSet()
        val afterFiles = captureFileSnapshot(app.filesDir)
        if (afterRows != beforeRows || afterFiles != beforeFiles || sdk.automaticRecordingArmed.value) {
            Log.e(
                TAG,
                "FGS_START_DENIAL_SIDE_EFFECT rowsChanged=${afterRows != beforeRows} " +
                    "filesChanged=${afterFiles != beforeFiles} armed=${sdk.automaticRecordingArmed.value}",
            )
            return
        }
        Log.i(TAG, "FGS_START_DENIED_BY_PLATFORM reason=$denialReason")
    }

    private fun captureFileSnapshot(filesDir: java.io.File): Set<String> = filesDir.walkTopDown()
        .filter { file ->
            file.isFile && (
                file.extension == "wav" ||
                    file.name.endsWith(".wav.part") ||
                    file.name.endsWith(".wav.sha256")
                )
        }
        .map { it.relativeTo(filesDir).path }
        .toSet()

    private companion object {
        const val TAG = "CallRecorderProcessDeath"
        const val ACTION_TEST_BACKGROUND_FGS_DENIAL =
            "com.mojtaba.simcallrecorder.debug.TEST_BACKGROUND_FGS_DENIAL"
    }
}
