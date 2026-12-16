package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GhifAuthRepositoryTest {
    @Test
    fun verificationPersistsTokensAndUsesStableInstallationIdentity() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_installation_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val api = FakeApi()
        val store = MemoryTokenStore()
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        val first = repository.verifyOtp("123e4567-e89b-12d3-a456-426614174000", "123456", "My Android")
        repository.registerCurrentDevice("My Android")

        assertEquals(api.tokens, first)
        assertEquals(api.tokens, store.value)
        assertEquals(api.verifiedDevice?.clientDeviceId, api.registeredDevice?.clientDeviceId)
        assertEquals("android", api.verifiedDevice?.platform)
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun sessionInspectionWithoutStoredTokensDoesNotCallNetwork() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore()
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), telemetryQueue(context))

        assertNull(repository.inspectSession())
        assertEquals(0, api.inspectSessionCalls)
    }

    @Test
    fun deviceRegistrationWithoutStoredSessionDoesNotCallNetwork() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val repository = GhifAuthRepository(
            api,
            MemoryTokenStore(),
            GhifInstallationIdentity(context),
            telemetryQueue(context),
        )

        assertThrows(IllegalStateException::class.java) {
            repository.registerCurrentDevice("My Android")
        }
        assertEquals(0, api.registeredDeviceCalls)
    }

    @Test
    fun repeatedDeviceRegistrationReusesStableInstallationIdentity() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_installation_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val api = FakeApi()
        val store = MemoryTokenStore().apply { value = api.tokens }
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), telemetryQueue(context))

        val first = repository.registerCurrentDevice("My Android")
        val second = repository.registerCurrentDevice("My Android")

        assertEquals(first.clientDeviceId, second.clientDeviceId)
        assertEquals(first.clientDeviceId, api.registeredDevice?.clientDeviceId)
        assertEquals(2, api.registeredDeviceCalls)
    }

    @Test
    fun refreshReplacesRotatedTokensAndUnauthorizedReuseClearsSessionAndQueue() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore().apply { value = api.tokens }
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        val rotated = repository.refresh()
        assertEquals(api.rotatedTokens, rotated)
        assertEquals(api.rotatedTokens, store.value)
        assertEquals(1, queue.pendingCount())

        api.refreshFailure = GhifApiException(401, "unauthorized", null)
        assertThrows(GhifApiException::class.java) { repository.refresh() }
        assertNull(store.value)
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun refreshWithoutStoredSessionDiscardsOrphanedTelemetry() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore()
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        assertThrows(IllegalStateException::class.java) { repository.refresh() }
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun logoutWithoutStoredSessionDiscardsOrphanedTelemetry() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore()
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        repository.logout()
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun logoutClearsLocalTokensAndTelemetryEvenWhenServerIsUnavailable() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi().apply { logoutFailure = GhifApiException(503, "delivery_unavailable", null) }
        val store = MemoryTokenStore().apply { value = api.tokens }
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        assertThrows(GhifApiException::class.java) { repository.logout() }
        assertNull(store.value)
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun logoutDiscardsTelemetryWhenLocalTokenClearFails() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore().apply {
            value = api.tokens
            clearFailure = IllegalStateException("local token storage unavailable")
        }
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        assertThrows(IllegalStateException::class.java) { repository.logout() }
        assertEquals(api.tokens, store.value)
        assertEquals(0, queue.pendingCount())
    }

    @Test
    fun rejectedRefreshDiscardsTelemetryWhenLocalTokenClearFails() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi().apply { refreshFailure = GhifApiException(401, "invalid_refresh", null) }
        val store = MemoryTokenStore().apply {
            value = api.tokens
            clearFailure = IllegalStateException("local token storage unavailable")
        }
        val queue = telemetryQueue(context).apply(::enqueuePendingEvent)
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context), queue)

        assertThrows(IllegalStateException::class.java) { repository.refresh() }
        assertEquals(api.tokens, store.value)
        assertEquals(0, queue.pendingCount())
    }

    private fun telemetryQueue(context: Context): GhifTelemetryQueue {
        val preferences = context.getSharedPreferences("ghif-auth-telemetry-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        return GhifTelemetryQueue(context, preferences)
    }

    private fun enqueuePendingEvent(queue: GhifTelemetryQueue) {
        val sessionId = UUID.randomUUID().toString()
        queue.enqueue(sessionId, NOW) { sequence ->
            GhifTelemetryEvent(
                eventId = UUID.randomUUID().toString(),
                sequence = sequence,
                eventType = "app_opened",
                occurredAt = "2026-12-13T00:00:00Z",
                appVersion = "1.2.3",
                properties = JSONObject().put("launch_source", "launcher"),
                operationId = null,
                queuedAtMs = NOW,
            )
        }
    }

    private class MemoryTokenStore : GhifTokenStore {
        var value: GhifTokens? = null
        var clearFailure: IllegalStateException? = null
        override fun read(): GhifTokens? = value
        override fun save(tokens: GhifTokens) { value = tokens }
        override fun clear() {
            clearFailure?.let { throw it }
            value = null
        }
    }

    private class FakeApi : GhifApi {
        val tokens = GhifTokens("access-token", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG", "Bearer", "2026-12-12T12:15:00Z")
        val rotatedTokens = GhifTokens("access-rotated", "BCDEFGHIJKLMNOPQRSTUVWXYZ0123456789abcdefg", "Bearer", "2026-12-12T12:30:00Z")
        var verifiedDevice: GhifDeviceInput? = null
        var registeredDevice: GhifDeviceInput? = null
        var registeredDeviceCalls = 0
        var inspectSessionCalls = 0
        var refreshFailure: GhifApiException? = null
        var logoutFailure: GhifApiException? = null

        override fun requestOtp(phone: String, region: String?) = GhifOtpChallenge("123e4567-e89b-12d3-a456-426614174000", "2026-12-12T12:00:00Z")
        override fun verifyOtp(challengeId: String, code: String, device: GhifDeviceInput?): GhifTokens {
            verifiedDevice = device
            return tokens
        }
        override fun refresh(refreshToken: String): GhifTokens {
            refreshFailure?.let { throw it }
            return rotatedTokens
        }
        override fun inspectSession(accessToken: String): GhifSessionProjection {
            inspectSessionCalls += 1
            return GhifSessionProjection("123e4567-e89b-12d3-a456-426614174000", null, "2026-12-12T12:15:00Z", true)
        }
        override fun logout(accessToken: String) { logoutFailure?.let { throw it } }
        override fun registerDevice(accessToken: String, device: GhifDeviceInput): GhifDevice {
            registeredDeviceCalls += 1
            registeredDevice = device
            return GhifDevice("123e4567-e89b-12d3-a456-426614174001", device.clientDeviceId, device.displayName, device.platform, "2026-12-12T11:00:00Z", "2026-12-12T11:30:00Z", null)
        }
        override fun listDevices(accessToken: String) = emptyList<GhifDevice>()
        override fun revokeDevice(accessToken: String, deviceId: String) = Unit
    }

    private companion object {
        const val NOW = 1_797_000_000_000L
    }
}
