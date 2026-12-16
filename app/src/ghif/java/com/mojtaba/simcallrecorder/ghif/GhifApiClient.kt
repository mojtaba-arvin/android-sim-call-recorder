package com.mojtaba.simcallrecorder.ghif

import com.mojtaba.simcallrecorder.BuildConfig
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

internal data class GhifPushTokenRegistration(
    val registrationId: String,
    val provider: String,
    val platform: String,
    val state: String,
    val createdAt: String,
    val updatedAt: String,
)



internal data class GhifUploadSession(
    val id: String,
    val recordingId: String,
    val status: String,
    val contentType: String,
    val expectedSize: Long,
    val expectedSha256: String,
    val partSize: Int,
    val expectedParts: Int,
    val expiresAt: String,
    val createdAt: String,
)

internal data class GhifUploadPartReceipt(
    val partNumber: Int,
    val size: Long,
    val sha256: String,
    val status: String,
)

internal data class GhifUploadSessionWithParts(
    val session: GhifUploadSession,
    val parts: List<GhifUploadPartReceipt>,
)

internal data class GhifRecording(
    val id: String,
    val status: String,
    val contentType: String,
    val size: Long,
    val sha256: String?,
    val durationMs: Long?,
    val createdAt: String,
    val uploadedAt: String?,
)

internal data class GhifRecordingProcessingStatus(
    val recordingId: String,
    val state: String,
    val updatedAt: String?,
)

internal data class GhifTranscriptSpeaker(val label: String, val confidence: Double?)
internal data class GhifTranscriptWord(val startMs: Long, val endMs: Long, val text: String, val confidence: Double?)
internal data class GhifTranscriptSegment(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val confidence: Double?,
    val speakerLabel: String?,
    val words: List<GhifTranscriptWord>,
)
internal data class GhifTranscriptResult(
    val language: String,
    val text: String,
    val speakers: List<GhifTranscriptSpeaker>,
    val segments: List<GhifTranscriptSegment>,
    val totalSegments: Int,
)
internal data class GhifRecordingProcessingResult(
    val recordingId: String,
    val state: String,
    val errorCode: String?,
    val sha256: String?,
    val result: GhifTranscriptResult?,
)

internal interface GhifPushTokenApi {
    fun registerPushToken(accessToken: String, provider: String, platform: String, token: String): GhifPushTokenRegistration
    fun listPushTokenRegistrations(accessToken: String): List<GhifPushTokenRegistration>
    fun revokePushToken(accessToken: String, provider: String)
}

internal interface GhifRecordingApi {
    fun createRecordingUpload(
        accessToken: String,
        contentType: String,
        expectedSize: Long,
        expectedSha256: String,
        durationMs: Long,
        idempotencyKey: String,
    ): GhifUploadSession

    fun getRecordingUpload(accessToken: String, sessionId: String): GhifUploadSessionWithParts
    fun uploadRecordingPart(
        accessToken: String,
        sessionId: String,
        partNumber: Int,
        bytes: ByteArray,
        sha256: String,
    ): GhifUploadPartReceipt

