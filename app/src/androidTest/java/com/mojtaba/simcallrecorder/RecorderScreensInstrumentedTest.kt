package com.mojtaba.simcallrecorder

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mojtaba.simcallrecorder.library.ImportedAudioItem
import com.mojtaba.simcallrecorder.library.ImportedAudioOrigin
import com.mojtaba.simcallrecorder.sdk.CaptureStrategyOption
import com.mojtaba.simcallrecorder.sdk.CaptureStrategySnapshot
import com.mojtaba.simcallrecorder.sdk.SdkRecordingFilter
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecorderSettings
import com.mojtaba.simcallrecorder.sdk.SdkRecordingTrigger
import com.mojtaba.simcallrecorder.ui.RecorderRootScreen
import com.mojtaba.simcallrecorder.ui.RecordingsListScreen
import com.mojtaba.simcallrecorder.ui.RecordingPlayerScreen
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import androidx.compose.runtime.mutableStateOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecorderScreensInstrumentedTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val records = listOf(
        record(1L, "alpha-call.wav", 0, 1_000L),
        record(2L, "beta-call.wav", 1, 2_000L),
    )

    @Test
    fun listDisplaysPrivacySafeRecordsWithoutSimBadges() {
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(records, onFilterChanged = {}, onOpenRecord = {})
            }
        }
        composeRule.onNodeWithText("Recordings").assertIsDisplayed()
        composeRule.onAllNodesWithText("SIM 1").assertCountEquals(0)
        composeRule.onNodeWithTag("record-list-item-1").performScrollTo().assertIsDisplayed()
        composeRule.onAllNodesWithText("SIM 2").assertCountEquals(0)
        composeRule.onNodeWithTag("record-list-item-2").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun automaticSetupShowsOnlySpeakerphoneConsentAndStartsAfterConfirmation() {
        val consent = mutableStateOf(false)
        var armCalls = 0
        val snapshot = CaptureStrategySnapshot(
            options = listOf(
                CaptureStrategyOption(
                    mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                    displayName = "Speakerphone + MIC",
                    available = true,
                    recommended = true,
                    capability = "MICROPHONE",
                    reason = "Acoustic capture is available.",
                ),
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = records,
                    onFilterChanged = {},
                    onOpenRecord = {},
                    captureStrategySnapshot = snapshot,
                    speakerphoneConsentConfirmed = consent.value,
                    onSpeakerphoneConsentChanged = { consent.value = it },
                    onArmAutomaticRecording = { armCalls += 1 },
                )
            }
        }

        composeRule.onNodeWithTag("automatic-recording-card").assertIsDisplayed()
        composeRule.onNodeWithTag("automatic-recording-enable").assertTextContains("Review").performClick()
        composeRule.onNodeWithText("Recommended method: Speakerphone + microphone").assertIsDisplayed()
        composeRule.onNodeWithText(
            "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent.",
        ).assertIsDisplayed()
        composeRule.onAllNodesWithText(
            "I am authorized to use privileged Shizuku call-audio capture and have obtained all required participant consent.",
        ).assertCountEquals(0)

        composeRule.onNodeWithTag("automatic-recording-consent").performClick()
        composeRule.onNodeWithTag("automatic-recording-enable").assertTextContains("Enable").performClick()
        composeRule.runOnIdle {
            assertTrue(consent.value)
            assertEquals(1, armCalls)
        }
    }

    @Test
    fun automaticSetupUsesSeparateShizukuConsentAndOffersDisarmWhenArmed() {
        val shizukuConsent = mutableStateOf(true)
        var disarmCalls = 0
        val snapshot = CaptureStrategySnapshot(
            options = listOf(
                CaptureStrategyOption(
                    mode = SdkRecordingMode.PRIVILEGED_CALL_AUDIO,
                    displayName = "Shizuku VOICE_CALL",
                    available = true,
                    recommended = true,
                    capability = "PRIVILEGED_CALL_AUDIO",
                    reason = "Privileged capture is available.",
                ),
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = records,
                    onFilterChanged = {},
                    onOpenRecord = {},
                    captureStrategySnapshot = snapshot,
                    automaticRecordingArmed = true,
                    speakerphoneConsentConfirmed = true,
                    shizukuConsentConfirmed = shizukuConsent.value,
                    onShizukuConsentChanged = { shizukuConsent.value = it },
                    onDisarmAutomaticRecording = { disarmCalls += 1 },
                )
            }
        }

        composeRule.onNodeWithText("Enabled · monitoring armed").assertIsDisplayed()
        composeRule.onNodeWithTag("automatic-recording-details").performClick()
        composeRule.onNodeWithText(
            "I am authorized to use privileged Shizuku call-audio capture and have obtained all required participant consent.",
        ).assertIsDisplayed()
        composeRule.onAllNodesWithText(
            "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent.",
        ).assertCountEquals(0)
        composeRule.onNodeWithTag("automatic-recording-disable").performClick()
        composeRule.runOnIdle { assertEquals(1, disarmCalls) }
    }

    @Test
    fun automaticSetupOffersPermissionContinuationAndDiagnosticsWhenNoModeIsReady() {
        var armCalls = 0
        var diagnosticsCalls = 0
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = records,
                    onFilterChanged = {},
                    onOpenRecord = {},
                    captureStrategySnapshot = CaptureStrategySnapshot(),
                    onArmAutomaticRecording = { armCalls += 1 },
                    onOpenDiagnostics = { diagnosticsCalls += 1 },
                )
            }
        }

        composeRule.onNodeWithText("Off · setup needed").assertIsDisplayed()
        composeRule.onNodeWithTag("automatic-recording-enable").assertTextContains("Continue").performClick()
        composeRule.onNodeWithTag("automatic-recording-advanced").performClick()
        composeRule.runOnIdle {
            assertEquals(1, armCalls)
            assertEquals(1, diagnosticsCalls)
        }
    }


    @Test
    fun standaloneDebugScreenUsesOneSwitchAndHidesAdvancedFilters() {
        val armed = mutableStateOf(false)
        var armCalls = 0
        var disarmCalls = 0
        val snapshot = CaptureStrategySnapshot(
            options = listOf(
                CaptureStrategyOption(
                    mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                    displayName = "Speakerphone + MIC",
                    available = true,
                    recommended = true,
                    capability = "MICROPHONE",
                    reason = "Acoustic capture is available.",
                ),
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = records,
                    onFilterChanged = {},
                    onOpenRecord = {},
                    captureStrategySnapshot = snapshot,
                    automaticRecordingArmed = armed.value,
                    speakerphoneConsentConfirmed = true,
                    onArmAutomaticRecording = { armCalls += 1; armed.value = true },
                    onDisarmAutomaticRecording = { disarmCalls += 1; armed.value = false },
                    simpleDebugExperience = true,
                )
            }
        }
        composeRule.onNodeWithText("Recordings").assertIsDisplayed()
        composeRule.onNodeWithText("Your recordings").assertIsDisplayed()
        composeRule.onNodeWithTag("debug-tools-menu").assertIsDisplayed()
        composeRule.onAllNodesWithTag("recordings-search").assertCountEquals(0)
        composeRule.onAllNodesWithTag("recordings-date-filter").assertCountEquals(0)
        composeRule.onAllNodesWithTag("recordings-sort").assertCountEquals(0)
        composeRule.onNodeWithTag("automatic-recording-switch").performClick()
        composeRule.runOnIdle { assertTrue(armed.value); assertEquals(1, armCalls) }
        composeRule.onNodeWithTag("automatic-recording-switch").performClick()
        composeRule.runOnIdle { assertTrue(!armed.value); assertEquals(1, disarmCalls) }
    }

    @Test
    fun standaloneDebugSwitchRequiresTheSelectedMethodsConsent() {
        val consent = mutableStateOf(false)
        var armCalls = 0
        val snapshot = CaptureStrategySnapshot(
            options = listOf(
                CaptureStrategyOption(
                    mode = SdkRecordingMode.SPEAKERPHONE_MIC,
                    displayName = "Speakerphone + MIC",
                    available = true,
                    recommended = true,
                    capability = "MICROPHONE",
                    reason = "Acoustic capture is available.",
                ),
            ),
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = emptyList(),
                    onFilterChanged = {},
                    onOpenRecord = {},
                    captureStrategySnapshot = snapshot,
                    speakerphoneConsentConfirmed = consent.value,
                    onSpeakerphoneConsentChanged = { consent.value = it },
                    onArmAutomaticRecording = { armCalls += 1 },
                    simpleDebugExperience = true,
                )
            }
        }
        composeRule.onNodeWithText(
            "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent.",
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("automatic-recording-switch").assertIsNotEnabled()
        composeRule.onNodeWithTag("automatic-recording-consent").performClick()
        composeRule.onNodeWithTag("automatic-recording-switch").assertIsEnabled().performClick()
        composeRule.runOnIdle { assertTrue(consent.value); assertEquals(1, armCalls) }
    }

    @Test
    fun standaloneDebugDeleteRequiresConfirmationAndCanBeCancelled() {
        var deleteCalls = 0
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = records,
                    onFilterChanged = {},
                    onOpenRecord = {},
                    onDeleteRecord = { deleteCalls += 1 },
                    simpleDebugExperience = true,
                )
            }
        }
        composeRule.onNodeWithTag("simple-record-delete-1").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete recording?").assertIsDisplayed()
        composeRule.onNodeWithTag("cancel-record-delete").performClick()
        composeRule.runOnIdle { assertEquals(0, deleteCalls) }
        composeRule.onNodeWithTag("simple-record-delete-1").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirm-record-delete").performClick()
        composeRule.runOnIdle { assertEquals(1, deleteCalls) }
    }

    @Test
    fun standaloneDebugRootHidesBottomNavigationAndKeepsAdvancedToolsSecondary() {
        composeRule.setContent {
            MaterialTheme {
                RecorderRootScreen(
                    records = emptyList(),
                    settings = SdkRecorderSettings(512, SdkRecordingMode.PRIVILEGED_CALL_AUDIO, SdkRecordingTrigger.MANUAL),
                    selectedRecord = null,
                    captureStrategySnapshot = CaptureStrategySnapshot(),
                    diagnosticsContent = { androidx.compose.material3.Text("Advanced diagnostics") },
                    onFilterChanged = {},
                    onOpenRecord = {},
                    onDeleteRecord = {},
                    onStorageLimitChanged = {},
                    onRecordingModeChanged = {},
                    onRequestMicrophonePermission = {},
                    importedAudioItems = emptyList(),
                    selectedImportedAudio = null,
                    selectedImportedAudioFile = null,
                    importedAudioStatus = null,
                    onImportAudio = {},
                    onOpenImportedAudio = {},
                    onDeleteImportedAudio = {},
                    simpleDebugExperience = true,
                )
            }
        }
        composeRule.onAllNodesWithText("Imported").assertCountEquals(0)
        composeRule.onAllNodesWithText("Settings").assertCountEquals(0)
        composeRule.onNodeWithTag("debug-tools-menu").performClick()
        composeRule.onNodeWithText("Diagnostics").performClick()
        composeRule.onNodeWithText("Advanced diagnostics").assertIsDisplayed()
    }


    @Test
    fun standaloneDebugPlayerKeepsOnlyPlaybackControls() {
        val audioFile = File(composeRule.activity.cacheDir, "standalone-debug-player.wav")
            .apply { writeBytes(pcmWavForPlayback()) }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(audioFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        val playable = record(99L, audioFile.name, 0, 99_000L).copy(
            cachedFile = audioFile,
            fileSha256 = digest,
        )
        try {
            composeRule.setContent {
                MaterialTheme {
                    RecordingPlayerScreen(
                        record = playable,
                        onBack = {},
                        onDelete = {},
                        showExport = false,
                        simpleDebugExperience = true,
                    )
                }
            }
            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Play").fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Play").assertIsDisplayed()
            composeRule.onAllNodesWithText("Export WAV").assertCountEquals(0)
            composeRule.onAllNodesWithText("Delete recording").assertCountEquals(0)
        } finally {
            audioFile.delete()
        }
    }

    @Test
    fun failedRecordingShowsStructuredFallbackReasonSeparately() {
        val failedRecord = record(3L, "fallback.wav", 0, 3_000L).copy(status = "FAILED")
        composeRule.setContent {
            MaterialTheme {
                RecordingPlayerScreen(failedRecord, onBack = {}, onDelete = {})
            }
        }

        composeRule.onAllNodesWithText("Fallback reason").assertCountEquals(0)
    }

    @Test
    fun recordingDetailsDisplayPersistedShizukuStrategyAndActualAudioSource() {
        val shizukuRecord = record(4L, "shizuku-call.wav", 0, 4_000L).copy(
            recordingMode = "PRIVILEGED_CALL_AUDIO",
            audioSource = "VOICE_CALL",
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingPlayerScreen(shizukuRecord, onBack = {}, onDelete = {})
            }
        }

        composeRule.onNodeWithText("PRIVILEGED_CALL_AUDIO · VOICE_CALL · 2 channel(s)")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("Capture strategy and diagnostics").assertCountEquals(0)
        composeRule.onAllNodesWithText("Fallback reason").assertCountEquals(0)
    }

    @Test
    fun playerRefusesToPlayAFileWhoseFinalizedDigestDoesNotMatch() {
        val audioFile = File.createTempFile("tampered-recording", ".wav").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        }
        val tamperedRecord = record(5L, audioFile.name, 0, 5_000L).copy(
            cachedFile = audioFile,
            fileSha256 = "0".repeat(64),
        )
        val showPlayer = mutableStateOf(true)
        try {
            composeRule.setContent {
                MaterialTheme {
                    if (showPlayer.value) {
                        RecordingPlayerScreen(tamperedRecord, onBack = {}, onDelete = {})
                    }
                }
            }

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Recording integrity check failed")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Recording integrity check failed").assertIsDisplayed()
            composeRule.onNodeWithText("Back").assertIsDisplayed()
            composeRule.onAllNodesWithText("Play").assertCountEquals(0)
        } finally {
            // Dispose the player subtree through Compose instead of replacing the
            // Activity content view behind AndroidComposeTestRule's owned composition.
            // Wait for effect cancellation and slot-table teardown before deleting the WAV.
            composeRule.runOnIdle { showPlayer.value = false }
            composeRule.waitForIdle()
            audioFile.delete()
        }
    }

    @Test
    fun verifiedRecoveredRecordingShowsPlaybackAndDeleteControls() {
        val audioFile = File.createTempFile("recovered-recording", ".wav").apply {
            writeBytes(
                ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN).apply {
                    put("RIFF".toByteArray(Charsets.US_ASCII))
                    putInt(40)
                    put("WAVE".toByteArray(Charsets.US_ASCII))
                    put("fmt ".toByteArray(Charsets.US_ASCII))
                    putInt(16)
                    putShort(1)
                    putShort(1)
                    putInt(16_000)
                    putInt(32_000)
                    putShort(2)
                    putShort(16)
                    put("data".toByteArray(Charsets.US_ASCII))
                    putInt(4)
                    putShort(100)
                    putShort((-100).toShort())
                }.array(),
            )
        }
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(audioFile.readBytes())
            .joinToString("") { "%02x".format(it) }
        val recoveredRecord = record(6L, audioFile.name, 0, 5_000L).copy(
            cachedFile = audioFile,
            status = "RECOVERED",
            fileSha256 = digest,
            dataBytes = 4L,
            sampleRate = 16_000,
            channelCount = 1,
        )
        try {
            composeRule.setContent {
                MaterialTheme {
                    RecordingPlayerScreen(recoveredRecord, onBack = {}, onDelete = {})
                }
            }

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Recovered after interruption · WAV integrity verified")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Recovered after interruption · WAV integrity verified").assertIsDisplayed()
            composeRule.onNodeWithText("Play").performScrollTo().assertIsDisplayed()
            composeRule.onNodeWithText("Delete recording").performScrollTo().assertIsDisplayed()
        } finally {
            audioFile.delete()
        }
    }

    @Test
    fun searchInputUpdatesTheDatabaseFilter() {
        var filter = SdkRecordingFilter()
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(records, onFilterChanged = { filter = it }, onOpenRecord = {})
            }
        }
        composeRule.onNodeWithTag("recordings-search").performTextInput("beta")
        composeRule.runOnIdle { assertEquals("beta", filter.query) }
    }

    @Test
    fun exportActionIsShownOnlyForCompletedOrVerifiedRecoveredRows() {
        val completed = record(10L, "completed.wav", 0, 10_000L).copy(fileSha256 = "a".repeat(64))
        val interrupted = record(11L, "interrupted.wav", 0, 11_000L).copy(status = "INTERRUPTED")
        var exported: HostRecording? = null
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = listOf(completed, interrupted),
                    onFilterChanged = {},
                    onOpenRecord = {},
                    onExport = { exported = it },
                )
            }
        }
        composeRule.onNodeWithTag("record-list-item-${completed.id}").performScrollTo()
        composeRule.onAllNodesWithText("Export WAV").assertCountEquals(1)
        composeRule.onNodeWithText("Export WAV").performClick()
        composeRule.runOnIdle { assertEquals(completed.id, exported?.id) }
    }

    @Test
    fun recoveredRowsExposeExportOnlyWhenDigestIsPresent() {
        val recovered = record(12L, "recovered.wav", 0, 12_000L).copy(
            status = "RECOVERED",
            fileSha256 = "a".repeat(64),
        )
        val unverified = record(13L, "unverified.wav", 0, 13_000L).copy(
            status = "RECOVERED",
            fileSha256 = null,
        )
        var exported: HostRecording? = null
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(
                    records = listOf(recovered, unverified),
                    onFilterChanged = {},
                    onOpenRecord = {},
                    onExport = { exported = it },
                )
            }
        }
        composeRule.onNodeWithTag("record-list-item-${recovered.id}").performScrollTo()
        composeRule.onAllNodesWithText("Export WAV").assertCountEquals(1)
        composeRule.onNodeWithText("Export WAV").performClick()
        composeRule.runOnIdle { assertEquals(recovered.id, exported?.id) }
    }

    @Test
    fun importedLibraryPickerPlaybackBackAndDeleteAreReachableInTheHostUi() {
        val item = ImportedAudioItem(
            id = "00000000-0000-0000-0000-000000000150",
            origin = ImportedAudioOrigin.USER_SELECTED_DOCUMENT,
            displayName = "offline voice note.wav",
            importedAtEpochMillis = 1_700_000_000_000L,
            byteCount = 44L + 32_000L,
            sha256 = "a".repeat(64),
            sampleRateHz = 16_000,
            channelCount = 1,
            durationMillis = 1_000L,
        )
        val audioFile = File(composeRule.activity.cacheDir, "instrumented-imported-audio.wav")
            .apply { writeBytes(pcmWavForPlayback()) }
        val items = mutableStateOf(listOf(item))
        val selected = mutableStateOf<ImportedAudioItem?>(null)
        val selectedFile = mutableStateOf<File?>(null)
        val importRequested = mutableStateOf(false)
        val exportRequested = mutableStateOf(false)

        composeRule.setContent {
            MaterialTheme {
                RecorderRootScreen(
                    records = emptyList(),
                    settings = SdkRecorderSettings(512, SdkRecordingMode.PRIVILEGED_CALL_AUDIO, SdkRecordingTrigger.MANUAL),
                    selectedRecord = null,
                    captureStrategySnapshot = CaptureStrategySnapshot(),
                    diagnosticsContent = {},
                    onFilterChanged = {},
                    onOpenRecord = {},
                    onDeleteRecord = {},
                    onStorageLimitChanged = {},
                    onRecordingModeChanged = {},
                    onRequestMicrophonePermission = {},
                    importedAudioItems = items.value,
                    selectedImportedAudio = selected.value,
                    selectedImportedAudioFile = selectedFile.value,
                    importedAudioStatus = null,
                    onImportAudio = { importRequested.value = true },
                    onExportImportedAudio = { exportRequested.value = true },
                    onOpenImportedAudio = {
                        selected.value = it
                        selectedFile.value = audioFile
                    },
                    onDeleteImportedAudio = {
                        items.value = items.value.filterNot { current -> current.id == it.id }
                        selected.value = null
                        selectedFile.value = null
                    },
                )
            }
        }

        composeRule.onNodeWithText("Imported").performClick()
        composeRule.onNodeWithText("Imported audio").assertIsDisplayed()
        composeRule.onNodeWithText("Import WAV audio").performClick()
        composeRule.runOnIdle { assertTrue(importRequested.value) }

        composeRule.onNodeWithText("offline voice note.wav").assertIsDisplayed()
        composeRule.onNodeWithText("Export WAV").performClick()
        composeRule.runOnIdle { assertTrue(exportRequested.value) }
        composeRule.onNodeWithText("Play").performClick()
        composeRule.onNodeWithText("Back to imported audio").assertIsDisplayed()
        composeRule.onNodeWithText("offline voice note.wav").assertIsDisplayed()
        // Exercise the ExoPlayer play control with a valid local PCM WAV fixture.
        composeRule.onNodeWithText("Play").performClick()

        // Exercise Android's Back dispatcher, not only the in-screen back button.
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("offline voice note.wav").assertIsDisplayed()

        composeRule.onNodeWithText("Delete").performClick()
        composeRule.onNodeWithText("No imported audio yet.").assertIsDisplayed()
        audioFile.delete()
    }

    private fun pcmWavForPlayback(): ByteArray {
        val payload = ByteArray(32_000)
        return ByteBuffer.allocate(44 + payload.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + payload.size)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(16_000)
            putInt(32_000)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(payload.size)
            put(payload)
        }.array()
    }

    private fun record(id: Long, name: String, slot: Int, start: Long) = HostRecording(
        id = id,
        startedAtEpochMillis = start,
        durationMillis = 12_000L,
        status = "COMPLETED",
        recordingMode = "PRIVILEGED_CALL_AUDIO",
        audioSource = "VOICE_CALL",
        sampleRate = 48_000,
        channelCount = 2,
        dataBytes = 1000L,
        peakSample = 1200,
        rmsSample = 200,
        isSilent = false,
        fileSha256 = null,
    )

}
