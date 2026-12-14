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

    @Test
    fun savedPreferenceCannotActivateDraftTelemetryOrCauseNetworkRequests() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences(
            "ghif-telemetry-consent-gate-${UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        GhifTelemetryConsentStore(context, preferences).setEnabled(true)
        val queuePreferences = context.getSharedPreferences(
            "ghif-telemetry-queue-gate-${UUID.randomUUID()}",
            Context.MODE_PRIVATE,
        )
        val queue = GhifTelemetryQueue(context, queuePreferences)
        val api = GhifApiClient(
            "https://api.example.test",
            GhifConnectionFactory { throw AssertionError("Draft telemetry must not make network requests.") },
        )
        val tokens = object : GhifTokenStore {
            override fun read(): GhifTokens? = null
            override fun save(tokens: GhifTokens) = Unit
            override fun clear() = Unit
        }
        val repository = GhifTelemetryRepository(api, api, tokens, queue, enabled = false)

        assertFalse(repository.appOpened(UUID.randomUUID().toString(), "1.2.3", "launcher"))
        assertTrue(repository.flush().status == GhifTelemetryFlushStatus.DISABLED)
        assertTrue(queue.pendingCount() == 0)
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
