package com.mojtaba.simcallrecorder

import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.mojtaba.simcallrecorder.sdk.SdkRecordingFilter
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecordingServiceState
import com.mojtaba.simcallrecorder.sdk.testing.SdkDebugTestController
import com.mojtaba.simcallrecorder.sdk.SdkRecordingStatus
import com.mojtaba.simcallrecorder.sdk.SdkRecordingSummary
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdkEntryPoint
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import java.io.File
import java.security.MessageDigest

/**
 * Debug-only host-driven process-death harness. It uses only SDK-owned recording summaries and
 * verified streams; private recording paths and persistence DTOs never cross the SDK boundary.
 */
internal class ProcessDeathHarnessActivity : ComponentActivity() {
    private val sdk: SimCallRecorderSdk by lazy {
        EntryPointAccessors.fromApplication(
            applicationContext,
            SimCallRecorderSdkEntryPoint::class.java,
        ).simCallRecorderSdk()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            try {
                when (intent?.action) {
                    ACTION_PREPARE_WINDOW_ONE -> prepareWindowOne()
                    ACTION_RECOVER_ONE_AND_PREPARE_WINDOW_TWO -> recoverWindowOneAndPrepareWindowTwo()
                    ACTION_RECOVER_TWO_AND_TEST_NEW_CAPTURE -> recoverWindowTwoAndTestNewCapture()
                    ACTION_TEST_NOTIFICATION_PERMISSION_GATE -> testNotificationPermissionGate()
                    else -> error("Unknown process-death harness action: ${intent?.action}")
                }
            } catch (failure: Throwable) {
                Log.e(TAG, "HARNESS_FAILED", failure)
                finish()
            }
        }
    }

    private suspend fun prepareWindowOne() {
        val active = startAutomaticCapture()
        Log.i(TAG, "WINDOW1_READY startedAt=${active.startedAtEpochMillis}")
        finish()
    }

    private suspend fun recoverWindowOneAndPrepareWindowTwo() {
        val recovered = awaitRecordsWithInterruptedCount(1)
        val persistedState = SecureRecordingStateStore(this).read()
        check(persistedState.speakerphoneConsentConfirmed) {
            "Encrypted acoustic consent did not survive process death."
        }
        check(persistedState.armRequested) {
            "Encrypted arm marker was not retained across permission-revocation process death."
        }
        check(!sdk.automaticRecordingArmed.value) {
            "Automatic monitoring must never auto-rearm in a fresh process."
        }
        SecureRecordingStateStore(this).setArmRequested(false)
        val windowOne = recovered
            .filter { it.status == SdkRecordingStatus.INTERRUPTED }
            .minBy { it.startedAtEpochMillis }
        check(sdk.openRecording(windowOne.handle) == null) {
            "An interrupted recording must not expose a finalized WAV stream."
        }
        check(partialFiles().isEmpty()) { "Crash-window-1 orphan .part file was not removed." }
        Log.i(TAG, "WINDOW1_RECOVERED startedAt=${windowOne.startedAtEpochMillis}")

        val active = startAutomaticCapture()
        Log.i(TAG, "WINDOW2_CAPTURE_READY startedAt=${active.startedAtEpochMillis}")

        SecureRecordingStateStore(this).setArmRequested(false)
        val crashStop = sdk.createStopRecordingIntent().putExtra(
            EXTRA_TEST_CRASH_AFTER_PROMOTION,
            true,
        )
        startService(crashStop)
        Log.i(TAG, "WINDOW2_STOP_REQUESTED startedAt=${active.startedAtEpochMillis}")
        // The service kills this process after atomically promoting the WAV and before Room commit.
    }

    private suspend fun recoverWindowTwoAndTestNewCapture() {
        // The foreground Service is deliberately the first database consumer in this fresh
        // process. Its prepareForCapture() call must recover stale rows before backend startup.
        // Capture the pre-existing crash-window partial names before the new active session
        // creates its own .wav.part file.
        val stalePartialNames = partialFiles().map { it.name }.toSet()
        val active = startAutomaticCapture()
        val afterRecovery = try {
            withTimeout(30_000) {
                sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                    records.any {
                        it.startedAtEpochMillis < active.startedAtEpochMillis &&
                            it.status == SdkRecordingStatus.RECOVERED
                    } && records.any {
                        it.startedAtEpochMillis < active.startedAtEpochMillis &&
                            it.status == SdkRecordingStatus.INTERRUPTED
                    }
                }
            }
        } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
            sdk.observeLibraryRecordings(SdkRecordingFilter()).first().forEach { record ->
                Log.e(
                    TAG,
                    "RECOVERY_DIAGNOSTIC startedAt=${record.startedAtEpochMillis} " +
                        "status=${record.status} digestPresent=${!record.sha256.isNullOrBlank()} " +
                        "verifiedStreamAvailable=${sdk.openRecording(record.handle) != null}",
                )
            }
            throw timeout
        }
        val priorRows = afterRecovery.filter { it.startedAtEpochMillis < active.startedAtEpochMillis }
        val windowTwo = priorRows
            .filter { it.status == SdkRecordingStatus.RECOVERED }
            .maxByOrNull { it.startedAtEpochMillis }
            ?: error("Crash-window-2 valid promoted WAV was not recovered.")
        val windowOne = priorRows
            .filter { it.status == SdkRecordingStatus.INTERRUPTED }
            .maxByOrNull { it.startedAtEpochMillis }
            ?: error("Crash-window-1 stale session was not retained as interrupted.")

        check(sdk.openRecording(windowOne.handle) == null) {
            "Crash-window-1 unexpectedly exposes a finalized WAV stream."
        }
        val partialsAfterRecovery = partialFiles()
        check(
            partialsAfterRecovery.size == 1 &&
                partialsAfterRecovery.none { it.name in stalePartialNames },
        ) {
            "Recovery must remove prior-process partials and retain only the new active capture partial."
        }
        val promotedBytes = sdk.openRecording(windowTwo.handle)?.use { it.readBytes() }
            ?: error("Crash-window-2 recovered WAV did not provide a verified stream.")
        check(promotedBytes.size > 44) { "Crash-window-2 recovered WAV is empty." }
        check(String(promotedBytes, 0, 4, Charsets.US_ASCII) == "RIFF") {
            "Crash-window-2 preserved stream does not have a RIFF header."
        }
        check(windowTwo.byteCount > 0L && (windowTwo.durationMillis ?: 0L) > 0L) {
            "Crash-window-2 recovered metadata does not describe the WAV payload."
        }
        val expectedDigest = windowTwo.sha256
            ?: error("Crash-window-2 recovered WAV has no persisted SHA-256.")
        check(expectedDigest.matches(Regex("[0-9a-f]{64}"))) {
            "Crash-window-2 recovered WAV digest is malformed."
        }
        check(sha256(promotedBytes) == expectedDigest) {
            "Crash-window-2 verified stream does not match its persisted SHA-256."
        }
        Log.i(
            TAG,
            "WINDOW2_RECOVERED startedAt=${windowTwo.startedAtEpochMillis} verifiedSha256=true",
        )

        val afterStart = sdk.observeLibraryRecordings(SdkRecordingFilter()).first()
        check(afterStart.single { it.startedAtEpochMillis == windowOne.startedAtEpochMillis }.status ==
            SdkRecordingStatus.INTERRUPTED)
        check(afterStart.single { it.startedAtEpochMillis == windowTwo.startedAtEpochMillis }.status ==
            SdkRecordingStatus.RECOVERED)
        check(afterStart.single { it.startedAtEpochMillis == active.startedAtEpochMillis }.status ==
            SdkRecordingStatus.RECORDING)
        Log.i(TAG, "RECOVERY_CAPTURE_RACE_PASSED activeStartedAt=${active.startedAtEpochMillis}")

        SecureRecordingStateStore(this).setArmRequested(false)
        startService(sdk.createStopRecordingIntent())
        withTimeout(45_000) {
            sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                records.any {
                    it.startedAtEpochMillis == active.startedAtEpochMillis &&
                        it.status == SdkRecordingStatus.COMPLETED &&
                        it.byteCount > 0L
                }
            }
        }
        Log.i(TAG, "PROCESS_DEATH_SUITE_PASSED")
        finish()
    }

    private suspend fun testNotificationPermissionGate() {
        check(android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            "POST_NOTIFICATIONS runtime permission requires Android 13 or newer."
        }
        SecureRecordingStateStore(this).setArmRequested(true)
        ContextCompat.startForegroundService(
            this,
            sdk.createArmAutomaticRecordingIntent(
                SdkRecordingMode.SPEAKERPHONE_MIC,
                participantConsentConfirmed = true,
            ),
        )
        val status = withTimeout(15_000) {
            sdk.recordingStatus.first { it == SdkRecordingServiceState.ERROR }
        }
        check(!sdk.automaticRecordingArmed.value) {
            "Automatic monitoring unexpectedly armed without POST_NOTIFICATIONS: $status"
        }
        SecureRecordingStateStore(this).setArmRequested(false)
        Log.i(TAG, "NOTIFICATION_PERMISSION_GATE_PASSED status=$status")
        finish()
    }

