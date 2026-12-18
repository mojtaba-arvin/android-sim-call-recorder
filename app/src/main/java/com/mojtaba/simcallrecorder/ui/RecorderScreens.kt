package com.mojtaba.simcallrecorder.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mojtaba.simcallrecorder.domain.model.CallRecord
import com.mojtaba.simcallrecorder.domain.model.CallRecordFilter
import com.mojtaba.simcallrecorder.domain.model.RecorderSettings
import com.mojtaba.simcallrecorder.domain.model.RecordingMode
import com.mojtaba.simcallrecorder.sdk.SdkRecordingMode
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

private fun RecordingMode.toSdkRecordingMode(): SdkRecordingMode = when (this) {
    RecordingMode.STANDARD -> SdkRecordingMode.STANDARD
    RecordingMode.SPEAKERPHONE_MIC -> SdkRecordingMode.SPEAKERPHONE_MIC
    RecordingMode.OEM_VOICE_RECOGNITION -> SdkRecordingMode.OEM_VOICE_RECOGNITION
    RecordingMode.ACCESSIBILITY_VOICE_RECOGNITION -> SdkRecordingMode.ACCESSIBILITY_VOICE_RECOGNITION
    RecordingMode.SHIZUKU_VOICE_CALL -> SdkRecordingMode.PRIVILEGED_CALL_AUDIO
    RecordingMode.EXTERNAL_PROVIDER -> SdkRecordingMode.EXTERNAL_PROVIDER
}

enum class RecorderDestination { RECORDINGS, IMPORTED_AUDIO, DIAGNOSTICS, SETTINGS, GHIF_ACCOUNT, PLAYER, IMPORTED_PLAYER }

