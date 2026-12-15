package com.mojtaba.simcallrecorder.ghif

import android.net.Uri
import android.os.SystemClock
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mojtaba.simcallrecorder.OptionalGhifIntegrationFactory
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GhifLocalProductE2ETest {
    @get:Rule
    val composeRule = createComposeRule()

    @Test(timeout = 900_000L)
    fun uploadsRealSpeechThroughGhifAndRendersTranscriptAfterClientRecreation() {
        val arguments = InstrumentationRegistry.getArguments()
        val challengeId = arguments.getString("ghifLocalChallengeId")
        val otp = arguments.getString("ghifLocalOtp")
        assumeTrue(
            "Live local-product credentials are supplied only by the GHif product E2E workflow",
            !challengeId.isNullOrBlank() && !otp.isNullOrBlank(),
        )

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val recordingFile = File(
            requireNotNull(context.getExternalFilesDir(null)),
            "ghif-local-sample.wav",
        )
        if (!recordingFile.isFile) {
            val testContext = InstrumentationRegistry.getInstrumentation().context
            testContext.assets.open("ghif-local-sample.wav").use { input ->
                recordingFile.outputStream().use { output -> input.copyTo(output) }
            }
        }
        assertTrue("The real WAV fixture must be copied into app-specific external storage", recordingFile.isFile)
        assertTrue("The WAV fixture must contain audio bytes", recordingFile.length() > 16)

        val integration = OptionalGhifIntegrationFactory.create(context) as? GhifIntegrationImpl
            ?: throw AssertionError("The ghifLocal application flavor did not load its native GHif integration.")
        assertTrue("Ghif Local flavor must have a configured GHif API origin", integration.isConfigured)
        assertNotNull(
            "The native GHif client must verify the one-time challenge and register this device",
            integration.verifyOtp(requireNotNull(challengeId), requireNotNull(otp)),
        )

        val recording = integration.uploadRecording(Uri.fromFile(recordingFile))
        assertTrue("GHif must return a durable recording identifier", recording.id.isNotBlank())

        // Recreate the client to prove that the authenticated session and queued recording
        // reference survive client recreation before the UI reads the GHif-owned result.
        val resumedIntegration = OptionalGhifIntegrationFactory.create(context) as? GhifIntegrationImpl
            ?: throw AssertionError("The ghifLocal application flavor did not reload its native GHif integration.")
        assertNotNull("The native client session must survive recreation", resumedIntegration.inspectSession())
        assertEquals(recording.id, resumedIntegration.lastRecordingId())

        val deadline = SystemClock.elapsedRealtime() + 600_000L
        var transcript: String? = null
        var terminalState: String? = null
        while (SystemClock.elapsedRealtime() < deadline) {
            val result = runCatching {
                resumedIntegration.recordingProcessingResult(recording.id)
            }.getOrNull()
            if (result != null) {
                terminalState = result.state
                val candidate = result.result?.text?.trim()
                if (result.state == "completed" && !candidate.isNullOrBlank()) {
                    transcript = candidate
                    break
                }
                if (result.state == "failed" || result.state == "cancelled") {
                    throw AssertionError(
                        "GHif reported terminal state ${result.state} for the real local VoxPipe job",
                    )
                }
            }
            Thread.sleep(2_000L)
        }

        assertEquals("The real local VoxPipe job must complete", "completed", terminalState)
        assertTrue("GHif must return a non-empty real model transcript", !transcript.isNullOrBlank())
        val normalizedTranscript = requireNotNull(transcript).lowercase()
        for (word in listOf("hello", "world", "local", "speech", "test")) {
            assertTrue("The real VoxPipe transcript did not contain " + word + ": " + transcript, normalizedTranscript.contains(word))
        }

        composeRule.setContent {
            resumedIntegration.Content()
        }
        composeRule.waitUntil(30_000L) {
            composeRule.onAllNodesWithText("Transcript (", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Signed in to Ghif").assertIsDisplayed()
        composeRule.onNodeWithText("Upload WAV recording").assertIsDisplayed()
        composeRule.onNodeWithText("Processing state: completed").assertIsDisplayed()
        composeRule.onNodeWithText(requireNotNull(transcript), substring = true).assertIsDisplayed()
    }
}
