package com.mojtaba.simcallrecorder.ui

import android.net.Uri
import android.os.Looper
import androidx.activity.compose.BackHandler
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mojtaba.simcallrecorder.HostRecording
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecordingFilter
import com.mojtaba.simcallrecorder.sdk.SdkRecorderSettings
import com.mojtaba.simcallrecorder.sdk.CaptureStrategySnapshot
import kotlinx.coroutines.Dispatchers
import com.mojtaba.simcallrecorder.library.ImportedAudioItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale

enum class RecorderDestination { RECORDINGS, IMPORTED_AUDIO, DIAGNOSTICS, SETTINGS, GHIF_ACCOUNT, PLAYER, IMPORTED_PLAYER }

@Composable
@androidx.media3.common.util.UnstableApi
internal fun RecorderRootScreen(
    records: List<HostRecording>,
    settings: SdkRecorderSettings,
    selectedRecord: HostRecording?,
    captureStrategySnapshot: CaptureStrategySnapshot,
    diagnosticsContent: @Composable () -> Unit,
    ghifAccountContent: (@Composable () -> Unit)? = null,
    onFilterChanged: (SdkRecordingFilter) -> Unit,
    onOpenRecord: (HostRecording) -> Unit,
    onDeleteRecord: (HostRecording) -> Unit,
    onExportRecord: (HostRecording) -> Unit = {},
    onStorageLimitChanged: (Int) -> Unit,
    onRecordingModeChanged: (SdkRecordingMode) -> Unit,
    onRequestMicrophonePermission: () -> Unit,
    importedAudioItems: List<ImportedAudioItem>,
    selectedImportedAudio: ImportedAudioItem?,
    selectedImportedAudioFile: File?,
    importedAudioStatus: String?,
    onImportAudio: () -> Unit,
    onOpenImportedAudio: (ImportedAudioItem) -> Unit,
    onDeleteImportedAudio: (ImportedAudioItem) -> Unit,
    onExportImportedAudio: (ImportedAudioItem) -> Unit = {},
    automaticRecordingArmed: Boolean = false,
    recorderActive: Boolean = false,
    automaticRecordingStatus: String? = null,
    speakerphoneConsentConfirmed: Boolean = false,
    shizukuConsentConfirmed: Boolean = false,
    onSpeakerphoneConsentChanged: (Boolean) -> Unit = {},
    onShizukuConsentChanged: (Boolean) -> Unit = {},
    onArmAutomaticRecording: () -> Unit = {},
    onDisarmAutomaticRecording: () -> Unit = {},
    simpleDebugExperience: Boolean = false,
) {
    var destination by remember { mutableStateOf(RecorderDestination.RECORDINGS) }
    BackHandler(enabled = destination == RecorderDestination.IMPORTED_PLAYER) {
        destination = RecorderDestination.IMPORTED_AUDIO
    }
    BackHandler(enabled = simpleDebugExperience && destination in setOf(RecorderDestination.DIAGNOSTICS, RecorderDestination.SETTINGS, RecorderDestination.GHIF_ACCOUNT, RecorderDestination.IMPORTED_AUDIO)) {
        destination = RecorderDestination.RECORDINGS
    }
    BackHandler(enabled = simpleDebugExperience && destination == RecorderDestination.PLAYER) {
        destination = RecorderDestination.RECORDINGS
    }
    Scaffold(
        topBar = {
            if (simpleDebugExperience && destination != RecorderDestination.RECORDINGS && destination != RecorderDestination.PLAYER && destination != RecorderDestination.IMPORTED_PLAYER) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { destination = RecorderDestination.RECORDINGS }) { Text("← Back") }
                }
            }
        },
        bottomBar = {
            if (!simpleDebugExperience && destination != RecorderDestination.PLAYER && destination != RecorderDestination.IMPORTED_PLAYER) {
                NavigationBar {
                    NavigationBarItem(
                        selected = destination == RecorderDestination.RECORDINGS,
                        onClick = { destination = RecorderDestination.RECORDINGS },
                        icon = {},
                        label = { Text("Recordings") },
                    )
                    NavigationBarItem(
                        selected = destination == RecorderDestination.IMPORTED_AUDIO,
                        onClick = { destination = RecorderDestination.IMPORTED_AUDIO },
                        icon = {},
                        label = { Text("Imported") },
                    )
                    NavigationBarItem(
                        selected = destination == RecorderDestination.DIAGNOSTICS,
                        onClick = { destination = RecorderDestination.DIAGNOSTICS },
                        icon = {},
                        label = { Text("Diagnostics") },
                    )
                    NavigationBarItem(
                        selected = destination == RecorderDestination.SETTINGS,
                        onClick = { destination = RecorderDestination.SETTINGS },
                        icon = {},
                        label = { Text("Settings") },
                    )
                    if (ghifAccountContent != null) {
                        NavigationBarItem(
                            selected = destination == RecorderDestination.GHIF_ACCOUNT,
                            onClick = { destination = RecorderDestination.GHIF_ACCOUNT },
                            icon = {},
                            label = { Text("Ghif Account") },
                        )
                    }
                }
            }
        },
    ) { insets ->
        Surface(Modifier.fillMaxSize().padding(insets)) {
            when (destination) {
                RecorderDestination.RECORDINGS -> RecordingsListScreen(
                    records = records,
                    status = importedAudioStatus,
                    onFilterChanged = onFilterChanged,
                    onOpenRecord = {
                        onOpenRecord(it)
                        destination = RecorderDestination.PLAYER
                    },
                    onExport = onExportRecord,
                    captureStrategySnapshot = captureStrategySnapshot,
                    automaticRecordingArmed = automaticRecordingArmed,
                    recorderActive = recorderActive,
                    automaticRecordingStatus = automaticRecordingStatus,
                    speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
                    shizukuConsentConfirmed = shizukuConsentConfirmed,
                    onSpeakerphoneConsentChanged = onSpeakerphoneConsentChanged,
                    onShizukuConsentChanged = onShizukuConsentChanged,
                    onArmAutomaticRecording = onArmAutomaticRecording,
                    onDisarmAutomaticRecording = onDisarmAutomaticRecording,
                    onOpenDiagnostics = { destination = RecorderDestination.DIAGNOSTICS },
                    onOpenSettings = { destination = RecorderDestination.SETTINGS },
                    onOpenImportedAudio = { destination = RecorderDestination.IMPORTED_AUDIO },
                    onDeleteRecord = onDeleteRecord,
                    simpleDebugExperience = simpleDebugExperience,
                )
                RecorderDestination.IMPORTED_AUDIO -> ImportedAudioLibraryScreen(
                    items = importedAudioItems,
                    status = importedAudioStatus,
                    onImport = onImportAudio,
                    onOpen = { item ->
                        onOpenImportedAudio(item)
                        destination = RecorderDestination.IMPORTED_PLAYER
                    },
                    onDelete = onDeleteImportedAudio,
                    onExport = onExportImportedAudio,
                )
                RecorderDestination.IMPORTED_PLAYER -> {
                    val item = selectedImportedAudio
                    val file = selectedImportedAudioFile
                    if (item == null) {
                        Column(Modifier.padding(24.dp)) {
                            Text("No imported audio selected.")
                            Button(onClick = { destination = RecorderDestination.IMPORTED_AUDIO }) {
                                Text("Back to imported audio")
                            }
                        }
                    } else if (file == null) {
                        Column(Modifier.padding(24.dp)) {
                            Text("Verifying imported audio…")
                        }
                    } else {
                        ImportedAudioPlayerScreen(
                            item = item,
                            file = file,
                            onBack = { destination = RecorderDestination.IMPORTED_AUDIO },
                            onDelete = {
                                onDeleteImportedAudio(item)
                                destination = RecorderDestination.IMPORTED_AUDIO
                            },
                            onExport = { onExportImportedAudio(item) },
                            exportStatus = importedAudioStatus,
                        )
                    }
                }
                RecorderDestination.DIAGNOSTICS -> diagnosticsContent()
                RecorderDestination.GHIF_ACCOUNT -> ghifAccountContent?.invoke() ?: RecorderSettingsScreen(
                    settings = settings,
                    captureStrategySnapshot = captureStrategySnapshot,
                    onStorageLimitChanged = onStorageLimitChanged,
                    onRecordingModeChanged = onRecordingModeChanged,
                    onRequestMicrophonePermission = onRequestMicrophonePermission,
                )
                RecorderDestination.SETTINGS -> RecorderSettingsScreen(
                    settings = settings,
                    captureStrategySnapshot = captureStrategySnapshot,
                    onStorageLimitChanged = onStorageLimitChanged,
                    onRecordingModeChanged = onRecordingModeChanged,
                    onRequestMicrophonePermission = onRequestMicrophonePermission,
                )
                RecorderDestination.PLAYER -> {
                    val record = selectedRecord
                    if (record == null) {
                        Column(Modifier.padding(24.dp)) {
                            Text("No recording selected.")
                            Button(onClick = { destination = RecorderDestination.RECORDINGS }) {
                                Text("Back to recordings")
                            }
                        }
                    } else {
                        RecordingPlayerScreen(
                            record = record,
                            onBack = { destination = RecorderDestination.RECORDINGS },
                            onExport = { onExportRecord(record) },
                            exportStatus = importedAudioStatus,
                            showExport = !simpleDebugExperience,
                            simpleDebugExperience = simpleDebugExperience,
                            onDelete = {
                                onDeleteRecord(record)
                                destination = RecorderDestination.RECORDINGS
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun RecordingsListScreen(
    records: List<HostRecording>,
    status: String? = null,
    onFilterChanged: (SdkRecordingFilter) -> Unit,
    onOpenRecord: (HostRecording) -> Unit,
    onExport: (HostRecording) -> Unit = {},
    captureStrategySnapshot: CaptureStrategySnapshot = CaptureStrategySnapshot(),
    automaticRecordingArmed: Boolean = false,
    recorderActive: Boolean = false,
    automaticRecordingStatus: String? = null,
    speakerphoneConsentConfirmed: Boolean = false,
    shizukuConsentConfirmed: Boolean = false,
    onSpeakerphoneConsentChanged: (Boolean) -> Unit = {},
    onShizukuConsentChanged: (Boolean) -> Unit = {},
    onArmAutomaticRecording: () -> Unit = {},
    onDisarmAutomaticRecording: () -> Unit = {},
    onOpenDiagnostics: () -> Unit = {},
    simpleDebugExperience: Boolean = false,
    onDeleteRecord: (HostRecording) -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenImportedAudio: () -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var dateText by remember { mutableStateOf("") }
    var oldestFirst by remember { mutableStateOf(false) }
    var toolsExpanded by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<HostRecording?>(null) }

    fun updateFilter(newQuery: String = query, newDate: String = dateText) {
        val parsedDate = runCatching { LocalDate.parse(newDate, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
        val from = parsedDate?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        val to = parsedDate?.plusDays(1)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        onFilterChanged(
            SdkRecordingFilter(
                fromEpochMillis = from,
                toEpochMillisExclusive = to,
                query = newQuery,
            ),
        )
    }

    val sortedRecords = if (oldestFirst) {
        records.sortedBy { it.startedAtEpochMillis }
    } else {
        records.sortedByDescending { it.startedAtEpochMillis }
    }

    if (simpleDebugExperience) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Recordings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Box {
                    TextButton(onClick = { toolsExpanded = true }, modifier = Modifier.testTag("debug-tools-menu")) { Text("More") }
                    DropdownMenu(expanded = toolsExpanded, onDismissRequest = { toolsExpanded = false }) {
                        DropdownMenuItem(text = { Text("Diagnostics") }, onClick = { toolsExpanded = false; onOpenDiagnostics() })
                        DropdownMenuItem(text = { Text("Settings") }, onClick = { toolsExpanded = false; onOpenSettings() })
                        DropdownMenuItem(text = { Text("Imported audio") }, onClick = { toolsExpanded = false; onOpenImportedAudio() })
                    }
                }
            }
            AutomaticRecordingSetupCard(
                captureStrategySnapshot = captureStrategySnapshot,
                automaticRecordingArmed = automaticRecordingArmed,
                recorderActive = recorderActive,
                status = automaticRecordingStatus,
                speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
                shizukuConsentConfirmed = shizukuConsentConfirmed,
                onSpeakerphoneConsentChanged = onSpeakerphoneConsentChanged,
                onShizukuConsentChanged = onShizukuConsentChanged,
                onArm = onArmAutomaticRecording,
                onDisarm = onDisarmAutomaticRecording,
                onOpenDiagnostics = onOpenDiagnostics,
                simpleDebugExperience = true,
            )
            Text("Your recordings", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (records.isEmpty()) {
                Column(Modifier.fillMaxWidth().weight(1f).padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("No recordings yet", style = MaterialTheme.typography.titleMedium)
                    Text("When a supported call is recorded, it will appear here.", style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f).testTag("recordings-list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(records.sortedByDescending { it.startedAtEpochMillis }, key = { it.id }) { record ->
                        SimpleRecordingListItem(record, onPlay = { onOpenRecord(record) }, onDelete = { pendingDelete = record })
                    }
                }
            }
        }
        pendingDelete?.let { record ->
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                title = { Text("Delete recording?") },
                text = { Text("This recording will be permanently deleted from this device.") },
                confirmButton = {
                    TextButton(
                        onClick = { pendingDelete = null; onDeleteRecord(record) },
                        modifier = Modifier.testTag("confirm-record-delete"),
                    ) { Text("Delete") }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }, modifier = Modifier.testTag("cancel-record-delete")) { Text("Cancel") }
                },
            )
        }
        return
    }

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Recordings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        AutomaticRecordingSetupCard(
            captureStrategySnapshot = captureStrategySnapshot,
            automaticRecordingArmed = automaticRecordingArmed,
            recorderActive = recorderActive,
            status = automaticRecordingStatus,
            speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
            shizukuConsentConfirmed = shizukuConsentConfirmed,
            onSpeakerphoneConsentChanged = onSpeakerphoneConsentChanged,
            onShizukuConsentChanged = onShizukuConsentChanged,
            onArm = onArmAutomaticRecording,
            onDisarm = onDisarmAutomaticRecording,
            onOpenDiagnostics = onOpenDiagnostics,
        )
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                updateFilter(newQuery = it)
            },
            modifier = Modifier.fillMaxWidth().testTag("recordings-search"),
            label = { Text("Search recording or mode") },
            singleLine = true,
        )
        OutlinedTextField(
            value = dateText,
            onValueChange = {
                dateText = it
                updateFilter(newDate = it)
            },
            modifier = Modifier.fillMaxWidth().testTag("recordings-date-filter"),
            label = { Text("Date (YYYY-MM-DD)") },
            singleLine = true,
        )
        TextButton(
            onClick = { oldestFirst = !oldestFirst },
            modifier = Modifier.testTag("recordings-sort"),
        ) { Text(if (oldestFirst) "Oldest first" else "Newest first") }
        if (sortedRecords.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(vertical = 32.dp)) {
                Text("No recordings yet", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Completed recordings appear here. Interrupted and failed sessions remain visible with their status.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxSize().testTag("recordings-list"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(sortedRecords, key = { it.id }) { record ->
                    RecordingListItem(record, onClick = { onOpenRecord(record) }, onExport = { onExport(record) })
                }
            }
        }
    }
}

@Composable
private fun AutomaticRecordingSetupCard(
    captureStrategySnapshot: CaptureStrategySnapshot,
    automaticRecordingArmed: Boolean,
    recorderActive: Boolean,
    status: String?,
    speakerphoneConsentConfirmed: Boolean,
    shizukuConsentConfirmed: Boolean,
    onSpeakerphoneConsentChanged: (Boolean) -> Unit,
    onShizukuConsentChanged: (Boolean) -> Unit,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    simpleDebugExperience: Boolean = false,
) {
    if (simpleDebugExperience) {
        SimpleAutomaticRecordingCard(
            captureStrategySnapshot = captureStrategySnapshot,
            automaticRecordingArmed = automaticRecordingArmed,
            recorderActive = recorderActive,
            status = status,
            speakerphoneConsentConfirmed = speakerphoneConsentConfirmed,
            shizukuConsentConfirmed = shizukuConsentConfirmed,
            onSpeakerphoneConsentChanged = onSpeakerphoneConsentChanged,
            onShizukuConsentChanged = onShizukuConsentChanged,
            onArm = onArm,
            onDisarm = onDisarm,
            onOpenDiagnostics = onOpenDiagnostics,
        )
        return
    }
    var expanded by remember { mutableStateOf(false) }
    val recommendedOption = captureStrategySnapshot.options.firstOrNull { option ->
        option.available && option.recommended &&
            (option.mode == SdkRecordingMode.PRIVILEGED_CALL_AUDIO ||
                option.mode == SdkRecordingMode.SPEAKERPHONE_MIC)
    }
    val recommendedMode = recommendedOption?.mode
    val consentConfirmed = when (recommendedMode) {
        SdkRecordingMode.SPEAKERPHONE_MIC -> speakerphoneConsentConfirmed
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> shizukuConsentConfirmed
        else -> false
    }
    val methodLabel = when (recommendedMode) {
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> "Shizuku call audio"
        SdkRecordingMode.SPEAKERPHONE_MIC -> "Speakerphone + microphone"
        else -> null
    }
    val methodDescription = when (recommendedMode) {
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO ->
            "Digital call audio; availability and routing vary by device and Android build."
        SdkRecordingMode.SPEAKERPHONE_MIC ->
            "Speaker + microphone acoustic capture; it may miss or distort the other participant."
        else -> null
    }
    val consentLabel = when (recommendedMode) {
        SdkRecordingMode.SPEAKERPHONE_MIC ->
            "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent."
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO ->
            "I am authorized to use privileged Shizuku call-audio capture and have obtained all required participant consent."
        else -> null
    }
    val primaryLabel = when {
        automaticRecordingArmed -> "Disable"
        recommendedMode == null -> "Continue"
        consentConfirmed -> "Enable"
        expanded -> "Enable"
        else -> "Review"
    }
    val primaryEnabled = when {
        automaticRecordingArmed -> true
        recorderActive -> false
        recommendedMode == null -> true
        consentConfirmed -> true
        expanded -> false
        else -> true
    }
    val statusLine = when {
        automaticRecordingArmed && recorderActive -> "Enabled · recording active or finalizing"
        automaticRecordingArmed -> "Enabled · monitoring armed"
        recorderActive -> "A recording is active or finalizing"
        methodLabel != null -> "Off · $methodLabel"
        else -> "Off · setup needed"
    }
    val primaryAction: () -> Unit = when {
        automaticRecordingArmed -> onDisarm
        recommendedMode == null -> onArm
        consentConfirmed -> onArm
        expanded -> onArm
        else -> ({ expanded = true })
    }

    Card(
        modifier = Modifier.fillMaxWidth().testTag("automatic-recording-card"),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text("Automatic recording", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text(
                        statusLine,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Button(
                    onClick = primaryAction,
                    enabled = primaryEnabled,
                    modifier = Modifier.testTag(
                        if (automaticRecordingArmed) "automatic-recording-disable" else "automatic-recording-enable",
                    ),
                ) {
                    Text(primaryLabel)
                }
                TextButton(
                    onClick = {
                        if (recommendedMode == null) onOpenDiagnostics() else expanded = !expanded
                    },
                    modifier = Modifier.testTag(
                        if (recommendedMode == null) "automatic-recording-advanced" else "automatic-recording-details",
                    ),
                ) {
                    Text(
                        when {
                            recommendedMode == null -> "Advanced"
                            expanded -> "Hide"
                            else -> "Details"
                        },
                    )
                }
            }
            status?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }

            if (expanded && recommendedMode != null && methodDescription != null && consentLabel != null) {
                Text("Recommended method: $methodLabel", style = MaterialTheme.typography.titleSmall)
                Text(
                    methodDescription,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = consentConfirmed,
                        onCheckedChange = { confirmed ->
                            when (recommendedMode) {
                                SdkRecordingMode.SPEAKERPHONE_MIC -> onSpeakerphoneConsentChanged(confirmed)
                                SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> onShizukuConsentChanged(confirmed)
                                else -> Unit
                            }
                        },
                        modifier = Modifier.testTag("automatic-recording-consent"),
                    )
                    Text(consentLabel, style = MaterialTheme.typography.bodySmall)
                }
                Text(
                    "Arming does not guarantee that both sides of a call are recorded.",
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(
                    onClick = onOpenDiagnostics,
                    modifier = Modifier.testTag("automatic-recording-advanced"),
                ) {
                    Text("Advanced setup")
                }
            }
        }
    }
}


