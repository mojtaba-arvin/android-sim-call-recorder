package com.mojtaba.simcallrecorder.recording.shizuku

import android.os.ParcelFileDescriptor
import java.io.File
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull

/** Rejects a capture when the remote recorder did not acknowledge a clean stop. */
internal fun privilegedCaptureFailure(remoteStopSucceeded: Boolean, backendError: String?): String? =
    when {
        !remoteStopSucceeded -> "The privileged recorder did not confirm a clean stop."
        !backendError.isNullOrBlank() -> backendError.trim()
        else -> null
    }

/**
 * A dead privileged Binder cannot acknowledge a clean AudioRecord stop. Close the PCM reader,
 * cancel its writer, and discard every unconfirmed temporary output. Returns false if cleanup
 * cannot be confirmed within the bounded writer-termination window.
 */
internal suspend fun discardUnconfirmedPrivilegedCapture(
    reader: ParcelFileDescriptor?,
    writer: Job?,
    files: List<File>,
): Boolean {
    var clean = true
    if (reader != null && runCatching { reader.close() }.isFailure) clean = false
    if (writer != null) {
        writer.cancel()
        val stopped = withTimeoutOrNull(2_000L) {
            writer.join()
            true
        } ?: false
        if (!stopped) clean = false
    }
    files.distinct().forEach { file ->
        if (file.exists() && !runCatching { file.delete() }.getOrDefault(false)) {
            clean = false
        }
    }
    return clean
}
