package com.mojtaba.simcallrecorder.ghif

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.nio.charset.StandardCharsets
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
/**
 * The positive batch is copied byte-for-byte from
 * mojtaba-arvin/ghif@80f78050beb83106b81dbf93b3643e326742db3c:
 * tests/fixtures/mobile-telemetry-v1/valid-batch.json
 * (blob c28fce5b3cb474f5422d3036f2114df41a52bd94).
 * Stable contract version: 1.0.0. Exact OpenAPI/schema/fixture pins are
 * recorded in mobile-telemetry-v1-contract-pin.json and checked below.
 * Event schema blob: 5477be0fd50f87e1498964d9ffa493d2994fbd2a.
 */
class GhifTelemetryTest {
    @Test
    fun sharedGhifFixtureIsAcceptedAndContainsOnlyAllowlistedFields() {
        val fixture = javaClass.getResourceAsStream("/mobile-telemetry-v1-valid-batch.json")!!
            .bufferedReader().use { JSONObject(it.readText()) }
        assertEquals(1, fixture.getInt("schema_version"))
        val events = fixture.getJSONArray("events")
        assertEquals(2, events.length())
        val first = events.getJSONObject(0)
        val second = events.getJSONObject(1)
        assertEquals(setOf("event_id", "sequence", "event_type", "occurred_at", "app_version", "platform", "properties"),
            first.keys().asSequence().toSet())
        assertEquals("app_opened", first.getString("event_type"))
        assertEquals("launcher", first.getJSONObject("properties").getString("launch_source"))
        assertEquals("recording_started", second.getString("event_type"))
        assertEquals("11111111-1111-4111-8111-111111111111", second.getString("operation_id"))
        assertFalse(fixture.toString().contains("phone_number"))
        assertFalse(fixture.toString().contains("user_id"))
        assertFalse(fixture.toString().contains("device_id"))
    }


