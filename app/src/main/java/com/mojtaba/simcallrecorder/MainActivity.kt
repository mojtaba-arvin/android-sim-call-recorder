package com.mojtaba.simcallrecorder

import android.os.Build
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkCallEvent
import com.mojtaba.simcallrecorder.sdk.SdkCallHandle
import com.mojtaba.simcallrecorder.sdk.SdkCallState
import com.mojtaba.simcallrecorder.sdk.SdkRecordingServiceState
import com.mojtaba.simcallrecorder.sdk.SdkAudioInputStatus
import com.mojtaba.simcallrecorder.sdk.SdkRecordingFilter
import com.mojtaba.simcallrecorder.sdk.SdkRecorderSettings
import com.mojtaba.simcallrecorder.sdk.SdkRecordingTrigger
import com.mojtaba.simcallrecorder.sdk.CaptureStrategySnapshot
import com.mojtaba.simcallrecorder.sdk.SdkPermissionPurpose
import com.mojtaba.simcallrecorder.sdk.SimCallRecorderSdk
import com.mojtaba.simcallrecorder.sdk.shizuku.ShizukuProviderControl
import com.mojtaba.simcallrecorder.ui.RecorderRootScreen
import com.mojtaba.simcallrecorder.library.ImportedAudioItem
import com.mojtaba.simcallrecorder.library.ImportedAudioStore
import com.mojtaba.simcallrecorder.export.AudioDocumentExporter
import java.io.File
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.inject.Inject

private data class PendingAudioExport(
    val source: File,
    val expectedSha256: String?,
    val expectedDataBytes: Long,
    val expectedSampleRateHz: Int,
    val expectedChannelCount: Int,
    val expectedDurationMillis: Long,
    val suggestedName: String,
)

private const val STATE_EXPORT_SOURCE = "pending_audio_export_source"
private const val STATE_EXPORT_SHA256 = "pending_audio_export_sha256"
private const val STATE_EXPORT_DATA_BYTES = "pending_audio_export_data_bytes"
private const val STATE_EXPORT_SAMPLE_RATE = "pending_audio_export_sample_rate"
private const val STATE_EXPORT_CHANNELS = "pending_audio_export_channels"
private const val STATE_EXPORT_DURATION = "pending_audio_export_duration"
private const val STATE_EXPORT_NAME = "pending_audio_export_name"

