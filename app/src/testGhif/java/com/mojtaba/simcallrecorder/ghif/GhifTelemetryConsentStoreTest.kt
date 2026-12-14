package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GhifTelemetryConsentStoreTest {
    @Test
    fun preferenceDefaultsToDisabled() {
        val store = store()
        assertFalse(store.isEnabled())
    }

    @Test
    fun explicitChoicePersistsAcrossStoreInstancesAndCanBeRevoked() {
        val context = RuntimeEnvironment.getApplication()
        val preferencesName = "ghif-telemetry-consent-${UUID.randomUUID()}"
        val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
        val first = GhifTelemetryConsentStore(context, preferences)

        first.setEnabled(true)
        assertTrue(GhifTelemetryConsentStore(context, preferences).isEnabled())

        first.setEnabled(false)
        assertFalse(GhifTelemetryConsentStore(context, preferences).isEnabled())
    }

    private fun store(): GhifTelemetryConsentStore {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences(
            "ghif-telemetry-consent-${UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        return GhifTelemetryConsentStore(context, preferences)
    }
}
