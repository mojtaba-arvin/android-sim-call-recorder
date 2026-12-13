package com.mojtaba.simcallrecorder.ghif

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID

internal data class GhifOtpChallenge(val challengeId: String, val expiresAt: String)
internal data class GhifTokens(val accessToken: String, val refreshToken: String, val tokenType: String, val expiresAt: String)
internal data class GhifSessionProjection(val sessionId: String, val deviceId: String?, val expiresAt: String, val active: Boolean)
internal data class GhifDeviceInput(val clientDeviceId: String, val displayName: String, val platform: String = "android")
internal data class GhifDevice(
    val id: String,
    val clientDeviceId: String,
    val displayName: String,
    val platform: String,
    val createdAt: String,
    val lastSeenAt: String,
    val revokedAt: String?,
)

internal class GhifApiException(
    val statusCode: Int,
    val errorCode: String,
    val retryAfterSeconds: Int?,
) : IOException("Ghif API request failed (" + statusCode + "): " + errorCode)

internal class GhifProtocolException(message: String) : IOException(message)

internal fun interface GhifConnectionFactory {
    fun open(url: URL): HttpURLConnection
}

internal interface GhifApi {
    fun requestOtp(phone: String, region: String? = null): GhifOtpChallenge
    fun verifyOtp(challengeId: String, code: String, device: GhifDeviceInput? = null): GhifTokens
    fun refresh(refreshToken: String): GhifTokens
    fun inspectSession(accessToken: String): GhifSessionProjection
    fun logout(accessToken: String)
    fun registerDevice(accessToken: String, device: GhifDeviceInput): GhifDevice
    fun listDevices(accessToken: String): List<GhifDevice>
    fun revokeDevice(accessToken: String, deviceId: String)
}