    @Test
    fun stableV1PinAndSchemaMatchCanonicalGhifContract() {
        val pin = resourceJson("/mobile-telemetry-v1-contract-pin.json")
        assertEquals("1.0.0", pin.getString("contract_version"))
        assertEquals("mojtaba-arvin/ghif", pin.getString("source_repository"))
        assertEquals("80f78050beb83106b81dbf93b3643e326742db3c", pin.getString("source_commit"))
        assertEquals("docs/contracts/MOBILE_TELEMETRY_V1.yaml", pin.getString("openapi_path"))
        assertEquals("6dd91e023518b7799c9d2bc12e7f94a73290188e", pin.getString("openapi_blob_sha"))
        assertEquals("docs/contracts/MOBILE_TELEMETRY_EVENT_V1.schema.json", pin.getString("event_schema_path"))
        assertEquals("5477be0fd50f87e1498964d9ffa493d2994fbd2a", pin.getString("event_schema_blob_sha"))
        assertEquals("tests/fixtures/mobile-telemetry-v1/valid-batch.json", pin.getString("valid_batch_fixture_path"))
        assertEquals("c28fce5b3cb474f5422d3036f2114df41a52bd94", pin.getString("valid_batch_fixture_blob_sha"))
        assertEquals("/v1/telemetry/events", pin.getString("endpoint_path"))
        assertEquals(50, pin.getInt("max_events_per_batch"))
        assertEquals(65_536, pin.getInt("max_body_bytes"))
        assertFalse(pin.getBoolean("enabled_by_default"))

        val schemaBytes = resourceBytes("/mobile-telemetry-v1-event-schema.json")
        assertEquals(pin.getString("event_schema_blob_sha"), gitBlobSha(schemaBytes))
        val fixtureBytes = resourceBytes("/mobile-telemetry-v1-valid-batch.json")
        assertEquals(pin.getString("valid_batch_fixture_blob_sha"), gitBlobSha(fixtureBytes))

        val definitions = JSONObject(String(schemaBytes, StandardCharsets.UTF_8)).getJSONObject("\$defs")
        val expected = mapOf(
            "AppOpenedEvent" to "app_opened",
            "RecordingStartedEvent" to "recording_started",
            "RecordingSavedEvent" to "recording_saved",
            "RecordingFailedEvent" to "recording_failed",
            "PushPermissionChangedEvent" to "push_permission_changed",
        )
        val eventDefinitions = definitions.keys().asSequence().filter { it.endsWith("Event") }.toSet()
        assertEquals(expected.keys, eventDefinitions)

        val batchProperties = definitions.getJSONObject("EventBatchRequest").getJSONObject("properties")
        assertEquals(1, batchProperties.getJSONObject("schema_version").getInt("const"))
        assertEquals(pin.getInt("max_events_per_batch"), batchProperties.getJSONObject("events").getInt("maxItems"))
        assertEquals(
            GhifTelemetryEvent.MAX_SEQUENCE,
            definitions.getJSONObject("AppOpenedEvent")
                .getJSONObject("properties").getJSONObject("sequence").getLong("maximum"),
        )

        expected.forEach { (definitionName, eventType) ->
            val definition = definitions.getJSONObject(definitionName)
            assertFalse(definition.getBoolean("additionalProperties"))
            val requiredFields = definition.getJSONArray("required").stringValues().toSet()
            val eventSchemaProperties = definition.getJSONObject("properties")
            assertEquals(eventType, eventSchemaProperties.getJSONObject("event_type").getString("const"))
            val propertiesSchema = eventSchemaProperties.getJSONObject("properties")
            assertFalse(propertiesSchema.getBoolean("additionalProperties"))
            val propertySchemas = propertiesSchema.getJSONObject("properties")
            val propertyNames = propertySchemas.keys().asSequence().toSet()
            val requiredProperties = propertiesSchema.getJSONArray("required").stringValues().toSet()
            assertEquals(requiredProperties, propertyNames)
            assertEquals(1, propertyNames.size)

            val propertyName = propertyNames.single()
            val allowedValues = propertySchemas.getJSONObject(propertyName).getJSONArray("enum").stringValues()
            assertTrue(allowedValues.isNotEmpty())
            allowedValues.forEach { allowedValue ->
                val sample = eventForContract(eventType, propertyName, allowedValue)
                val json = sample.toJson()
                assertEquals(requiredFields, json.keys().asSequence().toSet())
                assertEquals(requiredProperties, json.getJSONObject("properties").keys().asSequence().toSet())
                assertEquals("android", json.getString("platform"))
            }

            val invalidValue = eventForContract(eventType, propertyName, "__invalid__")
            assertThrows(IllegalArgumentException::class.java) { invalidValue.toJson() }
            val valid = eventForContract(eventType, propertyName, allowedValues.first())
            val extraProperty = valid.copy(
                properties = JSONObject(valid.properties.toString()).put("unexpected", "value"),
            )
            assertThrows(IllegalArgumentException::class.java) { extraProperty.toJson() }
            if ("operation_id" in requiredFields) {
                assertThrows(IllegalArgumentException::class.java) { valid.copy(operationId = null).toJson() }
            } else {
                assertEquals(null, valid.operationId)
            }
        }
    }

    @Test
    fun apiRejectsTelemetryBodyOverStableV1LimitBeforeNetwork() {
        val factory = RecordingFactory()
        val api = GhifApiClient("https://api.example.test", factory)
        val longVersion = "1.2.3+" + "a".repeat(2_000)
        val events = (1..50).map { event(it.toLong()).copy(appVersion = longVersion) }

        assertThrows(IllegalArgumentException::class.java) {
            api.ingestTelemetry("access-token", events)
        }
        assertTrue(factory.connections.isEmpty())
    }

    @Test
    fun telemetryApiUsesAuthenticatedBoundedEndpointAndValidatesReceipt() {
        val event = event(sequence = 1)
        val response = receipt(listOf(event.eventId))
        val factory = RecordingFactory(Reply(200, sessionBody()), Reply(200, response))
        val api = GhifApiClient("https://api.example.test/mobile", factory)

        val session = api.inspectSession("access-token")
        val result = api.ingestTelemetry("access-token", listOf(event))

        assertTrue(session.active)
        assertEquals(1, result.acceptedCount)
        assertEquals(0, result.duplicateCount)
        val connection = factory.connections.last()
        assertEquals("POST", connection.requestMethod)
        assertEquals("/mobile/v1/telemetry/events", connection.url.path)
        assertEquals("Bearer access-token", connection.getRequestProperty("Authorization"))
        assertEquals("no-store", connection.getRequestProperty("Cache-Control"))
        assertFalse(connection.instanceFollowRedirects)
        val body = JSONObject(connection.writtenBody())
        assertEquals(1, body.getInt("schema_version"))
        assertEquals(1, body.getJSONArray("events").length())
        val submitted = body.getJSONArray("events").getJSONObject(0)
        assertEquals(event.eventId, submitted.getString("event_id"))
        assertFalse(submitted.has("user_id"))
        assertFalse(submitted.has("device_id"))
        assertFalse(submitted.toString().contains("phone_number"))
    }

