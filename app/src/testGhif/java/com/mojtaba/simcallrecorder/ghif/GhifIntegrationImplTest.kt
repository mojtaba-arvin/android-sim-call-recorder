package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GhifIntegrationImplTest {
    @Test
    fun draftTelemetryCannotBeEnabledOrFlushedFromForegroundLifecycle() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_product_preferences", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
        context.getSharedPreferences("ghif_telemetry_queue_v1", Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()

        val integration = GhifIntegrationImpl(context)

        assertFalse(integration.telemetryAvailable)
        assertFalse(integration.telemetryEnabled())
        assertThrows(IllegalStateException::class.java) {
            integration.setTelemetryOptIn(true)
        }
        assertFalse(integration.telemetryEnabled())

        integration.onForeground()

        assertFalse(integration.telemetryEnabled())
    }
}