    fun finalizeRecordingUpload(accessToken: String, sessionId: String): GhifRecording
    fun getRecordingProcessingStatus(accessToken: String, recordingId: String): GhifRecordingProcessingStatus
    fun getRecordingProcessingResult(accessToken: String, recordingId: String): GhifRecordingProcessingResult
    fun cancelRecordingUpload(accessToken: String, sessionId: String)
}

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
) : GhifApi, GhifTelemetryApi, GhifRecordingApi, GhifPushTokenApi {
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


    override fun registerPushToken(
        accessToken: String,
        provider: String,
        platform: String,
        token: String,
    ): GhifPushTokenRegistration {
        require(accessToken.isNotBlank()) { "Access token is required." }
        validatePushToken(provider, platform, token)
        val body = JSONObject()
            .put("provider", provider)
            .put("platform", platform)
            .put("token", token)
        val json = parseJson(
            request("POST", "/v1/push-tokens", body, accessToken, setOf(200)).body,
            "push token registration response",
        )
        return parsePushTokenRegistration(json, setOf("registered"))
    }

    override fun listPushTokenRegistrations(accessToken: String): List<GhifPushTokenRegistration> {
        require(accessToken.isNotBlank()) { "Access token is required." }
        val json = parseJson(
            request("GET", "/v1/push-tokens", null, accessToken, setOf(200)).body,
            "push token registration list",
        )
        val registrations = json.optJSONArray("registrations")
            ?: throw GhifProtocolException("Ghif push token list omitted registrations.")
        return (0 until registrations.length()).map { index ->
            parsePushTokenRegistration(registrations.getJSONObject(index), setOf("registered", "revoked"))
        }
    }

    override fun revokePushToken(accessToken: String, provider: String) {
        require(accessToken.isNotBlank()) { "Access token is required." }
        require(provider in setOf("apns", "fcm")) { "Push provider is not supported." }
        request("DELETE", "/v1/push-tokens/" + provider, null, accessToken, setOf(204))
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


    override fun createRecordingUpload(
        accessToken: String,
        contentType: String,
        expectedSize: Long,
        expectedSha256: String,
        durationMs: Long,
        idempotencyKey: String,
    ): GhifUploadSession {
        require(accessToken.isNotBlank()) { "Access token is required." }
        require(contentType == "audio/wav") { "The current Ghif processing route accepts WAV audio only." }
        require(expectedSize in 16L..536_870_912L) { "Recording size is outside the supported range." }
        requireSha256(expectedSha256)
        require(durationMs in 1L..14_400_000L) { "Recording duration is outside the supported range." }
        require(idempotencyKey.matches(Regex("^[A-Za-z0-9._:-]{8,128}$"))) {
            "Idempotency key must contain 8–128 safe characters."
        }
        val body = JSONObject()
            .put("content_type", contentType)
            .put("expected_size", expectedSize)
            .put("expected_sha256", expectedSha256)
            .put("duration_ms", durationMs)
        val response = request(
            "POST",
            "/v1/recordings/uploads",
            body,
            accessToken,
            setOf(201),
            mapOf("Idempotency-Key" to idempotencyKey),
        )
        return parseUploadSession(parseJson(response.body, "recording upload session"))
    }

    override fun getRecordingUpload(accessToken: String, sessionId: String): GhifUploadSessionWithParts {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(sessionId, "session_id")
        val response = request(
            "GET",
            "/v1/recordings/uploads/" + sessionId,
            null,
            accessToken,
            setOf(200),
        )
        val json = parseJson(response.body, "recording upload session")
        val session = parseUploadSession(json.optJSONObject("session")
            ?: throw GhifProtocolException("Ghif upload response omitted session."))
        val array = json.optJSONArray("parts")
            ?: throw GhifProtocolException("Ghif upload response omitted parts.")
        val parts = (0 until array.length()).map { parseUploadPartReceipt(array.getJSONObject(it)) }
        if (parts.map { it.partNumber }.toSet().size != parts.size) {
            throw GhifProtocolException("Ghif upload response contains duplicate part numbers.")
        }
        return GhifUploadSessionWithParts(session, parts)
    }

    override fun uploadRecordingPart(
        accessToken: String,
        sessionId: String,
        partNumber: Int,
        bytes: ByteArray,
        sha256: String,
    ): GhifUploadPartReceipt {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(sessionId, "session_id")
        require(partNumber >= 1) { "Part number must be positive." }
        require(bytes.isNotEmpty() && bytes.size <= MAX_UPLOAD_PART_BYTES) { "Recording part size is outside the supported range." }
        requireSha256(sha256)
        val response = requestBinary(
            "PUT",
            "/v1/recordings/uploads/" + sessionId + "/parts/" + partNumber,
            bytes,
            accessToken,
            mapOf("X-Part-SHA256" to sha256),
            setOf(200),
        )
        val receipt = parseUploadPartReceipt(parseJson(response.body, "recording part receipt"))
        if (receipt.partNumber != partNumber || receipt.size != bytes.size.toLong() || receipt.sha256 != sha256) {
            throw GhifProtocolException("Ghif recording part receipt does not match the submitted bytes.")
        }
        return receipt
    }

    override fun finalizeRecordingUpload(accessToken: String, sessionId: String): GhifRecording {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(sessionId, "session_id")
        val response = request(
            "POST",
            "/v1/recordings/uploads/" + sessionId + "/finalize",
            null,
            accessToken,
            setOf(200, 202),
        )
        return parseRecording(parseJson(response.body, "finalized recording"))
    }

    override fun getRecordingProcessingStatus(
        accessToken: String,
        recordingId: String,
    ): GhifRecordingProcessingStatus {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(recordingId, "recording_id")
        val response = request(
            "GET",
            "/v1/recordings/" + recordingId + "/processing",
            null,
            accessToken,
            setOf(200),
        )
        val json = parseJson(response.body, "recording processing status")
        val returnedId = requiredString(json, "recording_id")
        requireUuid(returnedId, "recording_id")
        if (returnedId != recordingId) throw GhifProtocolException("Ghif returned a different recording ID.")
        val state = requiredString(json, "state")
        if (state !in PROCESSING_STATES) throw GhifProtocolException("Ghif returned an unsupported processing state.")
        return GhifRecordingProcessingStatus(returnedId, state, optionalString(json, "updated_at"))
    }

    override fun getRecordingProcessingResult(
        accessToken: String,
        recordingId: String,
    ): GhifRecordingProcessingResult {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(recordingId, "recording_id")
        val response = request(
            "GET",
            "/v1/recordings/" + recordingId + "/processing/result",
            null,
            accessToken,
            setOf(200, 202),
            maxResponseBytes = MAX_TRANSCRIPT_RESPONSE_BYTES,
        )
        return parseProcessingResult(parseJson(response.body, "recording processing result"), recordingId)
    }

    override fun cancelRecordingUpload(accessToken: String, sessionId: String) {
        require(accessToken.isNotBlank()) { "Access token is required." }
        requireUuid(sessionId, "session_id")
        request("DELETE", "/v1/recordings/uploads/" + sessionId, null, accessToken, setOf(204))
    }

    private fun parseUploadSession(json: JSONObject): GhifUploadSession {
        val id = requiredString(json, "id")
        val recordingId = requiredString(json, "recording_id")
        requireUuid(id, "upload_session.id")
        requireUuid(recordingId, "upload_session.recording_id")
        val status = requiredString(json, "status")
        if (status !in UPLOAD_STATES) throw GhifProtocolException("Ghif returned an unsupported upload state.")
        val expectedSize = json.optLong("expected_size", -1)
        val partSize = json.optInt("part_size", -1)
        val expectedParts = json.optInt("expected_parts", -1)
        if (expectedSize < 16 || partSize < 16 || expectedParts < 1) {
            throw GhifProtocolException("Ghif returned invalid upload sizing metadata.")
        }
        val sha256 = requiredString(json, "expected_sha256")
        requireSha256(sha256)
        return GhifUploadSession(
            id,
            recordingId,
            status,
            requiredString(json, "content_type"),
            expectedSize,
            sha256,
            partSize,
            expectedParts,
            requiredString(json, "expires_at"),
            requiredString(json, "created_at"),
        )
    }

    private fun parseUploadPartReceipt(json: JSONObject): GhifUploadPartReceipt {
        val partNumber = json.optInt("part_number", -1)
        val size = json.optLong("size", -1)
        val sha256 = requiredString(json, "sha256")
        requireSha256(sha256)
        val status = requiredString(json, "status")
        if (partNumber < 1 || size < 1 || status != "stored") {
            throw GhifProtocolException("Ghif returned an invalid upload part receipt.")
        }
        return GhifUploadPartReceipt(partNumber, size, sha256, status)
    }

    private fun parseRecording(json: JSONObject): GhifRecording {
        val id = requiredString(json, "id")
        requireUuid(id, "recording.id")
        val size = json.optLong("size", -1)
        if (size < 0) throw GhifProtocolException("Ghif returned an invalid recording size.")
        val sha256 = optionalString(json, "sha256")
        if (sha256 != null) requireSha256(sha256)
        val duration = if (json.has("duration_ms") && !json.isNull("duration_ms")) json.optLong("duration_ms", -1) else null
        if (duration != null && duration < 0) throw GhifProtocolException("Ghif returned an invalid recording duration.")
        return GhifRecording(
            id,
            requiredString(json, "status"),
            requiredString(json, "content_type"),
            size,
            sha256,
            duration,
            requiredString(json, "created_at"),
            optionalString(json, "uploaded_at"),
        )
    }

    private fun parseProcessingResult(json: JSONObject, expectedRecordingId: String): GhifRecordingProcessingResult {
        val id = requiredString(json, "recording_id")
        requireUuid(id, "recording_id")
        if (id != expectedRecordingId) throw GhifProtocolException("Ghif returned a different recording ID.")
        val state = requiredString(json, "state")
        if (state !in PROCESSING_STATES) throw GhifProtocolException("Ghif returned an unsupported processing state.")
        val sha256 = optionalString(json, "sha256")
        if (sha256 != null) requireSha256(sha256)
        val transcript = json.optJSONObject("result")
        if (state == "completed" && transcript == null) {
            throw GhifProtocolException("Ghif completed result omitted transcript content.")
        }
        return GhifRecordingProcessingResult(
            id,
            state,
            optionalString(json, "error_code"),
            sha256,
            transcript?.let(::parseTranscriptResult),
        )
    }

    private fun parseTranscriptResult(json: JSONObject): GhifTranscriptResult {
        val speakersJson = json.optJSONArray("speakers")
            ?: throw GhifProtocolException("Ghif transcript omitted speakers.")
        val segmentsJson = json.optJSONArray("segments")
            ?: throw GhifProtocolException("Ghif transcript omitted segments.")
        val speakers = (0 until speakersJson.length()).map { index ->
            val item = speakersJson.getJSONObject(index)
            GhifTranscriptSpeaker(requiredString(item, "label"), optionalDouble(item, "confidence"))
        }
        val segments = (0 until segmentsJson.length()).map { index ->
            val item = segmentsJson.getJSONObject(index)
            val wordsJson = item.optJSONArray("words")
                ?: throw GhifProtocolException("Ghif transcript segment omitted words.")
            val words = (0 until wordsJson.length()).map { wordIndex ->
                val word = wordsJson.getJSONObject(wordIndex)
                val start = word.optLong("start_ms", -1)
                val end = word.optLong("end_ms", -1)
                if (start < 0 || end <= start) throw GhifProtocolException("Ghif transcript word timing is invalid.")
                GhifTranscriptWord(start, end, requiredString(word, "text"), optionalDouble(word, "confidence"))
            }
            val start = item.optLong("start_ms", -1)
            val end = item.optLong("end_ms", -1)
            if (start < 0 || end <= start) throw GhifProtocolException("Ghif transcript segment timing is invalid.")
            GhifTranscriptSegment(
                start,
                end,
                requiredString(item, "text"),
                optionalDouble(item, "confidence"),
                optionalString(item, "speaker_label"),
                words,
            )
        }
        val totalSegments = json.optInt("total_segments", -1)
        if (totalSegments != segments.size) throw GhifProtocolException("Ghif transcript segment count is invalid.")
        return GhifTranscriptResult(
            requiredString(json, "language"),
            requiredString(json, "text"),
            speakers,
            segments,
            totalSegments,
        )
    }

    private fun optionalDouble(json: JSONObject, key: String): Double? {
        if (!json.has(key) || json.isNull(key)) return null
        val value = json.optDouble(key, Double.NaN)
        if (value.isNaN() || value !in 0.0..1.0) {
            throw GhifProtocolException("Ghif returned an invalid " + key + ".")
        }
        return value
    }

    private fun requireSha256(value: String) {
        require(value.matches(Regex("^[a-f0-9]{64}$"))) { "SHA-256 must be lowercase hexadecimal." }
    }

    private fun request(
        method: String,
        path: String,
        body: JSONObject?,
        accessToken: String?,
        acceptedStatuses: Set<Int>,
        headers: Map<String, String> = emptyMap(),
        maxResponseBytes: Int = MAX_RESPONSE_BYTES,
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
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(StandardCharsets.UTF_8)) }
            }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { readBounded(it, maxResponseBytes) } ?: ByteArray(0)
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


    private fun requestBinary(
        method: String,
        path: String,
        bytes: ByteArray,
        accessToken: String,
        headers: Map<String, String>,
        acceptedStatuses: Set<Int>,
    ): HttpResponse {
        val url = URI(baseUri.toString().trimEnd('/') + path).toURL()
        val connection = connectionFactory.open(url)
        try {
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = UPLOAD_READ_TIMEOUT_MS
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.requestMethod = method
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(bytes.size)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("Authorization", "Bearer " + accessToken)
            headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
            connection.outputStream.use { it.write(bytes) }

            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { readBounded(it, MAX_RESPONSE_BYTES) } ?: ByteArray(0)
            val text = String(body, StandardCharsets.UTF_8)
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

    private fun parsePushTokenRegistration(
        json: JSONObject,
        acceptedStates: Set<String>,
    ): GhifPushTokenRegistration {
        val registrationId = requiredString(json, "registration_id")
        requireUuid(registrationId, "registration_id")
        val provider = requiredString(json, "provider")
        val platform = requiredString(json, "platform")
        val state = requiredString(json, "state")
        if (provider !in setOf("apns", "fcm") ||
            platform !in setOf("android", "ios") ||
            (provider == "apns" && platform != "ios") ||
            state !in acceptedStates
        ) {
            throw GhifProtocolException("Ghif returned an invalid push token registration.")
        }
        return GhifPushTokenRegistration(
            registrationId,
            provider,
            platform,
            state,
            requiredString(json, "created_at"),
            requiredString(json, "updated_at"),
        )
    }

    private fun validatePushToken(provider: String, platform: String, token: String) {
        require(
            (provider == "apns" && platform == "ios") ||
                (provider == "fcm" && platform in setOf("android", "ios")),
        ) { "Push provider and platform are incompatible." }
        require(token.length in 16..4096 && token.none(Char::isWhitespace) && token.none(Char::isISOControl)) {
            "Push token format is invalid."
        }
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
        val scheme = parsed.scheme?.lowercase(Locale.ROOT)
        val host = parsed.host?.lowercase(Locale.ROOT)
        val localDebugHost = host in setOf("localhost", "127.0.0.1", "10.0.2.2")
        val secureTransport = scheme == "https" || (BuildConfig.DEBUG && scheme == "http" && localDebugHost)
        require(secureTransport) { "Ghif API requires HTTPS except for emulator loopback in debug builds." }
        require(!host.isNullOrBlank() && parsed.userInfo == null && parsed.query == null && parsed.fragment == null) {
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
        const val MAX_TRANSCRIPT_RESPONSE_BYTES = 4 * 1024 * 1024
        const val UPLOAD_READ_TIMEOUT_MS = 60_000
        const val MAX_UPLOAD_PART_BYTES = 16 * 1024 * 1024
        val UPLOAD_STATES = setOf("created", "open", "uploading", "finalizing", "completed", "cancelled", "expired", "failed")
        val PROCESSING_STATES = setOf("not_enqueued", "pending", "completed", "failed", "cancelled")
    }
}