    @Test
    fun apiRejectsOversizedEventCountBeforeNetwork() {
        val factory = RecordingFactory()
        val api = GhifApiClient("https://api.example.test", factory)
        val events = (1..51).map { event(sequence = it.toLong()) }

        assertThrows(IllegalArgumentException::class.java) {
            api.ingestTelemetry("access-token", events)
        }
        assertTrue(factory.connections.isEmpty())
    }

    @Test
    fun queuePersistsMonotonicSequenceAndDropsOldestAtCapacity() {
        val queue = queue()
        val session = UUID.randomUUID().toString()
        repeat(501) { index ->
            queue.enqueue(session, NOW) { sequence -> event(sequence, NOW) }
        }

        assertEquals(500, queue.pendingCount())
        assertEquals(1L, queue.dropCount())
        val batch = queue.batch(session, NOW)
        assertEquals(50, batch.size)
        assertEquals(2L, batch.first().sequence)
        assertEquals(51L, batch.last().sequence)
    }

    @Test
    fun queuePrunesEventsOlderThanSevenDaysAndDiscardsOnAccountSwitch() {
        val queue = queue()
        val firstSession = UUID.randomUUID().toString()
        queue.enqueue(firstSession, NOW - EIGHT_DAYS) { sequence -> event(sequence, NOW - EIGHT_DAYS) }
        assertTrue(queue.batch(firstSession, NOW).isEmpty())
        assertEquals(1L, queue.dropCount())

        queue.enqueue(firstSession, NOW) { sequence -> event(sequence, NOW) }
        val secondSession = UUID.randomUUID().toString()
        queue.enqueue(secondSession, NOW) { sequence -> event(sequence, NOW) }
        assertEquals(queue.bindingForSession(secondSession), queue.pendingSessionBinding())
        assertEquals(1, queue.pendingCount())
        assertEquals(2L, queue.dropCount())
        assertEquals(3L, queue.batch(secondSession, NOW).single().sequence)
    }

    @Test
    fun queuePersistsOnlyHashedSessionBinding() {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("telemetry-binding-test", Context.MODE_PRIVATE)
        preferences.edit().clear().commit()
        val queue = GhifTelemetryQueue(context, preferences)
        val sessionId = UUID.randomUUID().toString()

        queue.enqueue(sessionId, NOW) { sequence -> event(sequence, NOW) }

        val stored = preferences.getString("queue_state", "").orEmpty()
        assertFalse(stored.contains(sessionId))
        assertTrue(stored.contains(queue.bindingForSession(sessionId)))
    }

    @Test
    fun staleFlushCannotDiscardEventsEnqueuedForAChangedAccount() {
        val queue = queue()
        val oldSession = UUID.randomUUID().toString()
        val newSession = UUID.randomUUID().toString()
        queue.enqueue(oldSession, NOW) { sequence -> event(sequence, NOW) }
        val oldBinding = queue.pendingSessionBinding()!!
        queue.enqueue(newSession, NOW) { sequence -> event(sequence, NOW) }

        assertFalse(queue.discardPendingIfBinding(oldBinding))
        assertEquals(1, queue.pendingCount())
        assertEquals(queue.bindingForSession(newSession), queue.pendingSessionBinding())
    }

    @Test
    fun disabledTelemetryDoesNotQueueOrMakeNetworkRequests() {
        val queue = queue()
        val factory = RecordingFactory()
        val api = GhifApiClient("https://api.example.test", factory)
        val repository = GhifTelemetryRepository(api, api, FakeTokenStore(), queue)

        assertFalse(repository.appOpened(UUID.randomUUID().toString(), "1.2.3", "launcher"))
        assertEquals(GhifTelemetryFlushStatus.DISABLED, repository.flush().status)
        assertEquals(0, queue.pendingCount())
        assertTrue(factory.connections.isEmpty())
    }

