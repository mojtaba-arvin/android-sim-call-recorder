package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.min
import kotlin.math.pow
import kotlin.random.Random

internal data class GhifTelemetryEventDisposition(
    val eventId: String,
    val disposition: String,
)

internal data class GhifTelemetryBatchReceipt(
    val acceptedCount: Int,
    val duplicateCount: Int,
    val events: List<GhifTelemetryEventDisposition>,
)

internal interface GhifTelemetryApi {
    fun ingestTelemetry(accessToken: String, events: List<GhifTelemetryEvent>): GhifTelemetryBatchReceipt
}

/**
 * This internal event type deliberately exposes no arbitrary property map. Every payload is
 * constructed from the finite Ghif stable v1 taxonomy and is validated again when read from disk.
 */
internal data class GhifTelemetryEvent(
    val eventId: String,
    val sequence: Long,
    val eventType: String,
    val occurredAt: String,
    val appVersion: String,
    val properties: JSONObject,
    val operationId: String?,
    val queuedAtMs: Long,
) {
    fun toJson(): JSONObject {
        validate()
        return JSONObject()
            .put("event_id", eventId)
            .put("sequence", sequence)
            .put("event_type", eventType)
            .put("occurred_at", occurredAt)
            .put("app_version", appVersion)
            .put("platform", "android")
            .put("properties", JSONObject(properties.toString()))
            .apply { if (operationId != null) put("operation_id", operationId) }
    }

    fun toStoredJson(): JSONObject = toJson().put("queued_at_ms", queuedAtMs)

    fun validate() {
        requireCanonicalUuid(eventId, "event_id")
        require(sequence in 1..MAX_SEQUENCE) { "Telemetry sequence is outside the contract range." }
        require(appVersion.matches(APP_VERSION_PATTERN)) { "Telemetry app version is invalid." }
        require(occurredAt.matches(DATE_TIME_PATTERN)) { "Telemetry timestamp must be UTC RFC3339." }
        val keys = properties.keys().asSequence().toSet()
        when (eventType) {
            "app_opened" -> {
                require(keys == setOf("launch_source"))
                require(properties.getString("launch_source") in setOf("launcher", "notification", "deep_link", "other"))
                require(operationId == null)
            }
            "recording_started" -> {
                require(keys == setOf("capture_mode"))
                require(properties.getString("capture_mode") in setOf("manual", "scheduled", "other"))
                requireCanonicalUuid(operationId.orEmpty(), "operation_id")
            }
            "recording_saved" -> {
                require(keys == setOf("duration_bucket"))
                require(properties.getString("duration_bucket") in setOf("lt_1m", "1_5m", "5_15m", "15_30m", "30_60m", "gt_60m"))
                requireCanonicalUuid(operationId.orEmpty(), "operation_id")
            }
            "recording_failed" -> {
                require(keys == setOf("failure_class"))
                require(properties.getString("failure_class") in setOf("permission_denied", "storage_unavailable", "capture_unavailable", "user_cancelled", "unknown"))
                requireCanonicalUuid(operationId.orEmpty(), "operation_id")
            }
            "push_permission_changed" -> {
                require(keys == setOf("permission_state"))
                require(properties.getString("permission_state") in setOf("granted", "denied", "provisional", "not_determined"))
                require(operationId == null)
            }
            else -> throw IllegalArgumentException("Telemetry event type is not in the Ghif allowlist.")
        }
    }

    companion object {
        const val MAX_SEQUENCE = 9_007_199_254_740_991L
        private val APP_VERSION_PATTERN = Regex("^[0-9]+\\.[0-9]+\\.[0-9]+([+-][A-Za-z0-9.-]+)?$")
        private val DATE_TIME_PATTERN = Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d{1,9})?Z$")

        fun fromStoredJson(json: JSONObject): GhifTelemetryEvent {
            val event = GhifTelemetryEvent(
                eventId = json.getString("event_id"),
                sequence = json.getLong("sequence"),
                eventType = json.getString("event_type"),
                occurredAt = json.getString("occurred_at"),
                appVersion = json.getString("app_version"),
                properties = JSONObject(json.getJSONObject("properties").toString()),
                operationId = json.optString("operation_id").takeIf { it.isNotBlank() },
                queuedAtMs = json.getLong("queued_at_ms"),
            )
            event.validate()
            return event
        }

        private fun requireCanonicalUuid(value: String, label: String) {
            val canonical = try {
                UUID.fromString(value).toString()
            } catch (_: IllegalArgumentException) {
                throw IllegalArgumentException("$label must be a UUID.")
            }
            require(canonical == value.lowercase(Locale.ROOT)) { "$label must be a canonical UUID." }
        }
    }
}

