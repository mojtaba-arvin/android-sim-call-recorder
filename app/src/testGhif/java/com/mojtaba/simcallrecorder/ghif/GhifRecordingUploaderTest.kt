package com.mojtaba.simcallrecorder.ghif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.File
import java.io.IOException
import java.net.URL

@RunWith(RobolectricTestRunner::class)
class GhifRecordingUploaderTest {
    @Test
    fun retryAfterWorkerInterruptionResumesFromServerPartReceipts() {
        val context = RuntimeEnvironment.getApplication()
        val stateStore = GhifUploadStateStore(context)
        val file = File.createTempFile("ghif-upload-", ".wav", context.cacheDir)
        val bytes = ByteArray(44)
        "RIFF".toByteArray().copyInto(bytes, 0)
        "WAVE".toByteArray().copyInto(bytes, 8)
        bytes.indices.drop(12).forEach { bytes[it] = it.toByte() }
        file.writeBytes(bytes)

        try {
            val api = FakeRecordingApi()
            val first = GhifRecordingUploader(api, stateStore, { "access-token" }, { "refreshed-token" })
            assertThrows(IOException::class.java) {
                first.upload(file, 1_200)
            }

            val saved = stateStore.read(api.expectedSha256)
            assertNotNull(saved?.sessionId)
            assertEquals(1, api.partCalls[1])
            assertEquals(1, api.partCalls[2])

            val resumed = GhifRecordingUploader(api, stateStore, { "access-token" }, { "refreshed-token" })
                .upload(file, 1_200)

            assertEquals(api.recordingId, resumed.id)
            assertEquals(1, api.createCount)
            assertEquals(1, api.partCalls[1])
            assertEquals(2, api.partCalls[2])
            assertEquals(1, api.partCalls[3])
            assertEquals(1, api.finalizeCount)
            assertEquals(api.recordingId, stateStore.read(api.expectedSha256)?.recordingId)
        } finally {
            file.delete()
            stateStore.remove(sha256(bytes))
        }
    }

    private fun sha256(bytes: ByteArray): String =
        java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private class FakeRecordingApi : GhifRecordingApi {
        val recordingId = "00000000-0000-4000-8000-000000000021"
        private val sessionId = "00000000-0000-4000-8000-000000000020"
        var createCount = 0
        var finalizeCount = 0
        val partCalls = mutableMapOf<Int, Int>()
        val expectedSha256 = ""
        private var sessionSha256 = ""
        private val parts = linkedMapOf<Int, GhifUploadPartReceipt>()
        private var interrupted = false

        override fun createRecordingUpload(
            accessToken: String,
            contentType: String,
            expectedSize: Long,
            expectedSha256: String,
            durationMs: Long,
            idempotencyKey: String,
        ): GhifUploadSession {
            createCount++
            sessionSha256 = expectedSha256
            return session(expectedSize, expectedSha256)
        }

        override fun getRecordingUpload(accessToken: String, sessionId: String): GhifUploadSessionWithParts {
            return GhifUploadSessionWithParts(session(44, sessionSha256), parts.values.toList())
        }

        override fun uploadRecordingPart(
            accessToken: String,
            sessionId: String,
            partNumber: Int,
            bytes: ByteArray,
            sha256: String,
        ): GhifUploadPartReceipt {
            partCalls[partNumber] = (partCalls[partNumber] ?: 0) + 1
            if (partNumber == 2 && !interrupted) {
                interrupted = true
                throw IOException("simulated network interruption")
            }
            return GhifUploadPartReceipt(partNumber, bytes.size.toLong(), sha256, "stored")
                .also { parts[partNumber] = it }
        }

        override fun finalizeRecordingUpload(accessToken: String, sessionId: String): GhifRecording {
            finalizeCount++
            return GhifRecording(
                recordingId,
                "uploaded",
                "audio/wav",
                44,
                sessionSha256,
                1_200,
                "2026-12-14T00:00:00Z",
                "2026-12-14T00:00:01Z",
            )
        }

        override fun getRecordingProcessingStatus(
            accessToken: String,
            recordingId: String,
        ): GhifRecordingProcessingStatus = error("not used")

        override fun getRecordingProcessingResult(
            accessToken: String,
            recordingId: String,
        ): GhifRecordingProcessingResult = error("not used")

        override fun cancelRecordingUpload(accessToken: String, sessionId: String) = Unit

        private fun session(size: Long, sha256: String) = GhifUploadSession(
            id = sessionId,
            recordingId = recordingId,
            status = "open",
            contentType = "audio/wav",
            expectedSize = size,
            expectedSha256 = sha256,
            partSize = 16,
            expectedParts = 3,
            expiresAt = "2026-12-15T00:00:00Z",
            createdAt = "2026-12-14T00:00:00Z",
        )
    }
}
