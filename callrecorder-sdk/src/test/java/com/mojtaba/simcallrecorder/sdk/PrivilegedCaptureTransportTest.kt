package com.mojtaba.simcallrecorder.sdk

import android.os.ParcelFileDescriptor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class PrivilegedCaptureTransportTest {
    @Test
    fun coreOnlyConsumerReportsUnavailableAndNeverStartsPrivilegedCapture() = runBlocking {
        val transport = UnavailablePrivilegedCaptureTransport()
        assertFalse(transport.isCaptureReady)
        assertNull(transport.authorizedHostUid)
        assertTrue(transport.connectionStatus.value.contains("not installed", ignoreCase = true))

        transport.refreshConnectionStatus()
        transport.connectOrRequestPermission()
        assertFalse(transport.isCaptureReady)

        val pipe = ParcelFileDescriptor.createPipe()
        try {
            try {
                transport.startVoiceCallCapture(pipe[1], 48_000, 1)
                throw AssertionError("A core-only SDK must not start privileged capture.")
            } catch (_: UnsupportedOperationException) {
                // Expected: the optional Shizuku artifact is absent.
            }
            transport.stopVoiceCallCapture()
        } finally {
            pipe[0].close()
            pipe[1].close()
        }
    }
}