@android.annotation.SuppressLint("NewApi")
    private fun captureFileSnapshot(): Set<String> = filesDir.walkTopDown()
        .filter { file ->
            file.isFile && (
                file.extension == "wav" ||
                    file.name.endsWith(".wav.part") ||
                    file.name.endsWith(".wav.sha256")
                )
        }
        .map { it.relativeTo(filesDir).path }
        .toSet()
    private suspend fun startAutomaticCapture(): SdkRecordingSummary {
        SecureRecordingStateStore(this).apply {
            setConsent(SdkRecordingMode.SPEAKERPHONE_MIC, true)
            setArmRequested(true)
        }
        ContextCompat.startForegroundService(
            this,
            sdk.createArmAutomaticRecordingIntent(
                SdkRecordingMode.SPEAKERPHONE_MIC,
                participantConsentConfirmed = true,
            ),
        )
        withTimeout(30_000) { sdk.automaticRecordingArmed.first { it } }
        val start = SdkDebugTestController(this).createProcessDeathStartIntent(
            mode = SdkRecordingMode.SPEAKERPHONE_MIC,
            participantConsentConfirmed = true,
        )
        startService(start)
        val active = awaitActiveRecord()
        awaitPartialFile()
        return active
    }

    private suspend fun awaitActiveRecord(excludingStarts: Set<Long> = emptySet()): SdkRecordingSummary =
        withTimeout(45_000) {
            sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                records.any {
                    it.status == SdkRecordingStatus.RECORDING &&
                        it.startedAtEpochMillis !in excludingStarts
                }
            }.single {
                it.status == SdkRecordingStatus.RECORDING &&
                    it.startedAtEpochMillis !in excludingStarts
            }
        }

    private suspend fun awaitPartialFile() {
        withTimeout(15_000) {
            // Do not kill after file creation alone: require PCM payload beyond the 44-byte WAV header.
            while (partialFiles().none { it.length() > 44L }) delay(100)
        }
    }

    private fun partialFiles(): List<File> = File(filesDir, "recordings")
        .walkTopDown()
        .filter { it.isFile && it.name.endsWith(".part") }
        .toList()

    private fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256")
        .digest(bytes)
        .joinToString("") { "%02x".format(it) }

    private suspend fun awaitRecordsWithInterruptedCount(count: Int): List<SdkRecordingSummary> =
        withTimeout(30_000) {
            sdk.observeLibraryRecordings(SdkRecordingFilter()).first { records ->
                records.count { it.status == SdkRecordingStatus.INTERRUPTED } >= count
            }
        }

    private companion object {
        const val TAG = "CallRecorderProcessDeath"
        const val ACTION_PREPARE_WINDOW_ONE = "com.mojtaba.simcallrecorder.debug.PREPARE_WINDOW_ONE"
        const val ACTION_RECOVER_ONE_AND_PREPARE_WINDOW_TWO =
            "com.mojtaba.simcallrecorder.debug.RECOVER_ONE_AND_PREPARE_WINDOW_TWO"
        const val ACTION_RECOVER_TWO_AND_TEST_NEW_CAPTURE =
            "com.mojtaba.simcallrecorder.debug.RECOVER_TWO_AND_TEST_NEW_CAPTURE"
        const val ACTION_TEST_NOTIFICATION_PERMISSION_GATE =
            "com.mojtaba.simcallrecorder.debug.TEST_NOTIFICATION_PERMISSION_GATE"
        const val EXTRA_TEST_DISABLE_CALL_END_WATCH =
            "com.mojtaba.simcallrecorder.extra.TEST_DISABLE_CALL_END_WATCH"
        const val EXTRA_AUTOMATIC_TRIGGER =
            "com.mojtaba.simcallrecorder.extra.AUTOMATIC_TRIGGER"
        const val EXTRA_TEST_CRASH_AFTER_PROMOTION =
            "com.mojtaba.simcallrecorder.extra.TEST_CRASH_AFTER_PROMOTION"
    }
}