internal class GhifApiClient(
    baseUrl: String,
    private val connectionFactory: GhifConnectionFactory = GhifConnectionFactory {
        it.openConnection() as HttpURLConnection
    },
) : GhifApi, GhifTelemetryApi {
    private val baseUri: URI = validateBaseUrl(baseUrl)

    override fun requestOtp(phone: String, region: String?): GhifOtpChallenge {
        require(phone.length in 3..32) { "Phone input length is invalid." }
        if (region != null) require(region.matches(Regex("^[A-Za-z]{2}$"))) {
            "Region must be a two-letter ISO country code."
        }
        val body = JSONObject().put("phone", phone).apply {
            if (region != null) put("region", region.uppercase(Locale.ROOT))
        }
        val json = parseJson(request("POST", "/v1/auth/otp/challenges", body, null, setOf(202)).body, "OTP challenge response")
        val challengeId = requiredString(json, "challenge_id")
        requireUuid(challengeId, "challenge_id")
        return GhifOtpChallenge(challengeId, requiredString(json, "expires_at"))
    }

    override fun verifyOtp(challengeId: String, code: String, device: GhifDeviceInput?): GhifTokens {
        requireUuid(challengeId, "challenge_id")
        require(code.matches(Regex("^[0-9]{6}$"))) { "OTP code must contain six digits." }
        val body = JSONObject().put("challenge_id", challengeId).put("code", code)
        if (device != null) body.putDevice(device)
        return parseTokens(request("POST", "/v1/auth/otp/verify", body, null, setOf(200)).body)
    }

    override fun refresh(refreshToken: String): GhifTokens {
        require(refreshToken.length >= 32) { "Refresh token is invalid." }
        val body = JSONObject().put("refresh_token", refreshToken)
        return parseTokens(request("POST", "/v1/auth/refresh", body, null, setOf(200)).body)
    }

    override fun inspectSession(accessToken: String): GhifSessionProjection {
        require(accessToken.isNotBlank()) { "Access token is required." }
        val json = parseJson(request("GET", "/v1/auth/session", null, accessToken, setOf(200)).body, "session response")
        val deviceId = optionalString(json, "device_id")
        if (deviceId != null) requireUuid(deviceId, "device_id")
        val active = json.optBoolean("active", false)
        if (!active) throw GhifProtocolException("Ghif returned an inactive session from the active-session endpoint.")
        val sessionId = requiredString(json, "session_id")
        requireUuid(sessionId, "session_id")
        return GhifSessionProjection(sessionId, deviceId, requiredString(json, "expires_at"), active)
    }

    override fun logout(accessToken: String) {
        require(accessToken.isNotBlank()) { "Access token is required." }
        request("POST", "/v1/auth/logout", null, accessToken, setOf(204))
    }

    override fun registerDevice(accessToken: String, device: GhifDeviceInput): GhifDevice {
        require(accessToken.isNotBlank()) { "Access token is required." }
        validateDeviceInput(device)
        val body = JSONObject().putDevice(device)
        val json = parseJson(request("POST", "/v1/devices", body, accessToken, setOf(200)).body, "device response")
        return parseDevice(json)
    }

    override fun listDevices(accessToken: String): List<GhifDevice> {
        require(accessToken.isNotBlank()) { "Access token is required." }
        val json = parseJson(request("GET", "/v1/devices", null, accessToken, setOf(200)).body, "device list response")
        val array = json.optJSONArray("devices") ?: throw GhifProtocolException("Ghif device list response omitted devices.")
        return (0 until array.length()).map { index -> parseDevice(array.getJSONObject(index)) }
    }

    override fun revokeDevice(accessToken: String, deviceId: String) {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(deviceId, "device_id")
        request("DELETE", "/v1/devices/" + deviceId, null, accessToken, setOf(204))
    }


    override fun ingestTelemetry(
        accessToken: String,
        events: List<GhifTelemetryEvent>,
    ): GhifTelemetryBatchReceipt {
        require(accessToken.isNotBlank()) { "Access token is required." }
        require(events.isNotEmpty() && events.size <= MAX_TELEMETRY_EVENTS) {
            "Telemetry batches must contain 1–50 events."
        }
        val body = JSONObject()
            .put("schema_version", 1)
            .put("events", JSONArray().apply { events.forEach { put(it.toJson()) } })
        if (body.toString().toByteArray(StandardCharsets.UTF_8).size > MAX_REQUEST_BYTES) {
            throw IllegalArgumentException("Ghif telemetry batch exceeded 64 KiB.")
        }
        val json = parseJson(
            request("POST", "/v1/telemetry/events", body, accessToken, setOf(200)).body,
            "telemetry receipt",
        )
        val accepted = json.optInt("accepted_count", -1)
        val duplicates = json.optInt("duplicate_count", -1)
        val items = json.optJSONArray("events")
            ?: throw GhifProtocolException("Ghif telemetry receipt omitted events.")
        if (accepted < 0 || duplicates < 0 || items.length() != events.size) {
            throw GhifProtocolException("Ghif telemetry receipt counts are invalid.")
        }
        val dispositions = (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val eventId = requiredString(item, "event_id")
            try {
                if (UUID.fromString(eventId).toString() != eventId.lowercase(Locale.ROOT)) {
                    throw IllegalArgumentException()
                }
            } catch (_: IllegalArgumentException) {
                throw GhifProtocolException("Ghif telemetry receipt contains an invalid event ID.")
            }
            val disposition = requiredString(item, "disposition")
            if (disposition !in setOf("accepted", "duplicate")) {
                throw GhifProtocolException("Ghif telemetry receipt contains an invalid disposition.")
            }
            GhifTelemetryEventDisposition(eventId, disposition)
        }
        if (
            accepted != dispositions.count { it.disposition == "accepted" } ||
            duplicates != dispositions.count { it.disposition == "duplicate" } ||
            dispositions.map { it.eventId }.toSet() != events.map { it.eventId }.toSet()
        ) {
            throw GhifProtocolException("Ghif telemetry receipt does not match the submitted batch.")
        }
        return GhifTelemetryBatchReceipt(accepted, duplicates, dispositions)
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject?,
        accessToken: String?,
        acceptedStatuses: Set<Int>,
    ): HttpResponse {
        val url = URI(baseUri.toString().trimEnd('/') + path).toURL()
        val connection = connectionFactory.open(url)
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.requestMethod = method
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            if (accessToken != null) connection.setRequestProperty("Authorization", "Bearer " + accessToken)
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { readBounded(it, MAX_RESPONSE_BYTES) } ?: ByteArray(0)
            val text = String(bytes, StandardCharsets.UTF_8)
            if (status !in acceptedStatuses) {
                val rawCode = runCatching { JSONObject(text).optString("error", "http_error") }
                    .getOrDefault("http_error")
                    .lowercase(Locale.ROOT)
                val errorCode = rawCode.takeIf { it.matches(Regex("^[a-z0-9_]{1,64}$")) } ?: "http_error"
                val retryAfter = connection.getHeaderField("Retry-After")?.toIntOrNull()
                throw GhifApiException(status, errorCode, retryAfter)
            }
            return HttpResponse(status, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun parseTokens(body: String): GhifTokens {
        val json = parseJson(body, "token response")
        val tokenType = requiredString(json, "token_type")
        if (tokenType != "Bearer") throw GhifProtocolException("Ghif returned an unsupported token type.")
        val access = requiredString(json, "access_token")
        val refresh = requiredString(json, "refresh_token")
        if (refresh.length < 32) throw GhifProtocolException("Ghif returned an invalid refresh token.")
        return GhifTokens(access, refresh, tokenType, requiredString(json, "expires_at"))
    }

    private fun parseDevice(json: JSONObject): GhifDevice {
        val id = requiredString(json, "id")
        requireUuid(id, "device.id")
        return GhifDevice(
            id,
            requiredString(json, "client_device_id"),
            requiredString(json, "display_name"),
            requiredString(json, "platform"),
            requiredString(json, "created_at"),
            requiredString(json, "last_seen_at"),
            optionalString(json, "revoked_at"),
        )
    }

    private fun validateDeviceInput(device: GhifDeviceInput) {
        require(device.clientDeviceId.isNotBlank() && device.clientDeviceId.length <= 128) {
            "Client installation ID must contain 1–128 characters."
        }
        require(device.displayName.length <= 128) { "Device display name is too long." }
        require(device.platform in setOf("", "android", "ios", "web", "desktop", "other")) {
            "Device platform is not supported by the Ghif contract."
        }
    }

    private fun JSONObject.putDevice(device: GhifDeviceInput): JSONObject {
        validateDeviceInput(device)
        put("client_device_id", device.clientDeviceId)
        if (device.displayName.isNotBlank()) put("display_name", device.displayName)
        if (device.platform.isNotBlank()) put("platform", device.platform)
        return this
    }

    private fun validateBaseUrl(value: String): URI {
        val parsed = runCatching { URI(value.trim()) }.getOrElse {
            throw IllegalArgumentException("Ghif API base URL is invalid.")
        }
        require(parsed.scheme.equals("https", ignoreCase = true)) { "Ghif API requires HTTPS." }
        require(!parsed.host.isNullOrBlank() && parsed.userInfo == null && parsed.query == null && parsed.fragment == null) {
            "Ghif API base URL must not contain credentials, query or fragment."
        }
        return parsed
    }

    private fun parseJson(body: String, label: String): JSONObject = try {
        JSONObject(body)
    } catch (_: Exception) {
        throw GhifProtocolException("Ghif returned an invalid " + label + ".")
    }

    private fun requiredString(json: JSONObject, key: String): String {
        val value = optionalString(json, key)
        if (value.isNullOrBlank()) throw GhifProtocolException("Ghif response omitted " + key + ".")
        return value
    }

    private fun optionalString(json: JSONObject, key: String): String? {
        val value = json.opt(key)
        return if (value == null || value === JSONObject.NULL) null else value as? String
    }

    private fun requireUuid(value: String, label: String) {
        val canonical = try {
            UUID.fromString(value).toString()
        } catch (_: IllegalArgumentException) {
            throw IllegalArgumentException(label + " must be a UUID.")
        }
        require(canonical.equals(value, ignoreCase = true)) { label + " must be a canonical UUID." }
    }

    private fun readBounded(input: java.io.InputStream, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (output.size() + count > limit) throw IOException("Ghif response exceeded the size limit.")
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private data class HttpResponse(val status: Int, val body: String)

    private companion object {
        const val CONNECT_TIMEOUT_MS = 10_000
        const val READ_TIMEOUT_MS = 15_000
        const val MAX_RESPONSE_BYTES = 64 * 1024
        const val MAX_REQUEST_BYTES = 64 * 1024
        const val MAX_TELEMETRY_EVENTS = 50
    }
}
