package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class GhifAuthRepositoryTest {
    @Test
    fun verificationPersistsTokensAndUsesStableInstallationIdentity() {
        val context = RuntimeEnvironment.getApplication()
        context.getSharedPreferences("ghif_installation_v1", Context.MODE_PRIVATE).edit().clear().commit()
        val api = FakeApi()
        val store = MemoryTokenStore()
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context))

        val first = repository.verifyOtp("123e4567-e89b-12d3-a456-426614174000", "123456", "My Android")
        repository.registerCurrentDevice("My Android")

        assertEquals(api.tokens, first)
        assertEquals(api.tokens, store.value)
        assertEquals(api.verifiedDevice?.clientDeviceId, api.registeredDevice?.clientDeviceId)
        assertEquals("android", api.verifiedDevice?.platform)
    }

    @Test
    fun refreshReplacesRotatedTokensAndUnauthorizedReuseClearsSession() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi()
        val store = MemoryTokenStore().apply { value = api.tokens }
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context))

        val rotated = repository.refresh()
        assertEquals(api.rotatedTokens, rotated)
        assertEquals(api.rotatedTokens, store.value)

        api.refreshFailure = GhifApiException(401, "unauthorized", null)
        assertThrows(GhifApiException::class.java) { repository.refresh() }
        assertNull(store.value)
    }

    @Test
    fun logoutClearsLocalTokensEvenWhenServerIsUnavailable() {
        val context = RuntimeEnvironment.getApplication()
        val api = FakeApi().apply { logoutFailure = GhifApiException(503, "delivery_unavailable", null) }
        val store = MemoryTokenStore().apply { value = api.tokens }
        val repository = GhifAuthRepository(api, store, GhifInstallationIdentity(context))

        assertThrows(GhifApiException::class.java) { repository.logout() }
        assertNull(store.value)
    }

    private class MemoryTokenStore : GhifTokenStore {
        var value: GhifTokens? = null
        override fun read(): GhifTokens? = value
        override fun save(tokens: GhifTokens) { value = tokens }
        override fun clear() { value = null }
    }

    private class FakeApi : GhifApi {
        val tokens = GhifTokens("access-token", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG", "Bearer", "2026-12-12T12:15:00Z")
        val rotatedTokens = GhifTokens("access-rotated", "BCDEFGHIJKLMNOPQRSTUVWXYZ0123456789abcdefg", "Bearer", "2026-12-12T12:30:00Z")
        var verifiedDevice: GhifDeviceInput? = null
        var registeredDevice: GhifDeviceInput? = null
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
        override fun inspectSession(accessToken: String) = GhifSessionProjection("123e4567-e89b-12d3-a456-426614174000", null, "2026-12-12T12:15:00Z", true)
        override fun logout(accessToken: String) { logoutFailure?.let { throw it } }
        override fun registerDevice(accessToken: String, device: GhifDeviceInput): GhifDevice {
            registeredDevice = device
            return GhifDevice("123e4567-e89b-12d3-a456-426614174001", device.clientDeviceId, device.displayName, device.platform, "2026-12-12T11:00:00Z", "2026-12-12T11:30:00Z", null)
        }
        override fun listDevices(accessToken: String) = emptyList<GhifDevice>()
        override fun revokeDevice(accessToken: String, deviceId: String) = Unit
    }
}