@Composable
private fun SimpleAutomaticRecordingCard(
    captureStrategySnapshot: CaptureStrategySnapshot,
    automaticRecordingArmed: Boolean,
    recorderActive: Boolean,
    status: String?,
    speakerphoneConsentConfirmed: Boolean,
    shizukuConsentConfirmed: Boolean,
    onSpeakerphoneConsentChanged: (Boolean) -> Unit,
    onShizukuConsentChanged: (Boolean) -> Unit,
    onArm: () -> Unit,
    onDisarm: () -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    val recommendedMode = captureStrategySnapshot.options.firstOrNull { option ->
        option.available && option.recommended &&
            (option.mode == SdkRecordingMode.PRIVILEGED_CALL_AUDIO || option.mode == SdkRecordingMode.SPEAKERPHONE_MIC)
    }?.mode
    val consentConfirmed = when (recommendedMode) {
        SdkRecordingMode.SPEAKERPHONE_MIC -> speakerphoneConsentConfirmed
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> shizukuConsentConfirmed
        else -> false
    }
    val consentLabel = when (recommendedMode) {
        SdkRecordingMode.SPEAKERPHONE_MIC -> "I am authorized to use Speakerphone + MIC acoustic recording and have obtained all required participant consent."
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> "I am authorized to use privileged Shizuku call-audio capture and have obtained all required participant consent."
        else -> null
    }
    val methodLabel = when (recommendedMode) {
        SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> "Shizuku call audio"
        SdkRecordingMode.SPEAKERPHONE_MIC -> "Speakerphone + microphone"
        else -> null
    }
    val statusLine = when {
        recorderActive -> "Recording in progress"
        automaticRecordingArmed -> "On · waiting for a call"
        recommendedMode == null -> "Needs setup"
        else -> "Off"
    }
    val statusNeedsAttention = status?.let {
        val normalized = it.lowercase(Locale.ROOT)
        listOf("error", "denied", "required", "failed", "unavailable", "interrupted").any { marker -> normalized.contains(marker) }
    } == true
    Card(modifier = Modifier.fillMaxWidth().testTag("automatic-recording-card")) {
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Automatic recording", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(statusLine, style = MaterialTheme.typography.bodyMedium)
                }
                Switch(
                    checked = automaticRecordingArmed,
                    onCheckedChange = { enabled -> if (enabled) onArm() else onDisarm() },
                    enabled = if (automaticRecordingArmed) true else !recorderActive && (recommendedMode == null || consentConfirmed),
                    modifier = Modifier.testTag("automatic-recording-switch"),
                )
            }
            if (methodLabel != null) Text("Method: " + methodLabel, style = MaterialTheme.typography.bodySmall)
            if (!automaticRecordingArmed && consentLabel != null && !consentConfirmed) {
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Checkbox(
                        checked = false,
                        onCheckedChange = { confirmed ->
                            when (recommendedMode) {
                                SdkRecordingMode.SPEAKERPHONE_MIC -> onSpeakerphoneConsentChanged(confirmed)
                                SdkRecordingMode.PRIVILEGED_CALL_AUDIO -> onShizukuConsentChanged(confirmed)
                                else -> Unit
                            }
                        },
                        modifier = Modifier.testTag("automatic-recording-consent"),
                    )
                    Text(consentLabel, style = MaterialTheme.typography.bodySmall)
                }
            }
            if (recommendedMode == SdkRecordingMode.SPEAKERPHONE_MIC) {
                Text("Speakerphone capture is acoustic and may miss or distort the other participant.", style = MaterialTheme.typography.bodySmall)
            } else if (recommendedMode == SdkRecordingMode.PRIVILEGED_CALL_AUDIO) {
                Text("Call-audio access depends on Shizuku and device support; two-way audio is not guaranteed.", style = MaterialTheme.typography.bodySmall)
            }
            if (recommendedMode == null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Enable to check the required permissions and device setup.", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onOpenDiagnostics, modifier = Modifier.testTag("automatic-recording-advanced")) { Text("Fix") }
                }
            }
            if (statusNeedsAttention) {
                Text(status.orEmpty(), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun SimpleRecordingListItem(record: HostRecording, onPlay: () -> Unit, onDelete: () -> Unit) {
    val playable = record.status == "COMPLETED" || (record.status == "RECOVERED" && !record.fileSha256.isNullOrBlank())
    val deletable = record.status !in setOf("RECORDING", "FINALIZING")
    Card(modifier = Modifier.fillMaxWidth().testTag("record-list-item-" + record.id)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Call recording", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(formatRecordDate(record.startedAtEpochMillis) + " · " + formatDuration(record.durationMillis ?: 0L), style = MaterialTheme.typography.bodySmall)
            if (!playable) {
                Text(
                    if (record.status == "RECORDING" || record.status == "FINALIZING") "Recording in progress" else "This recording is unavailable",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = onPlay, enabled = playable, modifier = Modifier.testTag("simple-record-play-" + record.id)) { Text("Play") }
                TextButton(onClick = onDelete, enabled = deletable, modifier = Modifier.testTag("simple-record-delete-" + record.id)) { Text("Delete") }
            }
        }
    }
}

@Composable
private fun RecordingListItem(record: HostRecording, onClick: () -> Unit, onExport: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("record-list-item-${record.id}"),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (record.recordingMode == "EXTERNAL_PROVIDER") "External provider" else "Call recording",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(record.status, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                record.displayName,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Text(formatRecordDate(record.startedAtEpochMillis), style = MaterialTheme.typography.bodySmall)
            Text(
                "${record.recordingMode} · ${record.audioSource} · ${formatDuration(record.durationMillis ?: 0L)}",
                style = MaterialTheme.typography.bodySmall,
            )
            if (record.isSilent == true) {
                Text("No usable audio signal detected", color = MaterialTheme.colorScheme.error)
            }
            if (record.status in setOf("COMPLETED", "RECOVERED") &&
                record.fileSha256?.matches(Regex("[0-9a-f]{64}")) == true
            ) {
                OutlinedButton(onClick = onExport) { Text("Export WAV") }
            }
        }
    }
}

