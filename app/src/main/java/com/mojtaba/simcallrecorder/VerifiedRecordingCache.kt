package com.mojtaba.simcallrecorder

import android.content.Context
import com.mojtaba.simcallrecorder.sdk.SdkRecordingStatus
import com.mojtaba.simcallrecorder.sdk.SdkRecordingSummary
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/** Materializes only SDK-verified streams into a disposable cache for playback/export. */
internal class VerifiedRecordingCache(context: Context) {
    private val root = File(context.cacheDir, "verified-recordings")

    suspend fun materialize(sdk: SimCallRecorderSdk, summary: SdkRecordingSummary): File? =
        withContext(Dispatchers.IO) {
            if (summary.status !in setOf(SdkRecordingStatus.COMPLETED, SdkRecordingStatus.RECOVERED)) {
                return@withContext null
            }
            val expected = summary.sha256
                ?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                ?: return@withContext null
            if (!root.exists() && !root.mkdirs()) return@withContext null
            val target = File(root, "$expected.wav")
            if (target.isFile && target.length() > 44L && sha256(target) == expected) {
                return@withContext target
            }
            target.delete()
            val stream = sdk.openRecording(summary.handle) ?: return@withContext null
            val temporary = File.createTempFile("verified-recording-", ".tmp", root)
            try {
                stream.use { input ->
                    FileOutputStream(temporary).use { output ->
                        input.copyTo(output)
                        output.flush()
                        output.fd.sync()
                    }
                }
                if (!temporary.isFile || temporary.length() <= 44L || sha256(temporary) != expected) {
                    return@withContext null
                }
                if (!temporary.renameTo(target)) {
                    temporary.copyTo(target, overwrite = true)
                    temporary.delete()
                }
                target.takeIf { it.isFile && sha256(it) == expected }
            } finally {
                temporary.delete()
            }
        }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
