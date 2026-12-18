package com.mojtaba.simcallrecorder.sdk.testing

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import com.mojtaba.simcallrecorder.domain.model.CallState
import com.mojtaba.simcallrecorder.recording.CallRecordingForegroundService
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.toInternalRecordingMode

/**
 * Debug-variant-only instrumentation entry point. This synthetic call state is deliberately absent
 * from the release SDK ABI and cannot be used by production consumers.
 */
class SdkDebugTestController(context: Context) {
    private val applicationContext = context.applicationContext

    fun createProcessDeathStartIntent(
        mode: SdkRecordingMode,
        participantConsentConfirmed: Boolean,
    ): Intent {
        check(applicationContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
            "Synthetic call-state injection is available only in debuggable builds."
        }
        return Intent(applicationContext, CallRecordingForegroundService::class.java)
            .setAction(CallRecordingForegroundService.ACTION_START)
            .putExtra(
                CallRecordingForegroundService.EXTRA_RECORDING_MODE,
                mode.toInternalRecordingMode().name,
            )
            .putExtra(CallRecordingForegroundService.EXTRA_CALL_STATE, CallState.OFFHOOK.name)
            .putExtra(CallRecordingForegroundService.EXTRA_SIM_SLOT_INDEX, 0)
            .putExtra(CallRecordingForegroundService.EXTRA_PARTICIPANT_CONSENT, participantConsentConfirmed)
            .putExtra(CallRecordingForegroundService.EXTRA_AUTOMATIC_TRIGGER, true)
            .putExtra(CallRecordingForegroundService.EXTRA_TEST_DISABLE_CALL_END_WATCH, true)
    }
}