internal data class GhifTelemetryRetryState(val attempt: Int, val retryAtMs: Long)

internal class GhifTelemetryQueue(
    context: Context,
    private val preferences: SharedPreferences = context.applicationContext
        .getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
) {
    private val lock = Any()

    fun enqueue(
        sessionId: String,
        nowMs: Long,
        create: (sequence: Long) -> GhifTelemetryEvent,
    ): GhifTelemetryEvent = synchronized(lock) {
        require(sessionId.isNotBlank()) { "An authenticated session is required for telemetry." }
        val binding = bindingForSession(sessionId)
        var state = readState()
        if (state.sessionBinding != null && state.sessionBinding != binding) {
            state = state.copy(
                sessionBinding = binding,
                events = emptyList(),
                dropCount = state.dropCount + state.events.size,
                retryAttempt = 0,
                retryAtMs = 0,
            )
        } else if (state.sessionBinding == null) {
            state = state.copy(sessionBinding = binding)
        }
        state = pruneExpired(state, nowMs)
        if (state.nextSequence > GhifTelemetryEvent.MAX_SEQUENCE) {
            throw IllegalStateException("Ghif telemetry installation sequence is exhausted.")
        }
        val event = create(state.nextSequence)
        event.validate()
        var events = state.events + event
        var drops = state.dropCount
        while (events.size > MAX_EVENTS || encodedStoredEventsSize(events) > MAX_QUEUE_BYTES) {
            events = events.drop(1)
            drops += 1
        }
        saveState(state.copy(
            events = events,
            nextSequence = state.nextSequence + 1,
            dropCount = drops,
            retryAttempt = 0,
            retryAtMs = 0,
        ))
        event
    }

    fun pendingSessionBinding(): String? = synchronized(lock) { readState().sessionBinding }

    fun pendingSnapshot(nowMs: Long): Pair<String?, Int> = synchronized(lock) {
        val state = pruneExpired(readState(), nowMs)
        saveState(state)
        state.sessionBinding to state.events.size
    }

    fun batch(sessionId: String, nowMs: Long): List<GhifTelemetryEvent> = synchronized(lock) {
        val state = pruneExpired(readState(), nowMs)
        saveState(state)
        if (state.sessionBinding != bindingForSession(sessionId)) return@synchronized emptyList()
        val selected = mutableListOf<GhifTelemetryEvent>()
        for (event in state.events) {
            if (selected.size == MAX_BATCH_EVENTS) break
            val candidate = selected + event
            if (encodedBatchSize(candidate) > MAX_BATCH_BYTES) break
            selected += event
        }
        selected
    }

    fun acknowledge(sessionId: String, eventIds: Set<String>) = synchronized(lock) {
        val state = readState()
        if (state.sessionBinding != bindingForSession(sessionId)) return@synchronized
        saveState(state.copy(events = state.events.filterNot { it.eventId in eventIds }))
    }

    fun retryState(): GhifTelemetryRetryState = synchronized(lock) {
        val state = readState()
        GhifTelemetryRetryState(state.retryAttempt, state.retryAtMs)
    }

    fun scheduleRetryForBinding(binding: String?, nowMs: Long, delayMs: Long) = synchronized(lock) {
        if (binding.isNullOrBlank()) return@synchronized
        val state = readState()
        if (state.sessionBinding != binding) return@synchronized
        saveState(state.copy(retryAttempt = state.retryAttempt + 1, retryAtMs = nowMs + delayMs.coerceIn(0, MAX_RETRY_DELAY_MS)))
    }

    fun clearRetry(sessionId: String) = synchronized(lock) {
        val state = readState()
        if (state.sessionBinding == bindingForSession(sessionId)) saveState(state.copy(retryAttempt = 0, retryAtMs = 0))
    }

    fun discardPending() = synchronized(lock) {
        val state = readState()
        saveState(state.copy(
            sessionBinding = null,
            events = emptyList(),
            dropCount = state.dropCount + state.events.size,
            retryAttempt = 0,
            retryAtMs = 0,
        ))
    }

    fun discardPendingIfBinding(binding: String): Boolean = synchronized(lock) {
        val state = readState()
        if (state.sessionBinding != binding) return@synchronized false
        saveState(state.copy(
            sessionBinding = null,
            events = emptyList(),
            dropCount = state.dropCount + state.events.size,
            retryAttempt = 0,
            retryAtMs = 0,
        ))
        true
    }

    fun pendingCount(): Int = synchronized(lock) { readState().events.size }
    fun dropCount(): Long = synchronized(lock) { readState().dropCount }

    fun bindingForSession(sessionId: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(sessionId.toByteArray(StandardCharsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun pruneExpired(state: State, nowMs: Long): State {
        val retained = state.events.filter { nowMs >= it.queuedAtMs && nowMs - it.queuedAtMs <= MAX_EVENT_AGE_MS }
        return state.copy(events = retained, dropCount = state.dropCount + state.events.size - retained.size)
    }

    private fun encodedStoredEventsSize(events: List<GhifTelemetryEvent>): Int =
        JSONArray().apply { events.forEach { put(it.toStoredJson()) } }.toString().toByteArray(StandardCharsets.UTF_8).size

    private fun encodedBatchSize(events: List<GhifTelemetryEvent>): Int =
        JSONObject().put("schema_version", 1)
            .put("events", JSONArray().apply { events.forEach { put(it.toJson()) } })
            .toString().toByteArray(StandardCharsets.UTF_8).size

    private fun readState(): State {
        val raw = preferences.getString(STATE_KEY, null) ?: return State()
        return try {
            val json = JSONObject(raw)
            val array = json.optJSONArray("events") ?: JSONArray()
            val events = (0 until array.length()).map { GhifTelemetryEvent.fromStoredJson(array.getJSONObject(it)) }
            State(
                sessionBinding = json.optString("session_binding").takeIf { it.isNotBlank() },
                nextSequence = json.optLong("next_sequence", 1).coerceAtLeast(1),
                events = events,
                dropCount = json.optLong("drop_count", 0).coerceAtLeast(0),
                retryAttempt = json.optInt("retry_attempt", 0).coerceAtLeast(0),
                retryAtMs = json.optLong("retry_at_ms", 0).coerceAtLeast(0),
            )
        } catch (_: Exception) {
            preferences.edit().remove(STATE_KEY).apply()
            State()
        }
    }

    private fun saveState(state: State) {
        val json = JSONObject()
            .put("session_binding", state.sessionBinding)
            .put("next_sequence", state.nextSequence)
            .put("events", JSONArray().apply { state.events.forEach { put(it.toStoredJson()) } })
            .put("drop_count", state.dropCount)
            .put("retry_attempt", state.retryAttempt)
            .put("retry_at_ms", state.retryAtMs)
        preferences.edit().putString(STATE_KEY, json.toString()).apply()
    }

    private data class State(
        val sessionBinding: String? = null,
        val nextSequence: Long = 1,
        val events: List<GhifTelemetryEvent> = emptyList(),
        val dropCount: Long = 0,
        val retryAttempt: Int = 0,
        val retryAtMs: Long = 0,
    )

    private companion object {
        const val PREFERENCES_NAME = "ghif_telemetry_v1"
        const val STATE_KEY = "queue_state"
        const val MAX_EVENTS = 500
        const val MAX_QUEUE_BYTES = 1_048_576
        const val MAX_BATCH_EVENTS = 50
        const val MAX_BATCH_BYTES = 65_536
        const val MAX_EVENT_AGE_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_RETRY_DELAY_MS = 15L * 60 * 1000
    }
}

internal enum class GhifTelemetryFlushStatus {
    DISABLED,
    NO_SESSION,
    DEVICE_NOT_REGISTERED,
    ACCOUNT_CHANGED_DISCARDED,
    EMPTY,
    RETRY_DEFERRED,
    SENT,
    AUTH_REQUIRED,
    RETRY_SCHEDULED,
    PERMANENT_FAILURE,
}

internal data class GhifTelemetryFlushResult(
    val status: GhifTelemetryFlushStatus,
    val acceptedCount: Int = 0,
    val duplicateCount: Int = 0,
    val retryAtMs: Long = 0,
)

internal class GhifTelemetryRepository(
    private val sessionApi: GhifApi,
    private val telemetryApi: GhifTelemetryApi,
    private val tokenStore: GhifTokenStore,
    private val queue: GhifTelemetryQueue,
    private val enabled: Boolean = false,
    private val clock: () -> Long = System::currentTimeMillis,
    private val jitterFactor: () -> Double = { Random.nextDouble(0.5, 1.0) },
) {
    fun appOpened(sessionId: String, appVersion: String, launchSource: String): Boolean =
        enqueue(sessionId, appVersion, "app_opened", JSONObject().put("launch_source", launchSource), null)

    fun recordingStarted(sessionId: String, appVersion: String, captureMode: String): String? {
        if (!enabled) return null
        val operationId = UUID.randomUUID().toString()
        return operationId.takeIf {
            enqueue(sessionId, appVersion, "recording_started", JSONObject().put("capture_mode", captureMode), operationId)
        }
    }

    fun recordingSaved(sessionId: String, appVersion: String, durationBucket: String, operationId: String): Boolean =
        enqueue(sessionId, appVersion, "recording_saved", JSONObject().put("duration_bucket", durationBucket), operationId)

    fun recordingFailed(sessionId: String, appVersion: String, failureClass: String, operationId: String): Boolean =
        enqueue(sessionId, appVersion, "recording_failed", JSONObject().put("failure_class", failureClass), operationId)

    fun pushPermissionChanged(sessionId: String, appVersion: String, permissionState: String): Boolean =
        enqueue(sessionId, appVersion, "push_permission_changed", JSONObject().put("permission_state", permissionState), null)

    /** Call from an IO/background dispatcher; this method performs synchronous network I/O. */
    fun flush(): GhifTelemetryFlushResult {
        if (!enabled) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.DISABLED)
        val now = clock()
        val snapshot = queue.pendingSnapshot(now)
        val pendingBinding = snapshot.first
        if (pendingBinding == null || snapshot.second == 0) {
            return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.EMPTY)
        }
        val retry = queue.retryState()
        if (retry.retryAtMs > now) return GhifTelemetryFlushResult(
            GhifTelemetryFlushStatus.RETRY_DEFERRED,
            retryAtMs = retry.retryAtMs,
        )
        val tokens = tokenStore.read() ?: return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.NO_SESSION)
        val session = try {
            sessionApi.inspectSession(tokens.accessToken)
        } catch (failure: GhifApiException) {
            if (failure.statusCode == 401) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.AUTH_REQUIRED)
            return scheduleRetry(pendingBinding, failure.retryAfterSeconds)
        } catch (_: GhifProtocolException) {
            return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.AUTH_REQUIRED)
        } catch (_: IOException) {
            return scheduleRetry(pendingBinding, null)
        }
        if (!session.active) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.AUTH_REQUIRED)
        if (session.deviceId.isNullOrBlank()) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.DEVICE_NOT_REGISTERED)
        if (pendingBinding != queue.bindingForSession(session.sessionId)) {
            queue.discardPendingIfBinding(pendingBinding)
            return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.ACCOUNT_CHANGED_DISCARDED)
        }
        val batch = queue.batch(session.sessionId, now)
        if (batch.isEmpty()) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.EMPTY)
        return try {
            val receipt = telemetryApi.ingestTelemetry(tokens.accessToken, batch)
            val submittedIds = batch.map { it.eventId }.toSet()
            val receivedIds = receipt.events.map { it.eventId }.toSet()
            if (receivedIds != submittedIds || receipt.events.size != batch.size) {
                throw GhifProtocolException("Ghif telemetry receipt did not acknowledge the submitted event set.")
            }
            queue.acknowledge(session.sessionId, submittedIds)
            queue.clearRetry(session.sessionId)
            GhifTelemetryFlushResult(
                GhifTelemetryFlushStatus.SENT,
                acceptedCount = receipt.acceptedCount,
                duplicateCount = receipt.duplicateCount,
            )
        } catch (failure: GhifApiException) {
            if (failure.statusCode == 401) GhifTelemetryFlushResult(GhifTelemetryFlushStatus.AUTH_REQUIRED)
            else if (failure.statusCode == 429 || failure.statusCode == 503) scheduleRetry(queue.bindingForSession(session.sessionId), failure.retryAfterSeconds)
            else GhifTelemetryFlushResult(GhifTelemetryFlushStatus.PERMANENT_FAILURE)
        } catch (_: GhifProtocolException) {
            GhifTelemetryFlushResult(GhifTelemetryFlushStatus.PERMANENT_FAILURE)
        } catch (_: IOException) {
            scheduleRetry(queue.bindingForSession(session.sessionId), null)
        }
    }

    /** Call off the main/capture thread. Logout flushes best-effort, then discards only the original session's queue. */
    fun onLogout(): GhifTelemetryFlushResult {
        val originalBinding = queue.pendingSessionBinding()
        val result = flush()
        if (originalBinding != null) queue.discardPendingIfBinding(originalBinding)
        return result
    }

    private fun enqueue(
        sessionId: String,
        appVersion: String,
        eventType: String,
        properties: JSONObject,
        operationId: String?,
    ): Boolean {
        if (!enabled) return false
        require(sessionId.isNotBlank())
        require(appVersion.matches(Regex("^[0-9]+\\.[0-9]+\\.[0-9]+([+-][A-Za-z0-9.-]+)?$"))) {
            "Telemetry app version is invalid."
        }
        val now = clock()
        queue.enqueue(sessionId, now) { sequence ->
            GhifTelemetryEvent(
                eventId = UUID.randomUUID().toString(),
                sequence = sequence,
                eventType = eventType,
                occurredAt = utcTimestamp(now),
                appVersion = appVersion,
                properties = properties,
                operationId = operationId,
                queuedAtMs = now,
            )
        }
        return true
    }

    private fun scheduleRetry(sessionBinding: String?, retryAfterSeconds: Int?): GhifTelemetryFlushResult {
        if (sessionBinding.isNullOrBlank()) return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.RETRY_SCHEDULED)
        val now = clock()
        val delay = retryAfterSeconds?.let { it.coerceAtLeast(0).toLong() * 1000 }
            ?.coerceAtMost(MAX_RETRY_DELAY_MS)
            ?: run {
                val attempt = queue.retryState().attempt.coerceAtMost(5)
                val base = min(30_000.0 * 2.0.pow(attempt.toDouble()), MAX_RETRY_DELAY_MS.toDouble())
                (base * jitterFactor().coerceIn(0.5, 1.0)).toLong().coerceAtLeast(1_000)
            }
        queue.scheduleRetryForBinding(sessionBinding, now, delay)
        return GhifTelemetryFlushResult(GhifTelemetryFlushStatus.RETRY_SCHEDULED, retryAtMs = now + delay)
    }

    private fun utcTimestamp(nowMs: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(nowMs))

    private companion object {
        const val MAX_RETRY_DELAY_MS = 15L * 60 * 1000
    }
}
