package com.mojtaba.simcallrecorder.ghif

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun GhifAccountSettingsScreen(integration: GhifIntegrationImpl) {
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var challenge by remember { mutableStateOf<GhifOtpChallenge?>(null) }
    var session by remember { mutableStateOf<GhifSessionProjection?>(null) }
    var telemetryOptIn by remember { mutableStateOf(integration.telemetryEnabled()) }
    var uploadedRecordingId by remember { mutableStateOf(integration.lastRecordingId()) }
    var processingState by remember { mutableStateOf<GhifRecordingProcessingStatus?>(null) }
    var processingResult by remember { mutableStateOf<GhifRecordingProcessingResult?>(null) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    suspend fun refreshProcessing(recordingId: String, waitForCompletion: Boolean) {
        val attempts = if (waitForCompletion) 45 else 1
        repeat(attempts) {
            val currentStatus = withContext(Dispatchers.IO) {
                integration.recordingProcessingStatus(recordingId)
            }
            val currentResult = withContext(Dispatchers.IO) {
                integration.recordingProcessingResult(recordingId)
            }
            processingState = currentStatus
            processingResult = currentResult
            if (currentResult.state in setOf("completed", "failed", "cancelled")) return
            if (!waitForCompletion) return
            delay(2_000)
        }
    }

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Copying and verifying the WAV recording before upload."
                try {
                    val recording = withContext(Dispatchers.IO) { integration.uploadRecording(uri) }
                    uploadedRecordingId = recording.id
                    status = "Recording uploaded. Waiting for the local speech result from Ghif."
                    refreshProcessing(recording.id, waitForCompletion = true)
                } catch (_: Exception) {
                    status = "Recording upload or processing could not be completed. The local recording remains available; retry with the same file."
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(integration) {
        if (!integration.isConfigured) {
            status = "Ghif account services are not configured. Local recording remains available."
        } else {
            runCatching { withContext(Dispatchers.IO) { integration.inspectSession() } }
                .onSuccess {
                    session = it
                    if (it != null && uploadedRecordingId != null) {
                        runCatching { refreshProcessing(uploadedRecordingId!!, waitForCompletion = false) }
                    }
                }
                .onFailure { status = "Could not verify the Ghif session. Local features remain available." }
        }
    }



    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                busy = true
                status = "Copying and verifying the WAV recording before upload."
                try {
                    val recording = withContext(Dispatchers.IO) { integration.uploadRecording(uri) }
                    uploadedRecordingId = recording.id
                    status = "Recording uploaded. Waiting for the local speech result from Ghif."
                    refreshProcessing(recording.id, waitForCompletion = true)
                } catch (_: Exception) {
                    status = "Recording upload or processing could not be completed. The local recording remains available; retry with the same file."
                } finally {
                    busy = false
                }
            }
        }
    }

    suspend fun refreshProcessing(recordingId: String, waitForCompletion: Boolean) {
        val attempts = if (waitForCompletion) 45 else 1
        repeat(attempts) {
            val currentStatus = withContext(Dispatchers.IO) {
                integration.recordingProcessingStatus(recordingId)
            }
            val currentResult = withContext(Dispatchers.IO) {
                integration.recordingProcessingResult(recordingId)
            }
            processingState = currentStatus
            processingResult = currentResult
            if (currentResult.state in setOf("completed", "failed", "cancelled")) return
            if (!waitForCompletion) return
            delay(2_000)
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Ghif Account", style = MaterialTheme.typography.headlineMedium)
        Text(
            "Account and product telemetry are optional. Recording, import, playback, export and deletion continue to work without a Ghif account or network.",
            style = MaterialTheme.typography.bodyMedium,
        )

        if (!integration.isConfigured) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    "The Ghif build is missing its public HTTPS API origin. Configure the approved runtime profile before signing in.",
                    Modifier.padding(16.dp),
                )
            }
        } else if (session == null) {
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Phone number") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                enabled = !busy,
            )
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        status = ""
                        try {
                            challenge = withContext(Dispatchers.IO) { integration.requestOtp(phone.trim()) }
                            code = ""
                            status = "Verification code requested. Enter the code before the challenge expires."
                        } catch (_: Exception) {
                            status = "Could not request a verification code. Check the number and try again."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && phone.trim().length in 3..32,
            ) { Text("Send verification code") }

            if (challenge != null) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { value -> code = value.filter(Char::isDigit).take(6) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Six-digit verification code") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = !busy,
                )
                Button(
                    onClick = {
                        scope.launch {
                            busy = true
                            try {
                                session = withContext(Dispatchers.IO) {
                                    integration.verifyOtp(challenge!!.challengeId, code)
                                }
                                challenge = null
                                phone = ""
                                code = ""
                                telemetryOptIn = false
                                status = "Signed in. Product telemetry is off and requires a separate explicit choice."
                            } catch (_: Exception) {
                                status = "Sign-in could not be completed. The code may be invalid or expired."
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && code.length == 6,
                ) { Text("Verify and sign in") }
            }
        } else {
            Text("Signed in to Ghif", style = MaterialTheme.typography.titleMedium)
            Text("Session expires: ${session?.expiresAt ?: "unknown"}", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = {
                    scope.launch {
                        busy = true
                        try {
                            withContext(Dispatchers.IO) { integration.signOut() }
                            session = null
                            telemetryOptIn = false
                            challenge = null
                            uploadedRecordingId = null
                            processingState = null
                            processingResult = null
                            status = "Signed out. Local recordings are unchanged."
                        } catch (_: Exception) {
                            session = runCatching {
                                withContext(Dispatchers.IO) { integration.inspectSession() }
                            }.getOrNull()
                            telemetryOptIn = integration.telemetryEnabled()
                            challenge = null
                            status = "Sign-out could not be fully verified. Check the account state; local recordings are unchanged."
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy,
            ) { Text("Sign out") }
        }


        if (session != null) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Recordings in Ghif", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Select a WAV recording to upload through the versioned Ghif API. The mobile app does not connect to VoxPipe directly.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = { audioPicker.launch(arrayOf("audio/wav", "audio/x-wav", "audio/wave")) },
                        enabled = !busy,
                    ) { Text("Upload WAV recording") }
                    if (uploadedRecordingId != null) {
                        Text("Recording: " + uploadedRecordingId, style = MaterialTheme.typography.bodySmall)
                        Text(
                            "Processing state: " + (processingResult?.state ?: processingState?.state ?: "not checked"),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    busy = true
                                    try {
                                        refreshProcessing(uploadedRecordingId!!, waitForCompletion = false)
                                        status = "Ghif processing state refreshed."
                                    } catch (_: Exception) {
                                        status = "The processing result is not available yet. Try again."
                                    } finally {
                                        busy = false
                                    }
                                }
                            },
                            enabled = !busy,
                        ) { Text("Refresh processing result") }
                        if (processingResult?.state == "completed" && processingResult?.result != null) {
                            Text("Transcript (" + processingResult!!.result!!.language + ")", style = MaterialTheme.typography.titleSmall)
                            Text(processingResult!!.result!!.text, style = MaterialTheme.typography.bodyMedium)
                        } else if (processingResult?.state == "failed") {
                            Text("Processing failed: " + (processingResult?.errorCode ?: "unknown"), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }

        if (session != null || telemetryOptIn) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Optional product telemetry", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = telemetryOptIn,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                busy = true
                                try {
                                    withContext(Dispatchers.IO) { integration.setTelemetryOptIn(enabled) }
                                    telemetryOptIn = enabled
                                    status = if (enabled) {
                                        "Telemetry enabled. A bounded app-open event may be sent while Ghif is active."
                                    } else {
                                        "Telemetry disabled and pending telemetry discarded. Local recordings are unchanged."
                                    }
                                } catch (_: Exception) {
                                    status = "The telemetry preference could not be changed safely."
                                } finally {
                                    busy = false
                                }
                            }
                        },
                        enabled = !busy && integration.telemetryAvailable,
                    )
                    Text(
                        "Off by default. When enabled, only allowlisted, privacy-minimized app events may be sent. No phone numbers, contacts, recordings, call content, transcripts, filenames or credentials are sent. Turning this off discards pending telemetry.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (!integration.telemetryAvailable) {
                        Text(
                            "Telemetry is unavailable in this release because the upstream event contract is still draft or no qualified deployment is configured. No events are queued or sent, even if an old preference exists.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        }

        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.bodySmall)
        }
    }
}
