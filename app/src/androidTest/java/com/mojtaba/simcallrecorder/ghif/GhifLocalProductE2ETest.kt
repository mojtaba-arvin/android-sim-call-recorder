package com.mojtaba.simcallrecorder.ghif

import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertExists
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mojtaba.simcallrecorder.OptionalGhifIntegrationFactory
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@LargeTest
class GhifLocalProductE2ETest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test(timeout = 900_000)
    fun nativeAndroidAppUploadsRealVoxPipeAudioAndRendersTranscriptFromGhif() {
        val arguments = InstrumentationRegistry.getArguments()
        val challengeId = requireNotNull(arguments.getString("ghifLocalChallengeId")) {
            "The local GHif OTP challenge ID was not supplied by the E2E workflow."
        }
        val otp = requireNotNull(arguments.getString("ghifLocalOtp")) {
            "The local GHif OTP was not supplied by the E2E workflow."
        }
        assertTrue(challengeId.isNotBlank())
        assertTrue(otp.matches(Regex("^[0-9]{6}$")))

        val context = composeRule.activity.applicationContext
        val externalFiles = requireNotNull(context.getExternalFilesDir(null)) {
            "The app-specific external files directory is unavailable."
        }
        val audioFile = File(externalFiles, "ghif-local-sample.wav")
        assertTrue("The real local VoxPipe WAV fixture was not staged on the emulator.", audioFile.isFile)
        assertTrue("The staged WAV fixture is empty.", audioFile.length() > 16L)

        val integration = OptionalGhifIntegrationFactory.create(context) as? GhifIntegrationImpl
            ?: throw AssertionError("The ghifLocal application flavor did not load its native GHif integration.")
        assertTrue("The ghifLocal app flavor is not configured with the GHif API.", integration.isConfigured)

        try {
            val transcript = runBlocking(Dispatchers.IO) {
                val session = integration.verifyOtp(challengeId, otp)
                assertNotNull("The native GHif login did not create an authenticated session.", session)

                val recording = integration.uploadRecording(Uri.fromFile(audioFile))
                assertEquals(recording.id, integration.lastRecordingId())

                val deadline = SystemClock.elapsedRealtime() + 240_000L
                var latestState = "pending"
                var transcriptResult: GhifRecordingProcessingResult? = null
                while (SystemClock.elapsedRealtime() < deadline) {
                    val status = integration.recordingProcessingStatus(recording.id)
                    latestState = status.state
                    if (latestState == "failed" || latestState == "cancelled") {
                        throw AssertionError("GHif processing ended in $latestState for " + recording.id + ".")
                    }
                    if (latestState == "completed") {
                        transcriptResult = integration.recordingProcessingResult(recording.id)
                        if (transcriptResult?.result != null) break
                    }
                    SystemClock.sleep(2_000L)
                }

                val completed = transcriptResult
                    ?: throw AssertionError("Timed out waiting for GHif transcript; last state=$latestState.")
                assertEquals("completed", completed.state)
                val text = requireNotNull(completed.result?.text) {
                    "GHif marked processing completed without a transcript result."
                }
                val normalized = text.lowercase()
                for (word in listOf("hello", "world", "local", "speech", "test")) {
                    assertTrue("Transcript did not contain '$word': $text", normalized.contains(word))
                }
                text
            }

            composeRule.setContent {
                MaterialTheme {
                    integration.Content()
                }
            }

            composeRule.waitUntil(timeoutMillis = 20_000L) {
                composeRule.onAllNodesWithText("Transcript (", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.onNodeWithText("Upload WAV recording").assertIsDisplayed()
            composeRule.onNodeWithText("Transcript (en)", substring = true).assertExists()
            for (word in listOf("hello", "world", "local", "speech", "test")) {
                composeRule.onNodeWithText(word, substring = true).assertExists()
            }
            composeRule.onNodeWithText("Processing state: completed", substring = true).assertExists()
            assertTrue(transcript.isNotBlank())
            println("GHIF_ANDROID_PRODUCT_E2E_PASSED")
        } finally {
            runCatching { runBlocking(Dispatchers.IO) { integration.signOut() } }
            audioFile.delete()
        }
    }
}
