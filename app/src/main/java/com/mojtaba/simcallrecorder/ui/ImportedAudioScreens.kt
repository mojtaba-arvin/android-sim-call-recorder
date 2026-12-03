package com.mojtaba.simcallrecorder.ui

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mojtaba.simcallrecorder.library.ImportedAudioItem
import java.io.File
import kotlinx.coroutines.delay

@Composable
fun ImportedAudioLibraryScreen(
    items: List<ImportedAudioItem>,
    status: String?,
    onImport: () -> Unit,
    onOpen: (ImportedAudioItem) -> Unit,
    onDelete: (ImportedAudioItem) -> Unit,
    onExport: (ImportedAudioItem) -> Unit = {},
) {
    LazyColumn(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text("Imported audio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Import your own PCM WAV files. Copies stay in app-private storage and work offline. " +
                    "Imported audio is kept separate from call recordings and has no SIM or call metadata.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import WAV audio") }
            status?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        }
        if (items.isEmpty()) {
            item { Text("No imported audio yet.", style = MaterialTheme.typography.bodyMedium) }
        } else {
            items(items, key = { it.id }) { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(item.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(
                            item.sampleRateHz.toString() + " Hz · " + item.channelCount +
                                " channel(s) · " + item.durationMillis + " ms · " + item.byteCount + " bytes",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Text("SHA-256 verified · Imported locally", style = MaterialTheme.typography.labelSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onOpen(item) }) { Text("Play") }
                            OutlinedButton(onClick = { onExport(item) }) { Text("Export WAV") }
                            OutlinedButton(onClick = { onDelete(item) }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ImportedAudioPlayerScreen(
    item: ImportedAudioItem,
    file: File,
    onBack: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit = {},
    exportStatus: String? = null,
) {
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
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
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
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TextButton(onClick = onBack) { Text("Back to imported audio") }
        Text("Imported audio", style = MaterialTheme.typography.headlineSmall)
        Text(item.displayName, style = MaterialTheme.typography.titleMedium)
        Text(
            item.sampleRateHz.toString() + " Hz · " + item.channelCount +
                " channel(s) · " + item.byteCount + " bytes",
            style = MaterialTheme.typography.bodySmall,
        )
        Text("Local import · SHA-256 verified · Not a call recording", style = MaterialTheme.typography.bodySmall)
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
        )
        Text(position.toLong().toString() + " ms / " + duration.toLong() + " ms")
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        OutlinedButton(onClick = onDelete) { Text("Delete imported audio") }
    }
}