@Composable
internal fun RecordingPlayerScreen(
    record: HostRecording,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit = {},
    exportStatus: String? = null,
    showExport: Boolean = true,
    simpleDebugExperience: Boolean = false,
) {
    val file = remember(record.filePath) { File(record.filePath) }
    val unavailable = record.status !in setOf("COMPLETED", "RECOVERED") ||
        !file.isFile || !file.canRead() ||
        (record.status == "RECOVERED" && record.fileSha256.isNullOrBlank())

    if (unavailable) {
        RecordingUnavailableContent(record, onBack, onDelete, simpleDebugExperience)
    } else {
        RecordingIntegrityGate(record, file, onBack, onDelete, onExport, exportStatus, showExport, simpleDebugExperience)
    }
}

private enum class RecordingIntegrityState {
    CHECKING,
    VERIFIED,
    FAILED,
}

@Composable
private fun RecordingUnavailableContent(
    record: HostRecording,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    simpleDebugExperience: Boolean = false,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Recording unavailable", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (record.status == "RECORDING") {
                "This recording is still active. Stop capture before removing it."
            } else {
                "This session is ${record.status.lowercase(Locale.ROOT)} or its private WAV file is missing."
            },
        )
        Text("${record.recordingMode} · ${record.audioSource} · ${record.channelCount} channel(s)")
        record.failureReason?.takeIf { it.isNotBlank() }?.let { reason ->
            Text("Failure reason", style = MaterialTheme.typography.titleSmall)
            Text(reason, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        if (record.captureProfile != null || record.captureDiagnostics != null || record.fallbackReason != null) {
            HorizontalDivider()
            Text("Capture diagnostics", style = MaterialTheme.typography.titleMedium)
            record.captureProfile?.let {
                Text("Device profile", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            record.fallbackReason?.let {
                Text("Fallback reason", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            record.captureDiagnostics?.let {
                Text("Capture strategy and diagnostics", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "These diagnostics describe the selected input and do not prove that both call participants were captured.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        RecordingQualityDetails(record)
        Button(onClick = onBack) { Text("Back") }
        if (!simpleDebugExperience) {
            OutlinedButton(
                onClick = onDelete,
                enabled = record.status != "RECORDING",
            ) { Text("Remove record") }
        }
    }
}

@Composable
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private fun RecordingIntegrityGate(
    record: HostRecording,
    file: File,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    exportStatus: String?,
    showExport: Boolean,
    simpleDebugExperience: Boolean,
) {
    val expectedSha256 = record.fileSha256
    var integrityState by remember(file.absolutePath, expectedSha256) {
        mutableStateOf(
            if (expectedSha256 == null) RecordingIntegrityState.VERIFIED
            else RecordingIntegrityState.CHECKING,
        )
    }

    LaunchedEffect(file.absolutePath, expectedSha256) {
        if (expectedSha256 != null) {
            val actualSha256 = runCatching { withContext(Dispatchers.IO) { sha256File(file) } }.getOrNull()
            integrityState = if (actualSha256 == expectedSha256) {
                RecordingIntegrityState.VERIFIED
            } else {
                RecordingIntegrityState.FAILED
            }
        }
    }

    when (integrityState) {
        RecordingIntegrityState.CHECKING -> RecordingIntegrityPendingContent(onBack)
        RecordingIntegrityState.FAILED -> RecordingIntegrityFailedContent(onBack)
        RecordingIntegrityState.VERIFIED -> RecordingPlayerContent(
            record = record,
            file = file,
            onBack = onBack,
            onDelete = onDelete,
            onExport = onExport,
            exportStatus = exportStatus,
            showExport = showExport,
            simpleDebugExperience = simpleDebugExperience,
        )
    }
}

@Composable
private fun RecordingIntegrityPendingContent(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Verifying recording file…", style = MaterialTheme.typography.headlineSmall)
        Text("The WAV is checked against its finalized digest before playback.")
        Button(onClick = onBack) { Text("Back") }
    }
}

@Composable
private fun RecordingIntegrityFailedContent(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            "Recording integrity check failed",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.error,
        )
        Text("The private WAV no longer matches its finalized SHA-256. Playback is disabled to avoid presenting corrupted audio.")
        Button(onClick = onBack) { Text("Back") }
    }
}

@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private fun buildRecordingPlayer(context: android.content.Context): ExoPlayer =
    ExoPlayer.Builder(context)
        .setLooper(Looper.getMainLooper())
        .build()

@Composable
@androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
private fun RecordingPlayerContent(
    record: HostRecording,
    file: File,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    exportStatus: String?,
    showExport: Boolean,
    simpleDebugExperience: Boolean,
) {
    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        buildRecordingPlayer(context)
    }
    LaunchedEffect(player, file.absolutePath) {
        withContext(Dispatchers.Main.immediate) {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
        }
    }
    var playing by remember(player) { mutableStateOf(false) }
    var position by remember(player) { mutableFloatStateOf(0f) }
    var duration by remember(player) { mutableFloatStateOf(1f) }
    var error by remember(player) { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playing = isPlaying
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) duration = player.duration.coerceAtLeast(1L).toFloat()
            }
            override fun onPlayerError(playbackException: androidx.media3.common.PlaybackException) {
                error = playbackException.message ?: "Playback failed."
            }
        }
        check(Looper.myLooper() == player.applicationLooper) {
            "Playback player listeners must be managed on the player application looper."
        }
        player.addListener(listener)
        onDispose {
            check(Looper.myLooper() == player.applicationLooper) {
                "Playback player must be released on its application looper."
            }
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            val (currentPosition, playerDuration) = withContext(Dispatchers.Main.immediate) {
                player.currentPosition to player.duration
            }
            position = currentPosition.toFloat().coerceIn(0f, duration)
            if (playerDuration > 0L) duration = playerDuration.toFloat()
            delay(250L)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back to recordings") }
        if (simpleDebugExperience) {
            Text("Call recording", style = MaterialTheme.typography.headlineMedium)
            Text(formatRecordDate(record.startedAtEpochMillis))
            Text(formatDuration(record.durationMillis ?: 0L))
        } else {
            Text("Recording details", style = MaterialTheme.typography.headlineMedium)
            Text(file.name, style = MaterialTheme.typography.titleMedium)
            Text(
                (if (record.recordingMode == "EXTERNAL_PROVIDER") "External provider" else "Call recording") +
                    " · ${formatRecordDate(record.startedAtEpochMillis)}",
            )
            Text("${record.recordingMode} · ${record.audioSource} · ${record.channelCount} channel(s)")
            Text("Duration: ${formatDuration(record.durationMillis ?: 0L)}")
        }
        if (!simpleDebugExperience && record.status == "RECOVERED") {
            Text(
                "Recovered after interruption · WAV integrity verified",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (!simpleDebugExperience && record.isSilent == true) Text("Digital silence detected", color = MaterialTheme.colorScheme.error)
        if (!simpleDebugExperience) RecordingQualityDetails(record)
        if (!simpleDebugExperience && (record.captureProfile != null || record.captureDiagnostics != null || record.fallbackReason != null)) {
            HorizontalDivider()
            Text("Capture evidence", style = MaterialTheme.typography.titleLarge)
            record.captureProfile?.let {
                Text("Device profile", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            record.fallbackReason?.let {
                Text("Fallback reason", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            record.captureDiagnostics?.let {
                Text("Capture strategy and diagnostics", style = MaterialTheme.typography.labelLarge)
                Text(it, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Framework diagnostics describe the selected input session; they do not prove that the remote participant was captured.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        HorizontalDivider()
        Text("Playback", style = MaterialTheme.typography.titleLarge)
        if (showExport) {
            exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            OutlinedButton(onClick = onExport) { Text("Export WAV") }
        }
        Button(onClick = { if (player.isPlaying) player.pause() else player.play() }) {
            Text(if (playing) "Pause" else "Play")
        }
        Slider(
            value = position.coerceIn(0f, duration),
            onValueChange = { position = it },
            onValueChangeFinished = { player.seekTo(position.toLong()) },
            valueRange = 0f..duration.coerceAtLeast(1f),
            modifier = Modifier.testTag("player-progress"),
        )
        Text("${formatDuration(position.toLong())} / ${formatDuration(duration.toLong())}")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (!simpleDebugExperience) OutlinedButton(onClick = onDelete) { Text("Delete recording") }
    }
}

@Composable
fun RecorderSettingsScreen(
    settings: SdkRecorderSettings,
    captureStrategySnapshot: CaptureStrategySnapshot,
    onStorageLimitChanged: (Int) -> Unit,
    onRecordingModeChanged: (SdkRecordingMode) -> Unit,
    onRequestMicrophonePermission: () -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Capture strategy matrix", style = MaterialTheme.typography.titleMedium)
        val context = LocalContext.current
        val microphoneGranted = captureStrategySnapshot.microphonePermissionGranted
        val options = captureStrategySnapshot.options
        val recommendedMode = options.firstOrNull { it.recommended }?.mode
        Text(
            "Device: ${Build.MANUFACTURER} ${Build.MODEL} · Android API ${Build.VERSION.SDK_INT}",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!microphoneGranted) {
            Button(
                onClick = onRequestMicrophonePermission,
                modifier = Modifier.fillMaxWidth().testTag("capture-request-microphone"),
            ) {
                Text("Grant microphone permission")
            }
        }
        if (recommendedMode != null) {
            Button(
                onClick = { onRecordingModeChanged(recommendedMode) },
                modifier = Modifier.fillMaxWidth().testTag("capture-use-recommended"),
            ) {
                Text("Use best available candidate (unverified): ${options.first { it.mode == recommendedMode }.displayName}")
            }
        } else {
            Text(
                "No strategy is currently eligible. Grant microphone permission, enable the optional Accessibility experiment, or authorize Shizuku.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
        options.forEach { option ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row {
                        Text(
                            option.displayName,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            when {
                                !option.available -> "Unavailable"
                                option.recommended -> "Best candidate"
                                else -> "Experimental"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (option.available) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(option.capability, style = MaterialTheme.typography.bodySmall)
                    Text(option.reason, style = MaterialTheme.typography.bodySmall)
                    FilterChip(
                        selected = settings.recordingMode == option.mode,
                        enabled = option.available,
                        onClick = { onRecordingModeChanged(option.mode) },
                        label = { Text(if (settings.recordingMode == option.mode) "Selected" else "Select strategy") },
                        modifier = Modifier.testTag("capture-mode-${option.mode.name.lowercase()}"),
                    )
                }
            }
        }
        Text(
            "OEM compatibility is not inferred from a brand name: test this exact model, OS build, SIM/carrier and route. MIC and VOICE_RECOGNITION are microphone inputs, not privileged digital downlink.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }) { Text("Accessibility settings") }
            OutlinedButton(onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            }) { Text("Notification access") }
        }
        Text(
            if (captureStrategySnapshot.notificationListenerEnabled && captureStrategySnapshot.voipCallNotificationPresent) {
                "An ongoing VoIP call notification was observed. Only package/session presence is used; notification text and notification audio are not captured."
            } else if (captureStrategySnapshot.notificationListenerEnabled) {
                "Notification access is enabled. It detects CATEGORY_CALL notifications only and does not expose notification sound or digital call audio."
            } else {
                "Notification access is optional and used only to recognize an ongoing VoIP call notification. It does not grant audio playback capture."
            },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Accessibility is optional and user-enabled. The service does not inspect screen text, clicks, passwords or notification contents. A recording still requires the in-app consent acknowledgement and a manual Start action.",
            style = MaterialTheme.typography.bodySmall,
        )
        HorizontalDivider()
        Text("Storage limit: ${settings.storageLimitMb} MB", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf(128, 256, 512, 1024, 2048).forEach { limit ->
                FilterChip(
                    selected = settings.storageLimitMb == limit,
                    onClick = { onStorageLimitChanged(limit) },
                    label = { Text(if (limit >= 1024) "${limit / 1024} GB" else "${limit} MB") },
                )
            }
        }
        HorizontalDivider()
        Text("Recording trigger", style = MaterialTheme.typography.titleMedium)
        Text("Automatic when explicitly armed", fontWeight = FontWeight.SemiBold)
        Text(
            "Arm monitoring from Diagnostics while the app is visible and consent is confirmed. RINGING never starts capture; the selected strategy starts on a known SIM OFFHOOK and stops on that SIM returning to IDLE. Shizuku remains fixed to VOICE_CALL and never falls back to microphone capture.",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Privacy", style = MaterialTheme.typography.titleMedium)
        Text(
            "Recordings remain in app-private storage. Phone numbers are not collected because supported call-state callbacks do not consistently expose them. Obtain all legally required participant consent.",
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private suspend fun sha256File(file: File): String = withContext(Dispatchers.IO) {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) digest.update(buffer, 0, count)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}

private fun formatRecordDate(epochMillis: Long): String =
    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(epochMillis))

private fun formatDuration(durationMillis: Long): String {
    val seconds = durationMillis.coerceAtLeast(0L) / 1_000L
    val hours = seconds / 3_600L
    val minutes = (seconds % 3_600L) / 60L
    val remainder = seconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, remainder)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", minutes, remainder)
    }
}


@Composable
private fun RecordingQualityDetails(record: HostRecording) {
    HorizontalDivider()
    Text("Audio quality", style = MaterialTheme.typography.titleLarge)
    recordingQualitySummary(record).forEach { line ->
        Text(line, style = MaterialTheme.typography.bodySmall)
    }
}
