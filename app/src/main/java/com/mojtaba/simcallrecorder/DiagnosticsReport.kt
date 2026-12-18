package com.mojtaba.simcallrecorder

import com.mojtaba.simcallrecorder.sdk.CaptureStrategySnapshot
import com.mojtaba.simcallrecorder.sdk.SdkAudioInputStatus
import com.mojtaba.simcallrecorder.sdk.SdkCallState
import java.time.Instant
import java.time.format.DateTimeFormatter

internal data class DiagnosticCallEvent(
    val state: SdkCallState,
    val observedAtEpochMillis: Long,
)

/**
 * Builds a shareable support snapshot from an explicit allow-list.
 * It never accepts SIM-slot indexes, subscription models, audio-device names, paths or raw SDK
 * provider diagnostics, so those values cannot accidentally enter a support export.
 */
internal fun buildPrivacySafeDiagnosticsReport(
    generatedAtEpochMillis: Long,
    manufacturer: String,
    model: String,
    androidRelease: String,
    apiLevel: Int,
    buildDisplay: String,
    securityPatch: String,
    missingPermissions: List<String>,
    callEvents: List<DiagnosticCallEvent>,
    captureStrategySnapshot: CaptureStrategySnapshot,
    audioInputStatus: SdkAudioInputStatus,
    monitoring: Boolean,
    recorderConnected: Boolean,
    recorderActive: Boolean,
    automaticRecordingArmed: Boolean,
): String = buildString {
    appendLine("SIM Call Recorder — privacy-safe diagnostics")
    appendLine("Generated: ${DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(generatedAtEpochMillis))}")
    appendLine()
    appendLine("[Device]")
    appendLine("Manufacturer: $manufacturer")
    appendLine("Model: $model")
    appendLine("Android: $androidRelease (API $apiLevel)")
    appendLine("Build: $buildDisplay")
    appendLine("Security patch: ${securityPatch.ifBlank { "Unavailable" }}")
    appendLine()
    appendLine("[Permissions]")
    appendLine(if (missingPermissions.isEmpty()) "Missing runtime permissions: none" else {
        "Missing runtime permissions: ${missingPermissions.sorted().joinToString(", ")}"
    })
    appendLine()
    appendLine("[Recent call-state events]")
    if (callEvents.isEmpty()) {
        appendLine("No call-state events captured.")
    } else {
        callEvents.takeLast(MAX_EXPORTED_EVENTS).forEach { event ->
            val observedAt = DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(event.observedAtEpochMillis))
            appendLine("${event.state.name} at $observedAt")
        }
    }
    appendLine()
    appendLine("[Capture strategies]")
    if (captureStrategySnapshot.options.isEmpty()) {
        appendLine("No capture strategies reported.")
    } else {
        captureStrategySnapshot.options.forEach { option ->
            val availability = if (option.available) "available" else "unavailable"
            val recommendation = if (option.recommended) " (recommended)" else ""
            appendLine("${option.displayName}: $availability$recommendation")
        }
    }
    appendLine("Microphone input state: ${audioInputStatus.name}")
    appendLine()
    appendLine("[Runtime state]")
    appendLine("Call-state monitoring: ${if (monitoring) "active" else "inactive"}")
    appendLine("Shizuku connection: ${if (recorderConnected) "connected" else "not connected"}")
    appendLine("Capture active: ${if (recorderActive) "yes" else "no"}")
    appendLine("Automatic recording armed: ${if (automaticRecordingArmed) "yes" else "no"}")
    appendLine()
    appendLine("[Evidence boundary]")
    appendLine("Two-way cellular audio: NOT VERIFIED — physical near-end and far-end WAV review is required.")
    appendLine("This report excludes phone numbers, subscription IDs, ICCIDs, SIM-slot indexes, device serials, call content, audio samples, recording files, file paths, audio endpoint names and raw provider diagnostics.")
}

private const val MAX_EXPORTED_EVENTS = 40