    @Test
    fun flushAcknowledgesOnlyReceiptEventsAndRetainsQueueOnUnavailableServer() {
        val sessionId = UUID.randomUUID().toString()
        val queue = queue()
        val repositoryWithoutNetwork = GhifTelemetryRepository(
            sessionApi = GhifApiClient("https://api.example.test", RecordingFactory()),
            telemetryApi = GhifApiClient("https://api.example.test", RecordingFactory()),
            tokenStore = FakeTokenStore(),
            queue = queue,
            enabled = true,
            clock = { NOW },
        )
        assertTrue(repositoryWithoutNetwork.appOpened(sessionId, "1.2.3", "launcher"))
        val pending = queue.batch(sessionId, NOW).single()
        val factory = RecordingFactory(
            Reply(200, sessionBody(sessionId)),
            Reply(200, receipt(listOf(pending.eventId))),
        )
        val api = GhifApiClient("https://api.example.test", factory)
        val repository = GhifTelemetryRepository(api, api, FakeTokenStore(), queue, enabled = true, clock = { NOW })

        val result = repository.flush()

        assertEquals(GhifTelemetryFlushStatus.SENT, result.status)
        assertEquals(1, result.acceptedCount)
        assertEquals(0, queue.pendingCount())
        assertEquals(2, factory.connections.size)
    }

    @Test
    fun flushDoesNotSendTelemetryForSessionWithoutRegisteredDevice() {
        val sessionId = UUID.randomUUID().toString()
        val queue = queue()
        val seedApi = GhifApiClient("https://api.example.test", RecordingFactory())
        val seed = GhifTelemetryRepository(seedApi, seedApi, FakeTokenStore(), queue, enabled = true, clock = { NOW })
        seed.appOpened(sessionId, "1.2.3", "launcher")
        val factory = RecordingFactory(Reply(200, sessionBody(sessionId).replace(
            "\"device_id\":\"123e4567-e89b-12d3-a456-426614174001\"",
            "\"device_id\":null",
        )))
        val api = GhifApiClient("https://api.example.test", factory)
        val repository = GhifTelemetryRepository(api, api, FakeTokenStore(), queue, enabled = true, clock = { NOW })

        val result = repository.flush()

        assertEquals(GhifTelemetryFlushStatus.DEVICE_NOT_REGISTERED, result.status)
        assertEquals(1, queue.pendingCount())
        assertEquals(1, factory.connections.size)
    }

    @Test
    fun retryAfter503IsCappedAndQueueRemainsBoundToOriginalSession() {
        val sessionId = UUID.randomUUID().toString()
        val queue = queue()
        val seedApi = GhifApiClient("https://api.example.test", RecordingFactory())
        val seed = GhifTelemetryRepository(seedApi, seedApi, FakeTokenStore(), queue, enabled = true, clock = { NOW })
        seed.appOpened(sessionId, "1.2.3", "launcher")
        val factory = RecordingFactory(
            Reply(200, sessionBody(sessionId)),
            Reply(503, """{"error":"temporarily_unavailable"}""", mapOf("Retry-After" to "3600")),
        )
        val api = GhifApiClient("https://api.example.test", factory)
        val repository = GhifTelemetryRepository(
            api, api, FakeTokenStore(), queue, enabled = true, clock = { NOW }, jitterFactor = { 1.0 },
        )

        val result = repository.flush()

        assertEquals(GhifTelemetryFlushStatus.RETRY_SCHEDULED, result.status)
        assertEquals(NOW + 15 * 60 * 1000, result.retryAtMs)
        assertEquals(1, queue.pendingCount())
        assertEquals(queue.bindingForSession(sessionId), queue.pendingSessionBinding())
        assertEquals(NOW + 15 * 60 * 1000, queue.retryState().retryAtMs)
    }

