package com.mojtaba.simcallrecorder

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertDoesNotExist
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import com.mojtaba.simcallrecorder.ui.RecordingsListScreen
import com.mojtaba.simcallrecorder.ui.RecordingPlayerScreen
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecorderScreensInstrumentedTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val records = listOf(
        record(1L, "alpha-call.wav", 0, 1_000L),
        record(2L, "beta-call.wav", 1, 2_000L),
    )

    @Test
    fun listDisplaysRecordsAndSimBadges() {
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(records, onFilterChanged = {}, onOpenRecord = {})
            }
        }
        composeRule.onNodeWithText("Recordings").assertIsDisplayed()
        // Each SIM label appears once in the filter chip and once in its recording card.
        composeRule.onAllNodesWithText("SIM 1").assertCountEquals(2)
        composeRule.onAllNodesWithText("SIM 2").assertCountEquals(2)
        composeRule.onNodeWithTag("sim-filter-0").assertIsDisplayed()
        composeRule.onNodeWithTag("sim-filter-1").assertIsDisplayed()
        composeRule.onNodeWithTag("record-list-item-1").assertIsDisplayed()
    }

    @Test
    fun failedRecordingShowsStructuredFallbackReasonSeparately() {
        val failedRecord = record(3L, "fallback.wav", 0, 3_000L).copy(
            status = "FAILED",
            fallbackReason = "Shizuku unavailable: user service is not connected.",
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingPlayerScreen(failedRecord, onBack = {}, onDelete = {})
            }
        }

        composeRule.onNodeWithText("Fallback reason").assertIsDisplayed()
        composeRule.onNodeWithText("Shizuku unavailable: user service is not connected.").assertIsDisplayed()
    }

    @Test
    fun recordingDetailsDisplayPersistedShizukuStrategyAndActualAudioSource() {
        val shizukuRecord = record(4L, "shizuku-call.wav", 0, 4_000L).copy(
            captureProfile = "api=35; device=Reference Pixel; shizukuAuthorized=true",
            captureDiagnostics = "strategy=SHIZUKU_VOICE_CALL; source=VOICE_CALL",
        )
        composeRule.setContent {
            MaterialTheme {
                RecordingPlayerScreen(shizukuRecord, onBack = {}, onDelete = {})
            }
        }

        composeRule.onNodeWithText("SHIZUKU_VOICE_CALL · VOICE_CALL · 2 channel(s)")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("Capture strategy and diagnostics")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onNodeWithText("strategy=SHIZUKU_VOICE_CALL; source=VOICE_CALL")
            .performScrollTo()
            .assertIsDisplayed()
        composeRule.onAllNodesWithText("Fallback reason").assertCountEquals(0)
    }

    @Test
    fun playerRefusesToPlayAFileWhoseFinalizedDigestDoesNotMatch() {
        val audioFile = File.createTempFile("tampered-recording", ".wav").apply {
            writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
        }
        val tamperedRecord = record(5L, audioFile.name, 0, 5_000L).copy(
            filePath = audioFile.absolutePath,
            fileSha256 = "0".repeat(64),
        )
        try {
            composeRule.setContent {
                MaterialTheme {
                    RecordingPlayerScreen(tamperedRecord, onBack = {}, onDelete = {})
                }
            }

            composeRule.waitUntil(5_000L) {
                composeRule.onAllNodesWithText("Recording integrity check failed")
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Recording integrity check failed").assertIsDisplayed()
            composeRule.onNodeWithText("Play").assertDoesNotExist()
        } finally {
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
            filePath = audioFile.absolutePath,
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
            composeRule.onNodeWithText("Play").assertIsDisplayed()
            composeRule.onNodeWithText("Delete recording").assertIsDisplayed()
        } finally {
            audioFile.delete()
        }
    }

    @Test
    fun searchInputUpdatesTheDatabaseFilter() {
        var filter = CallRecordFilter()
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(records, onFilterChanged = { filter = it }, onOpenRecord = {})
            }
        }
        composeRule.onNodeWithTag("recordings-search").performTextInput("beta")
        composeRule.runOnIdle { assertEquals("beta", filter.query) }
    }

    @Test
    fun simChipUpdatesTheSlotFilter() {
        var filter = CallRecordFilter()
        composeRule.setContent {
            MaterialTheme {
                RecordingsListScreen(records, onFilterChanged = { filter = it }, onOpenRecord = {})
            }
        }
        composeRule.onNodeWithTag("sim-filter-1").performClick()
        composeRule.runOnIdle { assertEquals(1, filter.simSlotIndex) }
    }

    private fun record(id: Long, name: String, slot: Int, start: Long) = CallRecord(
        id = id,
        startedAtEpochMillis = start,
        durationMillis = 12_000L,
        phoneNumber = null,
        simSlotIndex = slot,
        filePath = "/private/recordings/$name",
        recordingMode = "SHIZUKU_VOICE_CALL",
        audioSource = "VOICE_CALL",
        sampleRate = 48_000,
        channelCount = 2,
        dataBytes = 1000L,
        peakSample = 1200,
        rmsSample = 200,
        isSilent = false,
        status = "COMPLETED",
        failureReason = null,
    )
}
