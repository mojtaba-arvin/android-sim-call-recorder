package com.mojtaba.simcallrecorder.ghif

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
import java.util.Locale

/**
 * Exercises the Android adapter against the shared Ghif contract examples.
 *
 * Source: mojtaba-arvin/ghif tests/fixtures/mobile-client-api-v1.json
 * Commit: 615e84122ec9cdcd788097c3677f2c48e50204a5
 * Source blob: b01dc58902f86d703d39277defa3ec79b204323b
 * Local mirror blob: b01dc58902f86d703d39277defa3ec79b204323b
 *
 * All credentials and identifiers in this fixture are synthetic test values.
 */
@RunWith(RobolectricTestRunner::class)
class GhifSharedContractFixtureTest {
    private val contract by lazy {
        val stream = javaClass.getResourceAsStream("/mobile-client-api-v1.json")
        checkNotNull(stream) { "Shared Ghif mobile contract fixture is missing." }
        stream.bufferedReader().use { JSONObject(it.readText()) }
    }

    @Test
    fun otpChallengeAndRateLimitMatchSharedFixtures() {
        assertEquals("1.0.0", contract.getString("contract_version"))
        val request = fixture("otp-challenge-request")
        val response = fixture("otp-challenge-response")
        val factory = RecordingFactory(reply(response), reply(fixture("otp-challenge-rate-limited")))
        val api = GhifApiClient("https://api.example.test", factory)

        val challenge = api.requestOtp(request.getJSONObject("body").getString("phone"))
        assertEquals("00000000-0000-4000-8000-000000000001", challenge.challengeId)
        assertEquals(response.getJSONObject("body").getString("expires_at"), challenge.expiresAt)
        assertRequest(factory.connections[0], request)

        val failure = assertThrows(GhifApiException::class.java) {
            api.requestOtp(request.getJSONObject("body").getString("phone"))
        }
        assertEquals(429, failure.statusCode)
        assertEquals("rate_limited", failure.errorCode)
        assertRequest(factory.connections[1], request)
    }

    @Test
    fun otpVerificationAndRefreshMatchSharedFixtures() {
        val verifyRequest = fixture("otp-verify-request")
        val verifyResponse = fixture("otp-verify-response")
        val refreshRequest = fixture("refresh-request")
        val refreshResponse = fixture("refresh-response")
        val factory = RecordingFactory(reply(verifyResponse), reply(refreshResponse))
        val api = GhifApiClient("https://api.example.test", factory)
        val input = verifyRequest.getJSONObject("body")

        val issued = api.verifyOtp(
            input.getString("challenge_id"),
            input.getString("code"),
            GhifDeviceInput(
                input.getString("client_device_id"),
                input.getString("display_name"),
                input.getString("platform"),
            ),
        )
        assertTokens(issued, verifyResponse.getJSONObject("body"))
        assertRequest(factory.connections[0], verifyRequest)

        val refreshBody = refreshRequest.getJSONObject("body")
        val rotated = api.refresh(refreshBody.getString("refresh_token"))
        assertTokens(rotated, refreshResponse.getJSONObject("body"))
        assertRequest(factory.connections[1], refreshRequest)
    }

    @Test
    fun sessionInspectionAndLogoutMatchSharedFixtures() {
        val sessionResponse = fixture("session-response")
        val logoutResponse = fixture("logout-response")
        val factory = RecordingFactory(reply(sessionResponse), reply(logoutResponse))
        val api = GhifApiClient("https://api.example.test", factory)

        val session = api.inspectSession("fixture-access-token")
        val expectedSession = sessionResponse.getJSONObject("body")
        assertEquals(expectedSession.getString("session_id"), session.sessionId)
        assertEquals(expectedSession.getString("device_id"), session.deviceId)
        assertEquals(expectedSession.getString("expires_at"), session.expiresAt)
        assertEquals(expectedSession.getBoolean("active"), session.active)
        api.logout("fixture-access-token")

        assertRequest(factory.connections[0], sessionResponse)
        assertRequest(factory.connections[1], logoutResponse)
        factory.connections.forEach {
            assertEquals("Bearer fixture-access-token", it.getRequestProperty("Authorization"))
        }
    }

