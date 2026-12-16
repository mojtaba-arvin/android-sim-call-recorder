package com.mojtaba.simcallrecorder.ghif

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

@RunWith(RobolectricTestRunner::class)
class GhifApiClientTest {
    @Test
    fun otpChallengeUsesDraftContractAndDoesNotSendBearerToken() {
        val factory = RecordingFactory(
            Reply(
                202,
                """{"challenge_id":"123e4567-e89b-12d3-a456-426614174000","expires_at":"2026-12-12T12:00:00Z"}""",
            ),
        )
        val api = GhifApiClient("https://api.example.test/mobile", factory)

        val challenge = api.requestOtp("+15555550123", "us")

        assertEquals("123e4567-e89b-12d3-a456-426614174000", challenge.challengeId)
        val connection = factory.connections.single()
        assertEquals("POST", connection.requestMethod)
        assertEquals("/mobile/v1/auth/otp/challenges", connection.url.path)
        assertEquals("+15555550123", JSONObject(connection.writtenBody()).getString("phone"))
        assertEquals("US", JSONObject(connection.writtenBody()).getString("region"))
        assertNull(connection.getRequestProperty("Authorization"))
        assertEquals("no-store", connection.getRequestProperty("Cache-Control"))
        assertFalse(connection.instanceFollowRedirects)
        assertTrue(connection.disconnected)
    }

    @Test
    fun verifyAndRefreshUseOneTimeTokenContract() {
        val tokens = """{"access_token":"access-token","refresh_token":"abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG","token_type":"Bearer","expires_at":"2026-12-12T12:15:00Z"}"""
        val factory = RecordingFactory(Reply(200, tokens), Reply(200, tokens))
        val api = GhifApiClient("https://api.example.test", factory)

        val issued = api.verifyOtp(
            "123e4567-e89b-12d3-a456-426614174000",
            "123456",
            GhifDeviceInput("installation-uuid", "My Android", "android"),
        )
        val rotated = api.refresh(issued.refreshToken)

        assertEquals("Bearer", issued.tokenType)
        assertEquals(issued.refreshToken, rotated.refreshToken)
        val verifyBody = JSONObject(factory.connections[0].writtenBody())
        assertEquals("installation-uuid", verifyBody.getString("client_device_id"))
        assertEquals("My Android", verifyBody.getString("display_name"))
        assertEquals("android", verifyBody.getString("platform"))
        val refreshBody = JSONObject(factory.connections[1].writtenBody())
        assertEquals(issued.refreshToken, refreshBody.getString("refresh_token"))
        assertEquals("/v1/auth/otp/verify", factory.connections[0].url.path)
        assertEquals("/v1/auth/refresh", factory.connections[1].url.path)
    }

    @Test
    fun sessionLogoutAndDeviceLifecycleUseBearerAuthorization() {
        val session = """{"session_id":"123e4567-e89b-12d3-a456-426614174000","device_id":null,"expires_at":"2026-12-12T12:15:00Z","active":true}"""
        val device = """{"id":"123e4567-e89b-12d3-a456-426614174001","client_device_id":"installation-uuid","display_name":"My Android","platform":"android","created_at":"2026-12-12T11:00:00Z","last_seen_at":"2026-12-12T11:30:00Z","revoked_at":null}"""
        val factory = RecordingFactory(
            Reply(200, session),
            Reply(204, ""),
            Reply(200, device),
            Reply(200, """{"devices":[$device]}"""),
            Reply(204, ""),
        )
        val api = GhifApiClient("https://api.example.test", factory)

        assertTrue(api.inspectSession("access-token").active)
        api.logout("access-token")
        assertEquals("123e4567-e89b-12d3-a456-426614174001", api.registerDevice("access-token", GhifDeviceInput("installation-uuid", "My Android")).id)
        assertEquals(1, api.listDevices("access-token").size)
        api.revokeDevice("access-token", "123e4567-e89b-12d3-a456-426614174001")

        assertEquals("GET", factory.connections[0].requestMethod)
        assertEquals("POST", factory.connections[1].requestMethod)
        assertEquals("POST", factory.connections[2].requestMethod)
        assertEquals("GET", factory.connections[3].requestMethod)
        assertEquals("DELETE", factory.connections[4].requestMethod)
        factory.connections.forEach { assertEquals("Bearer access-token", it.getRequestProperty("Authorization")) }
    }

    @Test
    fun pushTokenClientPinsMergedGhifContractRevision() {
        val input = javaClass.classLoader!!.getResourceAsStream("mobile-client-api-v1-contract-pin.json")
            ?: error("Merged Ghif mobile API contract pin is missing.")
        val pin = JSONObject(input.bufferedReader().use { it.readText() })
        val routes = pin.getJSONObject("push_token_routes")

        assertEquals("1.0.0", pin.getString("contract_version"))
        assertEquals("mojtaba-arvin/ghif", pin.getString("source_repository"))
        assertEquals("921f02006ec1e5730683227733542734528f793c", pin.getString("source_commit"))
        assertEquals("POST /v1/push-tokens", routes.getString("register_or_rotate"))
        assertEquals("GET /v1/push-tokens", routes.getString("list"))
        assertEquals("DELETE /v1/push-tokens/{provider}", routes.getString("revoke"))
        assertFalse(pin.getBoolean("raw_token_returned"))
        assertFalse(pin.getBoolean("enabled_by_default"))
    }