@Composable
fun RecorderRootScreen(
    records: List<CallRecord>,
    settings: RecorderSettings,
    selectedRecord: CallRecord?,
    captureStrategySnapshot: CaptureStrategySnapshot,
    diagnosticsContent: @Composable () -> Unit,
    ghifAccountContent: (@Composable () -> Unit)? = null,
    onFilterChanged: (CallRecordFilter) -> Unit,
    onOpenRecord: (CallRecord) -> Unit,
    onDeleteRecord: (CallRecord) -> Unit,
    onExportRecord: (CallRecord) -> Unit = {},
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
) {
    var destination by remember { mutableStateOf(RecorderDestination.RECORDINGS) }
    BackHandler(enabled = destination == RecorderDestination.IMPORTED_PLAYER) {
        destination = RecorderDestination.IMPORTED_AUDIO
    }
    Scaffold(
        bottomBar = {
            if (destination != RecorderDestination.PLAYER && destination != RecorderDestination.IMPORTED_PLAYER) {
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
fun RecordingsListScreen(
    records: List<CallRecord>,
    status: String? = null,
    onFilterChanged: (CallRecordFilter) -> Unit,
    onOpenRecord: (CallRecord) -> Unit,
    onExport: (CallRecord) -> Unit = {},
) {
    var query by remember { mutableStateOf("") }
    var selectedSim by remember { mutableStateOf<Int?>(null) }
    var dateText by remember { mutableStateOf("") }
    var oldestFirst by remember { mutableStateOf(false) }

    fun updateFilter(newQuery: String = query, newSim: Int? = selectedSim, newDate: String = dateText) {
        val parsedDate = runCatching { LocalDate.parse(newDate, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
        val from = parsedDate?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        val to = parsedDate?.plusDays(1)?.atStartOfDay(ZoneId.systemDefault())?.toInstant()?.toEpochMilli()
        onFilterChanged(
            CallRecordFilter(
                simSlotIndex = newSim,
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

    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Recordings", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(
            value = query,
            onValueChange = {
                query = it
                updateFilter(newQuery = it)
            },
            modifier = Modifier.fillMaxWidth().testTag("recordings-search"),
            label = { Text("Search file, phone, or mode") },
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
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(
                selected = selectedSim == null,
                onClick = {
                    selectedSim = null
                    updateFilter(newSim = null)
                },
                label = { Text("All SIMs") },
                modifier = Modifier.testTag("sim-filter-all"),
            )
            FilterChip(
                selected = selectedSim == 0,
                onClick = {
                    selectedSim = 0
                    updateFilter(newSim = 0)
                },
                label = { Text("SIM 1") },
                modifier = Modifier.testTag("sim-filter-0"),
            )
            FilterChip(
                selected = selectedSim == 1,
                onClick = {
                    selectedSim = 1
                    updateFilter(newSim = 1)
                },
                label = { Text("SIM 2") },
                modifier = Modifier.testTag("sim-filter-1"),
            )
        }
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
private fun RecordingListItem(record: CallRecord, onClick: () -> Unit, onExport: () -> Unit) {
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().testTag("record-list-item-${record.id}"),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (record.simSlotIndex >= 0) "SIM ${record.simSlotIndex + 1}"
                    else if (record.recordingMode == "EXTERNAL_PROVIDER") "External provider"
                    else "SIM unknown",
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                )
                Text(record.status, style = MaterialTheme.typography.labelLarge)
            }
            Text(
                record.phoneNumber ?: File(record.filePath).name,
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
            if (record.status == "COMPLETED" ||
                (record.status == "RECOVERED" && !record.fileSha256.isNullOrBlank())
            ) {
                OutlinedButton(onClick = onExport) { Text("Export WAV") }
            }
        }
    }
}

@Composable
fun RecordingPlayerScreen(
    record: CallRecord,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit = {},
    exportStatus: String? = null,
) {
    val file = remember(record.filePath) { File(record.filePath) }
    if (record.status !in setOf("COMPLETED", "RECOVERED") ||
        !file.isFile || !file.canRead() ||
        (record.status == "RECOVERED" && record.fileSha256.isNullOrBlank())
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
            OutlinedButton(
                onClick = onDelete,
                enabled = record.status != "RECORDING",
            ) { Text("Remove record") }
        }
        return
    }

    var integrityVerified by remember(file.absolutePath, record.fileSha256) {
        mutableStateOf(record.fileSha256 == null)
    }
    var integrityFailed by remember(file.absolutePath, record.fileSha256) { mutableStateOf(false) }
    LaunchedEffect(file.absolutePath, record.fileSha256) {
        val expected = record.fileSha256
        if (expected != null) {
            val actual = runCatching { withContext(Dispatchers.IO) { sha256File(file) } }.getOrNull()
            integrityVerified = actual != null && actual == expected
            integrityFailed = !integrityVerified
        }
    }
    if (!integrityVerified) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                if (integrityFailed) "Recording integrity check failed" else "Verifying recording file…",
                style = MaterialTheme.typography.headlineSmall,
                color = if (integrityFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
            Text(
                if (integrityFailed) "The private WAV no longer matches its finalized SHA-256. Playback is disabled to avoid presenting corrupted audio."
                else "The WAV is checked against its finalized digest before playback.",
            )
            Button(onClick = onBack) { Text("Back") }
        }
        return
    }

    val context = LocalContext.current
    val player = remember(file.absolutePath) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            prepare()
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
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition.toFloat().coerceIn(0f, duration)
            if (player.duration > 0L) duration = player.duration.toFloat()
            delay(250L)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("← Back to recordings") }
        Text("Recording details", style = MaterialTheme.typography.headlineMedium)
        Text(file.name, style = MaterialTheme.typography.titleMedium)
        Text(
            (if (record.simSlotIndex >= 0) "SIM ${record.simSlotIndex + 1}" else "External provider") +
                " · ${formatRecordDate(record.startedAtEpochMillis)}",
        )
        Text("${record.recordingMode} · ${record.audioSource} · ${record.channelCount} channel(s)")
        Text("Duration: ${formatDuration(record.durationMillis ?: 0L)}")
        if (record.status == "RECOVERED") {
            Text(
                "Recovered after interruption · WAV integrity verified",
                color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (record.isSilent == true) Text("Digital silence detected", color = MaterialTheme.colorScheme.error)
        RecordingQualityDetails(record)
        if (record.captureProfile != null || record.captureDiagnostics != null || record.fallbackReason != null) {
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
        exportStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        OutlinedButton(onClick = onExport) { Text("Export WAV") }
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
        OutlinedButton(onClick = onDelete) { Text("Delete recording") }
    }
}

@Composable
fun RecorderSettingsScreen(
    settings: RecorderSettings,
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
                        selected = settings.recordingMode.toSdkRecordingMode() == option.mode,
                        enabled = option.available,
                        onClick = { onRecordingModeChanged(option.mode) },
                        label = { Text(if (settings.recordingMode.toSdkRecordingMode() == option.mode) "Selected" else "Select strategy") },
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
private fun RecordingQualityDetails(record: CallRecord) {
    HorizontalDivider()
    Text("Audio quality", style = MaterialTheme.typography.titleLarge)
    recordingQualitySummary(record).forEach { line ->
        Text(line, style = MaterialTheme.typography.bodySmall)
    }
}