    @Test
    fun deviceRegisterListAndRevokeMatchSharedFixtures() {
        val registerRequest = fixture("device-register-request")
        val registerResponse = fixture("device-register-response")
        val listResponse = fixture("device-list-response")
        val revokeResponse = fixture("device-revoke-response")
        val requestBody = registerRequest.getJSONObject("body")
        val deviceInput = GhifDeviceInput(
            requestBody.getString("client_device_id"),
            requestBody.getString("display_name"),
            requestBody.getString("platform"),
        )
        val factory = RecordingFactory(
            reply(registerResponse),
            reply(listResponse),
            reply(revokeResponse),
        )
        val api = GhifApiClient("https://api.example.test", factory)

        val registered = api.registerDevice("fixture-access-token", deviceInput)
        val expectedDevice = registerResponse.getJSONObject("body")
        assertEquals(expectedDevice.getString("id"), registered.id)
        assertEquals(expectedDevice.getString("client_device_id"), registered.clientDeviceId)
        assertEquals(expectedDevice.getString("display_name"), registered.displayName)
        assertEquals(expectedDevice.getString("platform"), registered.platform)
        assertEquals(expectedDevice.getString("created_at"), registered.createdAt)
        assertEquals(expectedDevice.getString("last_seen_at"), registered.lastSeenAt)
        assertEquals(null, registered.revokedAt)
        assertRequest(factory.connections[0], registerRequest)

        val devices = api.listDevices("fixture-access-token")
        assertEquals(1, devices.size)
        assertEquals(expectedDevice.getString("id"), devices.single().id)
        assertRequest(factory.connections[1], listResponse)

        api.revokeDevice("fixture-access-token", registered.id)
        assertRequest(factory.connections[2], revokeResponse, registered.id)
        factory.connections.forEach {
            assertEquals("Bearer fixture-access-token", it.getRequestProperty("Authorization"))
        }
    }

    @Test
    fun deviceNotFoundFixtureRemainsAnExplicitApiError() {
        val notFound = fixture("device-revoke-not-found")
        val deviceId = "00000000-0000-4000-8000-000000000003"
        val factory = RecordingFactory(reply(notFound))
        val api = GhifApiClient("https://api.example.test", factory)

        val failure = assertThrows(GhifApiException::class.java) {
            api.revokeDevice("fixture-access-token", deviceId)
        }
        assertEquals(404, failure.statusCode)
        assertEquals("not_found", failure.errorCode)
        assertRequest(factory.connections.single(), notFound, deviceId)
    }

    private fun fixture(name: String): JSONObject {
        val fixtures = contract.getJSONArray("fixtures")
        for (index in 0 until fixtures.length()) {
            val item = fixtures.getJSONObject(index)
            if (item.getString("name") == name) return item
        }
        error("Shared Ghif fixture not found: $name")
    }

    private fun reply(fixture: JSONObject): Reply {
        val body = fixture.optJSONObject("body")?.toString().orEmpty()
        return Reply(fixture.getString("status").toInt(), body)
    }

    private fun assertTokens(actual: GhifTokens, expected: JSONObject) {
        assertEquals(expected.getString("access_token"), actual.accessToken)
        assertEquals(expected.getString("refresh_token"), actual.refreshToken)
        assertEquals(expected.getString("token_type"), actual.tokenType)
        assertEquals(expected.getString("expires_at"), actual.expiresAt)
    }

    private fun assertRequest(connection: FakeConnection, expected: JSONObject, pathValue: String? = null) {
        assertEquals(expected.getString("method").uppercase(Locale.ROOT), connection.requestMethod)
        val expectedPath = expected.getString("path").replace("{deviceID}", pathValue.orEmpty())
        assertEquals(expectedPath, connection.url.path)
        if (expected.getString("direction") == "request") {
            val expectedBody = expected.getJSONObject("body")
            val actualBody = JSONObject(connection.writtenBody())
            val expectedKeys = expectedBody.keys().asSequence().toSet()
            val actualKeys = actualBody.keys().asSequence().toSet()
            assertEquals(expectedKeys, actualKeys)
            expectedKeys.forEach { key ->
                assertEquals(expectedBody.get(key).toString(), actualBody.get(key).toString())
            }
        }
    }

    private data class Reply(val status: Int, val body: String)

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

        override fun connect() = Unit
        override fun disconnect() = Unit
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
        fun writtenBody(): String = output.toString(StandardCharsets.UTF_8.name())
    }
}