    @Test
    fun pushTokenLifecycleUsesAuthenticatedDeviceScopedEndpointsWithoutEchoingToken() {
        val token = "fixture-only-not-a-real-provider-token"
        val registration = """{"registration_id":"123e4567-e89b-12d3-a456-426614174001","provider":"fcm","platform":"android","state":"registered","created_at":"2026-12-16T12:00:00Z","updated_at":"2026-12-16T12:00:00Z"}"""
        val listing = """{"registrations":[$registration]}"""
        val factory = RecordingFactory(Reply(200, registration), Reply(200, listing), Reply(204, ""))
        val api = GhifApiClient("https://api.example.test/mobile", factory)

        val created = api.registerPushToken("access-token", "fcm", "android", token)
        val current = api.listPushTokenRegistrations("access-token")
        api.revokePushToken("access-token", "fcm")

        assertEquals("fcm", created.provider)
        assertEquals("android", created.platform)
        assertEquals("registered", created.state)
        assertEquals(1, current.size)
        assertEquals(created.registrationId, current.single().registrationId)
        assertEquals("POST", factory.connections[0].requestMethod)
        assertEquals("/mobile/v1/push-tokens", factory.connections[0].url.path)
        assertEquals(token, JSONObject(factory.connections[0].writtenBody()).getString("token"))
        assertEquals("GET", factory.connections[1].requestMethod)
        assertEquals("/mobile/v1/push-tokens", factory.connections[1].url.path)
        assertEquals("DELETE", factory.connections[2].requestMethod)
        assertEquals("/mobile/v1/push-tokens/fcm", factory.connections[2].url.path)
        factory.connections.forEach {
            assertEquals("Bearer access-token", it.getRequestProperty("Authorization"))
            assertEquals("no-store", it.getRequestProperty("Cache-Control"))
            assertFalse(it.instanceFollowRedirects)
        }
    }

    @Test
    fun pushTokenInputRejectsIncompatibleProviderAndNonAsciiTokenBeforeNetwork() {
        val factory = RecordingFactory()
        val api = GhifApiClient("https://api.example.test", factory)
        val providerMismatch = runCatching {
            api.registerPushToken("access-token", "apns", "android", "fixture-only-not-a-real-token")
        }.exceptionOrNull()
        val whitespaceToken = runCatching {
            api.registerPushToken("access-token", "fcm", "android", "fixture token with spaces")
        }.exceptionOrNull()
        val nonAsciiToken = runCatching {
            api.registerPushToken("access-token", "fcm", "android", "fixture-token-contains-é")
        }.exceptionOrNull()
        assertTrue(providerMismatch is IllegalArgumentException)
        assertTrue(whitespaceToken is IllegalArgumentException)
        assertTrue(nonAsciiToken is IllegalArgumentException)
        assertTrue(factory.connections.isEmpty())
    }

    @Test
    fun rateLimitPreservesRetryAfterWithoutEchoingPhoneOrResponseBody() {
        val factory = RecordingFactory(Reply(429, """{"error":"rate_limited","detail":"private-value"}""", mapOf("Retry-After" to "60")))
        val api = GhifApiClient("https://api.example.test", factory)
        var failure: GhifApiException? = null

        try {
            api.requestOtp("+15555550123")
        } catch (caught: GhifApiException) {
            failure = caught
        }

        assertEquals(429, failure?.statusCode)
        assertEquals("rate_limited", failure?.errorCode)
        assertEquals(60, failure?.retryAfterSeconds)
        assertFalse(failure?.message.orEmpty().contains("+15555550123"))
        assertFalse(failure?.message.orEmpty().contains("private-value"))
    }

    @Test
    fun insecureBaseUrlsAndMalformedOtpAreRejectedBeforeNetwork() {
        var rejected = false
        try {
            GhifApiClient("http://api.example.test", RecordingFactory())
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)

        val factory = RecordingFactory()
        val api = GhifApiClient("https://api.example.test", factory)
        rejected = false
        try {
            api.verifyOtp("123e4567-e89b-12d3-a456-426614174000", "12", null)
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue(rejected)
        assertTrue(factory.connections.isEmpty())
    }

    private data class Reply(
        val status: Int,
        val body: String,
        val headers: Map<String, String> = emptyMap(),
    )

    private class RecordingFactory(vararg replies: Reply) : GhifConnectionFactory {
        private val pending = ArrayDeque(replies.toList())
        val connections = mutableListOf<FakeConnection>()

        override fun open(url: URL): HttpURLConnection {
            val reply = pending.removeFirst()
            return FakeConnection(url, reply).also(connections::add)
        }
    }

    private class FakeConnection(url: URL, private val reply: Reply) : HttpURLConnection(url) {
        private val output = ByteArrayOutputStream()
        private val requestHeaders = mutableMapOf<String, String>()
        private var outputRequested = false
        var disconnected = false
            private set

        override fun connect() = Unit
        override fun disconnect() { disconnected = true }
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = reply.status
        override fun getInputStream(): InputStream = ByteArrayInputStream(reply.body.toByteArray(StandardCharsets.UTF_8))
        override fun getErrorStream(): InputStream? = if (reply.status >= 400) {
            ByteArrayInputStream(reply.body.toByteArray(StandardCharsets.UTF_8))
        } else {
            null
        }
        override fun getOutputStream(): OutputStream {
            outputRequested = true
            return output
        }
        override fun setRequestProperty(key: String, value: String) {
            check(!outputRequested) { "Request headers must be set before opening the request body." }
            requestHeaders[key] = value
        }
        override fun getRequestProperty(key: String): String? = requestHeaders[key]
        override fun getHeaderField(name: String): String? = reply.headers[name]

        fun writtenBody(): String = output.toString(StandardCharsets.UTF_8.name())
    }
}