@AndroidEntryPoint
@androidx.media3.common.util.UnstableApi
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var recorderSdk: SimCallRecorderSdk

    @Inject
    lateinit var shizukuProviderControl: ShizukuProviderControl

    private lateinit var permissionLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var notificationPermissionLauncher: ActivityResultLauncher<String>
    private lateinit var importAudioLauncher: ActivityResultLauncher<Array<String>>
    private lateinit var exportAudioLauncher: ActivityResultLauncher<String>
    private var pendingAudioExport by mutableStateOf<PendingAudioExport?>(null)
    private var audioExportInProgress by mutableStateOf(false)
    private var monitorJob: Job? = null
    private var pendingMicrophoneStart: Boolean = false
    private var pendingAutomaticArm: Boolean = false
    private var pendingAutomaticNotification: Boolean = false
    private var pendingAutomaticMode: SdkRecordingMode? = null

    private lateinit var secureRecordingStateStore: SecureRecordingStateStore
    private lateinit var importedAudioStore: ImportedAudioStore
    private lateinit var verifiedRecordingCache: VerifiedRecordingCache
    private var importedAudioItems by mutableStateOf(emptyList<ImportedAudioItem>())
    private var selectedImportedAudio by mutableStateOf<ImportedAudioItem?>(null)
    private var selectedImportedAudioFile by mutableStateOf<File?>(null)
    private var importedAudioStatus by mutableStateOf<String?>(null)
    private var missingPermissions by mutableStateOf(emptyList<String>())
    private var callEvents by mutableStateOf(emptyList<SdkCallEvent>())
    private var activeCallHandles by mutableStateOf(emptyMap<SdkCallHandle, Long>())
    private var monitoring by mutableStateOf(false)
    private var diagnosticsError by mutableStateOf<String?>(null)
    private var recorderConnectionStatus by mutableStateOf("Checking Shizuku status…")
    private var recorderServiceUid by mutableStateOf<Int?>(null)
    private var recorderCaptureStatus by mutableStateOf("Idle")
    private var recordingServiceState by mutableStateOf(SdkRecordingServiceState.IDLE)
    private var speakerphoneConsentConfirmed by mutableStateOf(false)
    private var shizukuConsentConfirmed by mutableStateOf(false)
    private var automaticRecordingArmed by mutableStateOf(false)
    // Hilt injects the SDK and optional Shizuku controls after Activity construction.
    private var audioInputDiagnostics by mutableStateOf(SdkAudioInputStatus.IDLE)
    private var callRecords by mutableStateOf(emptyList<HostRecording>())
    private var selectedRecord by mutableStateOf<HostRecording?>(null)
    private var recorderSettings by mutableStateOf(SdkRecorderSettings(512, SdkRecordingMode.PRIVILEGED_CALL_AUDIO, SdkRecordingTrigger.MANUAL))
    private var captureStrategySnapshot by mutableStateOf(CaptureStrategySnapshot())
    private var recordsJob: Job? = null
    private var ghifIntegration: OptionalGhifIntegration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ghifIntegration = OptionalGhifIntegrationFactory.create(this)

        val restoredExportSource = savedInstanceState?.getString(STATE_EXPORT_SOURCE)
        if (!restoredExportSource.isNullOrBlank()) {
            pendingAudioExport = PendingAudioExport(
                source = File(restoredExportSource),
                expectedSha256 = savedInstanceState.getString(STATE_EXPORT_SHA256),
                expectedDataBytes = savedInstanceState.getLong(STATE_EXPORT_DATA_BYTES),
                expectedSampleRateHz = savedInstanceState.getInt(STATE_EXPORT_SAMPLE_RATE),
                expectedChannelCount = savedInstanceState.getInt(STATE_EXPORT_CHANNELS),
                expectedDurationMillis = savedInstanceState.getLong(STATE_EXPORT_DURATION),
                suggestedName = savedInstanceState.getString(STATE_EXPORT_NAME) ?: "recording.wav",
            )
        }

        audioInputDiagnostics = recorderSdk.audioInputDiagnostics.value
        secureRecordingStateStore = SecureRecordingStateStore(this)
        importedAudioStore = ImportedAudioStore(filesDir)
        lifecycleScope.launch {
            try {
                importedAudioItems = importedAudioStore.list()
                importedAudioStatus = importedAudioStore.integrityWarning.orEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                importedAudioStatus = "Imported library metadata could not be read; existing audio files were preserved."
            }
        }
        val persistedRecordingState = secureRecordingStateStore.read()
        speakerphoneConsentConfirmed = persistedRecordingState.speakerphoneConsentConfirmed
        shizukuConsentConfirmed = persistedRecordingState.shizukuConsentConfirmed
        val serviceAlreadyArmed = recorderSdk.automaticRecordingArmed.value
        if (persistedRecordingState.armRequested && !serviceAlreadyArmed) {
            recorderCaptureStatus = "Previous automatic monitoring was interrupted. Review consent and arm again."
        }
        // Never restore monitoring automatically after process death or force-stop.
        secureRecordingStateStore.setArmRequested(serviceAlreadyArmed)

        permissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { grants ->
            automaticRecordingArmed = recorderSdk.automaticRecordingArmed.value
            refreshPermissionState()
            refreshDiagnostics()
            shizukuProviderControl.refreshConnectionStatus()
            if (pendingMicrophoneStart) {
                pendingMicrophoneStart = false
                if (grants[android.Manifest.permission.RECORD_AUDIO] == true) {
                    requestStartRecording()
                } else {
                    recorderCaptureStatus = "Microphone permission was denied."
                }
            }
            if (pendingAutomaticArm) {
                pendingAutomaticArm = false
                val callStateGranted = recorderSdk.hasCallStatePermission()
                val microphoneWasRequested = grants.containsKey(android.Manifest.permission.RECORD_AUDIO)
                val microphoneDenied = microphoneWasRequested &&
                    grants[android.Manifest.permission.RECORD_AUDIO] != true
                if (!callStateGranted) {
                    recorderCaptureStatus = "Automatic recording requires call-state permission."
                } else if (microphoneDenied) {
                    if (recorderSdk.isRecordingModeAvailable(SdkRecordingMode.PRIVILEGED_CALL_AUDIO)) {
                        requestArmAutomaticRecording()
                    } else {
                        recorderCaptureStatus = "Microphone permission was denied and no ready Shizuku capture path is available."
                    }
                } else {
                    requestArmAutomaticRecording()
                }
            }
        }

        notificationPermissionLauncher = registerForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                if (pendingAutomaticNotification) {
                    pendingAutomaticNotification = false
                    val mode = pendingAutomaticMode
                    pendingAutomaticMode = null
                    if (mode != null) launchAutomaticMonitoringService(mode)
                    else recorderCaptureStatus = "Automatic recording mode could not be resolved."
                } else {
                    launchRecordingForegroundService()
                }
            } else {
                pendingAutomaticNotification = false
                pendingAutomaticMode = null
                recorderCaptureStatus = "Notification permission is required before recording."
            }
        }
        importAudioLauncher = registerForActivityResult(
            ActivityResultContracts.OpenDocument(),
        ) { uri ->
            if (uri == null) {
                importedAudioStatus = "Import cancelled."
            } else {
                lifecycleScope.launch {
                    importedAudioStatus = "Importing and verifying WAV…"
                    try {
                        val item = importedAudioStore.importDocument(uri, contentResolver)
                        importedAudioItems = importedAudioStore.list()
                        importedAudioStatus = importedAudioStore.integrityWarning
                            ?: ("Imported " + item.displayName + "; SHA-256 verified.")
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        importedAudioStatus = "Import failed: " + (failure.message ?: "unsupported or unreadable audio")
                    }
                }
            }
        }

        exportAudioLauncher = registerForActivityResult(
            ActivityResultContracts.CreateDocument("audio/wav"),
        ) { uri ->
            val pending = pendingAudioExport
            pendingAudioExport = null
            if (uri == null) {
                audioExportInProgress = false
                importedAudioStatus = "Export cancelled. Original audio and metadata were unchanged."
            } else if (pending == null) {
                audioExportInProgress = false
                importedAudioStatus = "Export request expired; original audio and metadata were unchanged."
            } else {
                lifecycleScope.launch {
                    importedAudioStatus = "Verifying and exporting WAV…"
                    try {
                        val receipt = AudioDocumentExporter(contentResolver).export(
                            source = pending.source,
                            expectedSha256 = pending.expectedSha256,
                            destination = uri,
                            expectedDataBytes = pending.expectedDataBytes,
                            expectedSampleRateHz = pending.expectedSampleRateHz,
                            expectedChannelCount = pending.expectedChannelCount,
                            expectedDurationMillis = pending.expectedDurationMillis,
                        )
                        importedAudioStatus = "Exported ${pending.suggestedName}: ${receipt.byteCount} bytes copied; SHA-256 matched."
                    } catch (cancelled: CancellationException) {
                        importedAudioStatus = "Export cancelled. Original audio and metadata were unchanged."
                        throw cancelled
                    } catch (failure: Exception) {
                        importedAudioStatus = "Export failed; original audio and metadata were preserved. " +
                            (failure.message ?: "Destination verification failed.")
                    } finally {
                        audioExportInProgress = false
                    }
                }
            }
        }

        automaticRecordingArmed = recorderSdk.automaticRecordingArmed.value
        refreshPermissionState()
        refreshDiagnostics()
        shizukuProviderControl.refreshConnectionStatus()
        lifecycleScope.launch {
            shizukuProviderControl.connectionStatus.collect { status ->
                recorderConnectionStatus = status
                recorderServiceUid = shizukuProviderControl.authorizedHostUid
            }
        }
        lifecycleScope.launch {
            recorderSdk.recordingStatus.collect { state ->
                recordingServiceState = state
                recorderCaptureStatus = when (state) {
                    SdkRecordingServiceState.IDLE -> "Idle"
                    SdkRecordingServiceState.STARTING -> "Starting recording"
                    SdkRecordingServiceState.RECORDING -> "Recording active"
                    SdkRecordingServiceState.MONITORING_ARMED -> "Automatic recording armed"
                    SdkRecordingServiceState.FINALIZING -> "Finalizing recording"
                    SdkRecordingServiceState.CANCELLING -> "Cancelling recording"
                    SdkRecordingServiceState.ERROR -> "Recording service reported an error"
                    SdkRecordingServiceState.UNKNOWN -> "Recording status unavailable"
                }
            }
        }
        lifecycleScope.launch {
            recorderSdk.audioInputDiagnostics.collect { audioInputDiagnostics = it }
        }
        lifecycleScope.launch {
            recorderSdk.automaticRecordingArmed.collect {
                automaticRecordingArmed = it
                secureRecordingStateStore.setArmRequested(it)
            }
        }

        lifecycleScope.launch {
            recorderSdk.sdkSettings.collect { recorderSettings = it }
        }
        refreshRecords(SdkRecordingFilter())

        setContent {
            RecorderAppTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RecorderRootScreen(
                        records = callRecords,
                        settings = recorderSettings,
                        selectedRecord = selectedRecord,
                        captureStrategySnapshot = captureStrategySnapshot,
                        automaticRecordingArmed = automaticRecordingArmed,
                        recorderActive = recordingServiceState == SdkRecordingServiceState.RECORDING ||
                            recordingServiceState == SdkRecordingServiceState.FINALIZING,
                        automaticRecordingStatus = recorderCaptureStatus,
                        speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
                        shizukuConsentConfirmed = shizukuConsentConfirmed,
                        onSpeakerphoneConsentChanged = { confirmed ->
                            speakerphoneConsentConfirmed = confirmed
                            secureRecordingStateStore.setConsent(SdkRecordingMode.SPEAKERPHONE_MIC, confirmed)
                            if (!confirmed && consentProtectedCaptureActive()) stopForConsentWithdrawal()
                        },
                        onShizukuConsentChanged = { confirmed ->
                            shizukuConsentConfirmed = confirmed
                            secureRecordingStateStore.setConsent(SdkRecordingMode.PRIVILEGED_CALL_AUDIO, confirmed)
                            if (!confirmed && consentProtectedCaptureActive()) stopForConsentWithdrawal()
                        },
                        onArmAutomaticRecording = ::requestArmAutomaticRecording,
                        onDisarmAutomaticRecording = ::disarmAutomaticRecording,
                        simpleDebugExperience = BuildConfig.FLAVOR == "standalone" && BuildConfig.BUILD_TYPE == "debug",
                        importedAudioItems = importedAudioItems,
                        selectedImportedAudio = selectedImportedAudio,
                        selectedImportedAudioFile = selectedImportedAudioFile,
                        importedAudioStatus = importedAudioStatus,
                        onImportAudio = { importAudioLauncher.launch(arrayOf("audio/*")) },
                        onExportRecord = { record ->
                            lifecycleScope.launch {
                                val summary = record.summary ?: return@launch
                                val cached = verifiedRecordingCache.materialize(recorderSdk, summary)
                                if (cached != null) {
                                    requestCapturedAudioExport(record.copy(cachedFile = cached))
                                } else {
                                    importedAudioStatus = "The SDK could not provide a finalized recording with a matching SHA-256."
                                }
                            }
                        },
                        onExportImportedAudio = ::requestImportedAudioExport,
                        onOpenImportedAudio = { item ->
                            selectedImportedAudio = item
                            selectedImportedAudioFile = null
                            lifecycleScope.launch {
                                try {
                                    val resolved = importedAudioStore.fileFor(item.id)
                                    selectedImportedAudioFile = resolved
                                    importedAudioStatus = importedAudioStore.integrityWarning.orEmpty()
                                    if (resolved == null) {
                                        selectedImportedAudio = null
                                        if (importedAudioStatus.isNullOrBlank()) {
                                            importedAudioStatus = "Imported audio is missing or failed integrity verification."
                                        }
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    selectedImportedAudio = null
                                    importedAudioStatus = "Imported library could not be verified; existing audio files were preserved."
                                }
                            }
                        },
                        onDeleteImportedAudio = { item ->
                            lifecycleScope.launch {
                                try {
                                    val removed = importedAudioStore.delete(item.id)
                                    importedAudioItems = importedAudioStore.list()
                                    if (selectedImportedAudio?.id == item.id) {
                                        selectedImportedAudio = null
                                        selectedImportedAudioFile = null
                                    }
                                    importedAudioStatus = importedAudioStore.integrityWarning
                                        ?: if (removed) "Imported audio deleted." else "Imported audio could not be deleted."
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Exception) {
                                    importedAudioStatus = "Delete failed; imported audio files were preserved."
                                }
                            }
                        },
                        onFilterChanged = ::refreshRecords,
                        onOpenRecord = { record ->
                            lifecycleScope.launch {
                                val summary = record.summary ?: run {
                                    importedAudioStatus = "Recording metadata is unavailable."
                                    return@launch
                                }
                                val cached = verifiedRecordingCache.materialize(recorderSdk, summary)
                                if (cached != null) {
                                    selectedRecord = record.copy(cachedFile = cached)
                                    importedAudioStatus = null
                                } else {
                                    selectedRecord = null
                                    importedAudioStatus = "The SDK could not provide a finalized recording with a matching SHA-256."
                                }
                            }
                        },
                        onDeleteRecord = { record ->
                            lifecycleScope.launch {
                                record.summary?.let { recorderSdk.deleteRecording(it.handle) } ?: false
                                selectedRecord = null
                                refreshRecords(SdkRecordingFilter())
                            }
                        },
                        onStorageLimitChanged = { limit ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                recorderSdk.updateStorageLimit(limit)
                            }
                        },
                        onRecordingModeChanged = { mode ->
                            lifecycleScope.launch(Dispatchers.IO) {
                                recorderSdk.updateRecordingMode(mode)
                            }
                        },
                        ghifAccountContent = ghifIntegration?.let { integration -> { integration.Content() } },
                        onRequestMicrophonePermission = {
                            permissionLauncher.launch(arrayOf(android.Manifest.permission.RECORD_AUDIO))
                        },
                        diagnosticsContent = {
                            DiagnosticsScreen(
                                missingPermissions = missingPermissions,
                                callEvents = callEvents,
                                captureStrategySnapshot = captureStrategySnapshot,
                                monitoring = monitoring,
                                diagnosticsError = diagnosticsError,
                                recorderConnectionStatus = recorderConnectionStatus,
                                recorderCaptureStatus = recorderCaptureStatus,
                                audioInputDiagnostics = audioInputDiagnostics,
                                recorderConnected = recorderServiceUid == 2_000 || recorderServiceUid == 0,
                                recorderActive = recordingServiceState == SdkRecordingServiceState.RECORDING ||
                                    recordingServiceState == SdkRecordingServiceState.FINALIZING,
                                activeCallHandleAvailable = activeCallHandle() != null,
                                speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
                                shizukuConsentConfirmed = shizukuConsentConfirmed,
                                manualRecordingConsentConfirmed = hasConsentFor(recorderSettings.recordingMode),
                                automaticRecordingArmed = automaticRecordingArmed,
                                onSpeakerphoneConsentChanged = { confirmed ->
                                    speakerphoneConsentConfirmed = confirmed
                                    secureRecordingStateStore.setConsent(
                                        SdkRecordingMode.SPEAKERPHONE_MIC,
                                        confirmed,
                                    )
                                    if (!confirmed && consentProtectedCaptureActive()) stopForConsentWithdrawal()
                                },
                                onShizukuConsentChanged = { confirmed ->
                                    shizukuConsentConfirmed = confirmed
                                    secureRecordingStateStore.setConsent(
                                        SdkRecordingMode.PRIVILEGED_CALL_AUDIO,
                                        confirmed,
                                    )
                                    if (!confirmed && consentProtectedCaptureActive()) stopForConsentWithdrawal()
                                },
                                onArmAutomaticRecording = ::requestArmAutomaticRecording,
                                onDisarmAutomaticRecording = ::disarmAutomaticRecording,
                                onRequestPermissions = {
                                    permissionLauncher.launch(
                                        recorderSdk.permissionsFor(SdkPermissionPurpose.CALL_STATE)
                                            .toTypedArray(),
                                    )
                                },
                                onRefresh = ::refreshDiagnostics,
                                onStartMonitoring = ::startMonitoring,
                                onStopMonitoring = ::stopMonitoring,
                                onConnectRecorder = shizukuProviderControl::connectOrRequestPermission,
                                onStartRecording = ::requestStartRecording,
                                onStopRecording = ::stopRecording,
                            )
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (::permissionLauncher.isInitialized) {
            refreshPermissionState()
            refreshDiagnostics()
            shizukuProviderControl.refreshConnectionStatus()
        }
        ghifIntegration?.let { integration ->
            lifecycleScope.launch(Dispatchers.IO) { integration.onForeground() }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        pendingAudioExport?.let { pending ->
            outState.putString(STATE_EXPORT_SOURCE, pending.source.absolutePath)
            outState.putString(STATE_EXPORT_SHA256, pending.expectedSha256)
            outState.putLong(STATE_EXPORT_DATA_BYTES, pending.expectedDataBytes)
            outState.putInt(STATE_EXPORT_SAMPLE_RATE, pending.expectedSampleRateHz)
            outState.putInt(STATE_EXPORT_CHANNELS, pending.expectedChannelCount)
            outState.putLong(STATE_EXPORT_DURATION, pending.expectedDurationMillis)
            outState.putString(STATE_EXPORT_NAME, pending.suggestedName)
        }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        stopMonitoring()
        recordsJob?.cancel()
        super.onDestroy()
    }

    private fun requestCapturedAudioExport(record: HostRecording) {
        if (audioExportInProgress || pendingAudioExport != null) {
            importedAudioStatus = "Finish or cancel the current export before starting another."
            return
        }
        if (record.status !in setOf("COMPLETED", "RECOVERED")) {
            importedAudioStatus = "Only completed or verified recovered WAVs can be exported."
            return
        }
        if (record.status == "RECOVERED" && record.fileSha256.isNullOrBlank()) {
            importedAudioStatus = "Recovered WAV has no verified digest and cannot be exported."
            return
        }
        val expectedRoot = File(cacheDir, "verified-recordings").canonicalFile
        val candidate = record.cachedFile
        val source = candidate?.let { runCatching { it.canonicalFile }.getOrNull() }
        if (source == null || candidate.absoluteFile != source || source.parentFile != expectedRoot ||
            !source.isFile || !source.canRead() || !source.extension.equals("wav", ignoreCase = true)
        ) {
            importedAudioStatus = "The verified recording cache is missing or unsafe; no export was started."
            return
        }
        val duration = record.durationMillis
        if (duration == null || record.dataBytes <= 0L || record.sampleRate <= 0 || record.channelCount !in 1..2) {
            importedAudioStatus = "Recording metadata is incomplete; no export was started."
            return
        }
        val timestamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date(record.startedAtEpochMillis))
        val suggestedName = "recording-${timestamp}.wav"
        pendingAudioExport = PendingAudioExport(
            source = source,
            expectedSha256 = record.fileSha256,
            expectedDataBytes = record.dataBytes,
            expectedSampleRateHz = record.sampleRate,
            expectedChannelCount = record.channelCount,
            expectedDurationMillis = duration,
            suggestedName = suggestedName,
        )
        audioExportInProgress = true
        runCatching { exportAudioLauncher.launch(suggestedName) }.onFailure { failure ->
            pendingAudioExport = null
            audioExportInProgress = false
            importedAudioStatus = "Could not open the WAV destination picker: ${failure.message ?: "no document provider available"}"
        }
    }

    private fun requestImportedAudioExport(item: ImportedAudioItem) {
        if (audioExportInProgress || pendingAudioExport != null) {
            importedAudioStatus = "Finish or cancel the current export before starting another."
            return
        }
        audioExportInProgress = true
        lifecycleScope.launch {
            try {
                val source = importedAudioStore.fileFor(item.id)
                if (source == null) {
                    audioExportInProgress = false
                    importedAudioStatus = "Imported WAV failed integrity verification; no export was started."
                    return@launch
                }
                val suggestedName = "imported-audio-${item.id.take(8)}.wav"
                pendingAudioExport = PendingAudioExport(
                    source = source,
                    expectedSha256 = item.sha256,
                    expectedDataBytes = item.byteCount - 44L,
                    expectedSampleRateHz = item.sampleRateHz,
                    expectedChannelCount = item.channelCount,
                    expectedDurationMillis = item.durationMillis,
                    suggestedName = suggestedName,
                )
                runCatching { exportAudioLauncher.launch(suggestedName) }.onFailure { failure ->
                    pendingAudioExport = null
                    audioExportInProgress = false
                    importedAudioStatus = "Could not open the WAV destination picker: ${failure.message ?: "no document provider available"}"
                }
            } catch (cancelled: CancellationException) {
                audioExportInProgress = false
                throw cancelled
            } catch (failure: Exception) {
                audioExportInProgress = false
                importedAudioStatus = "Imported WAV could not be verified; no export was started."
            }
        }
    }

    private fun refreshRecords(filter: SdkRecordingFilter) {
        recordsJob?.cancel()
        recordsJob = lifecycleScope.launch {
            recorderSdk.observeLibraryRecordings(filter).collect { summaries ->
                callRecords = summaries.map(HostRecording::fromSdk)
            }
        }
    }

    private fun refreshPermissionState() {
        missingPermissions = recorderSdk.missingPermissions(SdkPermissionPurpose.CALL_STATE)
        captureStrategySnapshot = recorderSdk.captureStrategySnapshot()
    }

    private fun refreshDiagnostics() {
        captureStrategySnapshot = recorderSdk.captureStrategySnapshot()
        diagnosticsError = null
    }

    private fun startMonitoring() {
        if (!recorderSdk.hasCallStatePermission()) {
            permissionLauncher.launch(
                recorderSdk.permissionsFor(SdkPermissionPurpose.CALL_STATE).toTypedArray(),
            )
            return
        }

        monitorJob?.cancel()
        callEvents = emptyList()
        activeCallHandles = emptyMap()
        diagnosticsError = null
        monitorJob = lifecycleScope.launch {
            monitoring = true
            try {
                recorderSdk.observeCallEvents().collect { event ->
                    callEvents = (callEvents + event).takeLast(MAX_VISIBLE_EVENTS)
                    activeCallHandles = if (event.state == SdkCallState.OFFHOOK) {
                        activeCallHandles + (event.callHandle to event.observedAtEpochMillis)
                    } else {
                        activeCallHandles - event.callHandle
                    }
                }
            } catch (exception: Exception) {
                diagnosticsError = exception.message ?: "Call-state monitoring failed."
            } finally {
                monitoring = false
            }
        }
    }

    private fun stopMonitoring() {
        monitorJob?.cancel()
        monitorJob = null
        activeCallHandles = emptyMap()
        monitoring = false
    }

    private fun requestArmAutomaticRecording() {
        if (!recorderSdk.hasCallStatePermission()) {
            pendingAutomaticArm = true
            permissionLauncher.launch(
                recorderSdk.permissionsFor(SdkPermissionPurpose.CALL_STATE).toTypedArray(),
            )
            return
        }

        val selectedMode = recorderSdk.selectBestRecordingMode()
        if (selectedMode == null) {
            if (!recorderSdk.hasMicrophonePermission()) {
                pendingAutomaticArm = true
                permissionLauncher.launch(arrayOf(android.Manifest.permission.RECORD_AUDIO))
            } else {
                recorderCaptureStatus = "No eligible automatic capture strategy is available on this device/build."
            }
            return
        }
        if (!hasConsentFor(selectedMode)) {
            recorderCaptureStatus = "Confirm the separate consent for ${automaticModeLabel(selectedMode)} before arming."
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            pendingAutomaticMode = selectedMode
            pendingAutomaticNotification = true
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        launchAutomaticMonitoringService(selectedMode)
    }

    private fun launchAutomaticMonitoringService(mode: SdkRecordingMode) {
        val intent = recorderSdk.createArmAutomaticRecordingIntent(mode, hasConsentFor(mode))
        try {
            secureRecordingStateStore.setArmRequested(true)
            ContextCompat.startForegroundService(this, intent)
            automaticRecordingArmed = true
            recorderCaptureStatus = "Automatic ${automaticModeLabel(mode)} is being armed."
        } catch (exception: Exception) {
            secureRecordingStateStore.setArmRequested(false)
            automaticRecordingArmed = false
            recorderCaptureStatus = "Automatic recording could not start: ${exception.message}"
        }
    }

    private fun hasConsentFor(mode: SdkRecordingMode): Boolean = when (mode) {
        SdkRecordingMode.SPEAKERPHONE_MIC -> speakerphoneConsentConfirmed
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> shizukuConsentConfirmed
        else -> false
    }

    private fun consentProtectedCaptureActive(): Boolean =
        automaticRecordingArmed ||
            recorderCaptureStatus.startsWith("Recording") ||
            recorderCaptureStatus.startsWith("Starting") ||
            recorderCaptureStatus.startsWith("Finalizing") ||
            recorderCaptureStatus.startsWith("Preparing")

    private fun stopForConsentWithdrawal() {
        startService(recorderSdk.createStopRecordingIntent())
        automaticRecordingArmed = false
        secureRecordingStateStore.setArmRequested(false)
        recorderCaptureStatus = "Recording stopped because the applicable consent acknowledgement was withdrawn."
    }

    private fun automaticModeLabel(mode: SdkRecordingMode): String = when (mode) {
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> "Shizuku VOICE_CALL"
        SdkRecordingMode.SPEAKERPHONE_MIC -> "Speakerphone + MIC acoustic capture"
        else -> mode.name
    }

    private fun disarmAutomaticRecording() {
        startService(
            recorderSdk.createStopRecordingIntent(),
        )
        automaticRecordingArmed = false
        secureRecordingStateStore.setArmRequested(false)
        recorderCaptureStatus = "Automatic recording disabled."
    }

    private fun requestStartRecording() {
        if (!hasConsentFor(recorderSettings.recordingMode)) {
            recorderCaptureStatus = "Confirm the separate consent for ${recorderSettings.recordingMode.name} before recording."
            return
        }
        val microphoneStrategies = setOf(
            SdkRecordingMode.SPEAKERPHONE_MIC,
            SdkRecordingMode.OEM_VOICE_RECOGNITION,
            SdkRecordingMode.ACCESSIBILITY_VOICE_RECOGNITION,
        )
        if (recorderSettings.recordingMode in microphoneStrategies &&
            ContextCompat.checkSelfPermission(this, android.Manifest.permission.RECORD_AUDIO) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            pendingMicrophoneStart = true
            permissionLauncher.launch(arrayOf(android.Manifest.permission.RECORD_AUDIO))
            return
        }
        if (activeCallHandle() == null) {
            recorderCaptureStatus = "No active call is available. Start call-state monitoring and try again during a call."
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        launchRecordingForegroundService()
    }

    private fun launchRecordingForegroundService() {
        val callHandle = activeCallHandle() ?: run {
            recorderCaptureStatus = "No active call was detected."
            return
        }
        val intent = recorderSdk.createStartRecordingIntent(
            mode = recorderSettings.recordingMode,
            callHandle = callHandle,
            participantConsentConfirmed = hasConsentFor(recorderSettings.recordingMode),
        )
        ContextCompat.startForegroundService(this, intent)
    }

    private fun activeCallHandle(): SdkCallHandle? =
        activeCallHandles.maxByOrNull { it.value }?.key

    private fun stopRecording() {
        startService(
            recorderSdk.createStopRecordingIntent(),
        )
    }

    private companion object {
        const val MAX_VISIBLE_EVENTS = 40
    }
}

@Composable
private fun DiagnosticsScreen(
    missingPermissions: List<String>,
    callEvents: List<SdkCallEvent>,
    captureStrategySnapshot: CaptureStrategySnapshot,
    monitoring: Boolean,
    diagnosticsError: String?,
    recorderConnectionStatus: String,
    recorderCaptureStatus: String,
    audioInputDiagnostics: SdkAudioInputStatus,
    recorderConnected: Boolean,
    recorderActive: Boolean,
    activeCallHandleAvailable: Boolean,
    speakerphoneConsentConfirmed: Boolean,
    shizukuConsentConfirmed: Boolean,
    manualRecordingConsentConfirmed: Boolean,
    automaticRecordingArmed: Boolean,
    onSpeakerphoneConsentChanged: (Boolean) -> Unit,
    onShizukuConsentChanged: (Boolean) -> Unit,
    onArmAutomaticRecording: () -> Unit,
    onDisarmAutomaticRecording: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRefresh: () -> Unit,
    onStartMonitoring: () -> Unit,
    onStopMonitoring: () -> Unit,
    onConnectRecorder: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "SIM Call Recorder",
            style = MaterialTheme.typography.headlineMedium,
        )
        Text(
            text = if (recorderActive) "Device diagnostics · call-audio capture active" else "Device diagnostics · no call-audio capture",
            style = MaterialTheme.typography.bodyMedium,
        )
        OutlinedButton(
            onClick = {
                val report = buildPrivacySafeDiagnosticsReport(
                    generatedAtEpochMillis = System.currentTimeMillis(),
                    manufacturer = Build.MANUFACTURER,
                    model = Build.MODEL,
                    androidRelease = Build.VERSION.RELEASE,
                    apiLevel = Build.VERSION.SDK_INT,
                    buildDisplay = Build.DISPLAY,
                    securityPatch = Build.VERSION.SECURITY_PATCH,
                    missingPermissions = missingPermissions,
                    callEvents = callEvents.map {
                        DiagnosticCallEvent(it.state, it.observedAtEpochMillis)
                    },
                    captureStrategySnapshot = captureStrategySnapshot,
                    audioInputStatus = audioInputDiagnostics,
                    monitoring = monitoring,
                    recorderConnected = recorderConnected,
                    recorderActive = recorderActive,
                    automaticRecordingArmed = automaticRecordingArmed,
                )
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                context.startActivity(Intent.createChooser(shareIntent, "Share privacy-safe diagnostics"))
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("Export privacy-safe diagnostics")
        }

        DiagnosticCard(title = "Device profile") {
            DiagnosticLine("Manufacturer", Build.MANUFACTURER)
            DiagnosticLine("Model", Build.MODEL)
            DiagnosticLine(
                "Android",
                Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")",
            )
            DiagnosticLine("Build", Build.DISPLAY)
            DiagnosticLine(
                "Security patch",
                Build.VERSION.SECURITY_PATCH.ifBlank { "Unavailable" },
            )
        }

        DiagnosticCard(title = "Call-state monitoring") {
            if (missingPermissions.isNotEmpty()) {
                Text("Call-state permission is required to observe call transitions.")
                Button(onClick = onRequestPermissions) {
                    Text("Grant call-state permission")
                }
            } else if (callEvents.isEmpty()) {
                Text("No call-state transitions captured in this session.")
            } else {
                val latest = callEvents.maxByOrNull { it.observedAtEpochMillis }
                DiagnosticLine("Latest state", latest?.state?.name ?: "UNKNOWN")
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (monitoring) {
                OutlinedButton(onClick = onStopMonitoring) {
                    Text("Stop monitoring")
                }
            } else {
                Button(onClick = onStartMonitoring) {
                    Text("Start call-state monitoring")
                }
            }
            Text(
                "Call-state events are shown without SIM-slot or subscription identifiers. " +
                    "The SDK keeps routing details private and resolves opaque call handles internally.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        DiagnosticCard(title = "Recent call-state events") {
            if (callEvents.isEmpty()) {
                Text("No call-state transitions captured in this session.")
            } else {
                callEvents.asReversed().forEach { event ->
                    DiagnosticLine(
                        event.state.name,
                        formatTime(event.observedAtEpochMillis),
                    )
                }
            }
        }

        DiagnosticCard(title = "Available capture strategies") {
            if (captureStrategySnapshot.options.isEmpty()) {
                Text("No capture strategies were reported.")
            } else {
                captureStrategySnapshot.options.forEach { option ->
                    val availability = if (option.available) "available" else "unavailable"
                    val recommendation = if (option.recommended) " · recommended" else ""
                    DiagnosticLine(option.displayName, availability + recommendation)
                }
            }
            Text(
                "Strategy availability is not proof that cellular call audio is accessible or that both participants are recorded.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        DiagnosticCard(title = "Automatic best-available SIM-call recording") {
            Text(
                "Arm once from this visible screen before a call. The app selects Shizuku VOICE_CALL when its live " +
                    "UserService, shell UID and audio attribution are ready; otherwise it selects Speakerphone + MIC " +
                    "if microphone permission is granted. The selected mode stays fixed until you disarm. A Shizuku " +
                    "failure never downgrades to microphone capture. Re-arm after reboot or force-stop.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "Shizuku VOICE_CALL is privileged digital capture but still device-dependent. Speakerphone + MIC is " +
                    "acoustic capture and may miss the remote participant. Neither is marked two-way verified without device evidence.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Microphone input state: ${audioInputDiagnostics.name.replace("_", " ")}", style = MaterialTheme.typography.bodySmall)
            Text(
                "clientSilenced=false only means Android did not report framework silencing for this capture session; " +
                    "it does not prove that the remote participant is present in the recording.",
                style = MaterialTheme.typography.bodySmall,
            )
            if (automaticRecordingArmed) {
                OutlinedButton(onClick = onDisarmAutomaticRecording) {
                    Text("Disable automatic recording")
                }
            } else {
                Button(
                    onClick = onArmAutomaticRecording,
                    enabled = speakerphoneConsentConfirmed || shizukuConsentConfirmed,
                ) {
                    Text("Arm best available automatic recording")
                }
            }
        }

        DiagnosticCard(title = "Call-audio recording modes") {
            Text("Standard Android mode")
            Text(
                "Legacy Standard app-UID digital capture is unavailable for cellular-call audio and fails closed. " +
                    "The separate, explicitly armed Speakerphone + MIC mode is acoustic capture; it is not a guaranteed " +
                    "digital downlink and may be one-sided on some devices.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Advanced mode · Shizuku")
            Text("Connection: $recorderConnectionStatus")
            Text("Capture: $recorderCaptureStatus")
            DiagnosticLine("Call state", if (activeCallHandleAvailable) "OFFHOOK" else "No active call detected")
            androidx.compose.foundation.layout.Row {
                Checkbox(
                    checked = speakerphoneConsentConfirmed,
                    onCheckedChange = onSpeakerphoneConsentChanged,
                )
                Text(
                    "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent.",
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            androidx.compose.foundation.layout.Row {
                Checkbox(
                    checked = shizukuConsentConfirmed,
                    onCheckedChange = onShizukuConsentChanged,
                )
                Text(
                    "I am authorized to use privileged Shizuku call-audio capture and have obtained all required participant consent.",
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Button(onClick = onConnectRecorder) {
                Text("Connect / authorize Shizuku")
            }
            if (recorderActive) {
                OutlinedButton(onClick = onStopRecording) {
                    Text("Stop recording")
                }
            } else {
                Button(
                    onClick = onStartRecording,
                    enabled = recorderConnected &&
                        activeCallHandleAvailable &&
                        manualRecordingConsentConfirmed &&
                        !automaticRecordingArmed &&
                        !recorderCaptureStatus.startsWith("Preparing"),
                ) {
                    Text("Start visible call recording")
                }
            }
            Text(
                "This path requires Android 8.0+ and a running, explicitly authorized Shizuku/Sui server. " +
                    "Starting Shizuku through on-device Wireless Debugging requires Android 11+; Android 8–10 " +
                    "need root or computer-based ADB setup. It opens AudioSource.VOICE_CALL only inside the shell/root UserService. " +
                    "It does not switch on speakerphone or fall back to the microphone.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text(
                "The manual Start button below is for isolated strategy testing while the monitored SIM reports OFFHOOK. " +
                    "For hands-off per-call start, use the best-available automatic arm control above. A foreground " +
                    "notification stays visible and the service stops when that SIM returns to IDLE. A non-silent WAV " +
                    "is not proof that both parties were audible; OEM/modem behavior remains device-specific.",
                style = MaterialTheme.typography.bodySmall,
            )
        }

        DiagnosticCard(title = "Hardware validation") {
            Text("Automatic best-eligible capture can be armed explicitly; digital two-way support remains unverified until physical-device tests.")
            Text(
                "Robolectric verifies telephony listeners and recording policy. It cannot prove that a particular modem/audio HAL delivers both call directions.",
            )
            Text(
                "Two-way audio remains unverified until a lawful capture path is tested on that " +
                    "exact device and both independently spoken test phrases are audible in the output.",
            )
            OutlinedButton(onClick = onRefresh) {
                Text("Refresh SIM and audio inventory")
            }
        }

        if (diagnosticsError != null) {
            DiagnosticCard(title = "Diagnostic warning") {
                Text(diagnosticsError, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@Composable
private fun DiagnosticCard(
    title: String,
    content: @Composable () -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

@Composable
private fun DiagnosticLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium)
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun formatTime(epochMillis: Long): String =
    SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()).format(Date(epochMillis))