    @Test
    fun eventValidationRejectsForbiddenAndFreeFormProperties() {
        val unsafe = event(sequence = 1).copy(
            properties = JSONObject().put("launch_source", "launcher").put("phone_number", "+12025550123"),
        )
        assertThrows(IllegalArgumentException::class.java) { unsafe.validate() }
    }


    private fun resourceBytes(path: String): ByteArray =
        checkNotNull(javaClass.getResourceAsStream(path)) { "Missing contract resource: $path" }
            .use { it.readBytes() }

    private fun resourceJson(path: String): JSONObject =
        JSONObject(String(resourceBytes(path), StandardCharsets.UTF_8))

    private fun gitBlobSha(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-1")
        digest.update("blob ${bytes.size}\u0000".toByteArray(StandardCharsets.UTF_8))
        return digest.digest(bytes).joinToString("") { byte ->
            "%02x".format(byte.toInt() and 0xff)
        }
    }

    private fun JSONArray.stringValues(): List<String> =
        (0 until length()).map { getString(it) }

    private fun eventForContract(eventType: String, propertyName: String, value: String): GhifTelemetryEvent =
        GhifTelemetryEvent(
            eventId = "7d64e8b0-2b44-4c8f-a5e1-4f4a0f2c1001",
            sequence = 1,
            eventType = eventType,
            occurredAt = "2026-12-12T12:00:00Z",
            appVersion = "1.2.3",
            properties = JSONObject().put(propertyName, value),
            operationId = if (eventType in setOf("recording_started", "recording_saved", "recording_failed")) {
                "11111111-1111-4111-8111-111111111111"
            } else {
                null
            },
            queuedAtMs = NOW,
        )

    private fun queue(): GhifTelemetryQueue {
        val context = RuntimeEnvironment.getApplication()
        val preferences = context.getSharedPreferences("telemetry-test-${UUID.randomUUID()}", Context.MODE_PRIVATE)
        return GhifTelemetryQueue(context, preferences)
    }

    private fun event(sequence: Long, queuedAt: Long = NOW): GhifTelemetryEvent = GhifTelemetryEvent(
        eventId = UUID.randomUUID().toString(),
        sequence = sequence,
        eventType = "app_opened",
        occurredAt = "2026-12-12T12:00:00.000Z",
        appVersion = "1.2.3",
        properties = JSONObject().put("launch_source", "launcher"),
        operationId = null,
        queuedAtMs = queuedAt,
    )

    private fun sessionBody(sessionId: String = SESSION_ID) =
        """{"session_id":"$sessionId","device_id":"123e4567-e89b-12d3-a456-426614174001","expires_at":"2026-12-13T12:00:00Z","active":true}"""

    private fun receipt(ids: List<String>): String = JSONObject()
        .put("accepted_count", ids.size)
        .put("duplicate_count", 0)
        .put("events", JSONArray().apply {
            ids.forEach { put(JSONObject().put("event_id", it).put("disposition", "accepted")) }
        }).toString()

    private class FakeTokenStore : GhifTokenStore {
        override fun read() = GhifTokens("access-token", "abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG", "Bearer", "2026-12-13T12:00:00Z")
        override fun save(tokens: GhifTokens) = Unit
        override fun clear() = Unit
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
        private val headers = mutableMapOf<String, String>()
        private var outputRequested = false
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = reply.status
        override fun getInputStream(): InputStream = ByteArrayInputStream(reply.body.toByteArray(StandardCharsets.UTF_8))
        override fun getErrorStream(): InputStream? = if (reply.status >= 400) {
            ByteArrayInputStream(reply.body.toByteArray(StandardCharsets.UTF_8))
        } else null
        override fun getOutputStream(): OutputStream {
            outputRequested = true
            return output
        }
        override fun setRequestProperty(key: String, value: String) {
            check(!outputRequested) { "Request headers must be set before opening the request body." }
            headers[key] = value
        }
        override fun getRequestProperty(key: String): String? = headers[key]
        override fun getHeaderField(name: String): String? = reply.headers[name]
        fun writtenBody(): String = output.toString(StandardCharsets.UTF_8.name())
    }

    private companion object {
        const val NOW = 1_797_000_000_000L
        const val EIGHT_DAYS = 8L * 24 * 60 * 60 * 1000
        const val SESSION_ID = "123e4567-e89b-12d3-a456-426614174000"
    }
}
