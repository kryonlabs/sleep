package xyz.waozi.sleep

import android.Manifest.permission.RECORD_AUDIO
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import java.io.File
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*

@Composable
fun AudioMonitoringSettings(tracking: Boolean) {
    val context = LocalContext.current
    val prefs = remember { SleepAudio.prefs(context) }
    var enabled by remember { mutableStateOf(SleepAudio.enabled(context)) }
    var denied by remember { mutableStateOf(false) }
    var threshold by remember { mutableIntStateOf(prefs.getInt("threshold", -35)) }
    val problem by SleepAudio.problem.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        enabled = it
        denied = !it
        prefs.edit().putBoolean("enabled", it).apply()
    }
    LifecycleStartEffect(context) {
        enabled = SleepAudio.enabled(context)
        onStopOrDispose {}
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Record sleep noises", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(enabled, onCheckedChange = {
                if (it) permission.launch(RECORD_AUDIO) else {
                    enabled = false
                    prefs.edit().putBoolean("enabled", false).apply()
                    SleepAudio.stop()
                }
            }, enabled = !tracking || enabled)
        }
        Text("During tracking the microphone saves sound levels and up to $clipLimit noise clips of up to 15 seconds on this device. Clips can include speech.", style = MaterialTheme.typography.bodySmall)
        if (enabled && !tracking) {
            Text("Record above $threshold dBFS · lower values catch quieter sounds")
            Slider(threshold.toFloat(), {
                threshold = it.toInt()
                prefs.edit().putInt("threshold", threshold).apply()
            }, valueRange = -60f..-15f, steps = 8)
        }
        if (denied) Text("Allow microphone access in app settings to record noises.")
        if (enabled) problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
}

private val soundTime = DateTimeFormatter.ofPattern("HH:mm:ss")

@Composable
fun NightAudio(night: Night) {
    if (night.end <= 0) return
    val context = LocalContext.current
    key(night.start) {
        val dir = SleepAudio.directory(context, night.start)
        var levels by remember { mutableStateOf(emptyList<SoundLevel>()) }
        var clips by remember { mutableStateOf(emptyList<File>()) }
        var player by remember { mutableStateOf<MediaPlayer?>(null) }
        var playing by remember { mutableStateOf<File?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        var confirm by remember { mutableStateOf(false) }
        var revision by remember { mutableIntStateOf(0) }
        var page by remember { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        fun stop() {
            player?.release()
            player = null
            playing = null
        }
        LifecycleStartEffect(dir) { onStopOrDispose { stop() } }
        LaunchedEffect(revision) {
            SleepAudio.awaitFlush()
            try {
                val data = withContext(Dispatchers.IO) { dir.levels() to dir.clips() }
                levels = data.first
                clips = data.second
                page = minOf(page, (clips.size - 1).coerceAtLeast(0) / 5)
            } catch (_: java.io.IOException) { error = "Could not read sound history." }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (levels.isEmpty() && clips.isEmpty()) return@key
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Night sounds", style = MaterialTheme.typography.titleMedium)
            levels.maxByOrNull { it.db }?.let { peak ->
                Text("Minute peaks · highest ${peak.db} dBFS at ${clock(peak.at).format(soundTime)}")
                val color = MaterialTheme.colorScheme.primary
                Canvas(Modifier.fillMaxWidth().height(72.dp)) {
                    val span = (night.end - night.start).coerceAtLeast(1)
                    for ((at, db) in levels) {
                        val x = size.width * ((at - night.start).toFloat() / span).coerceIn(0f, 1f)
                        drawLine(color, Offset(x, size.height), Offset(x, size.height * (-db / 96f)), 2.dp.toPx())
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(clock(night.start).format(timeFormat)); Text(clock(night.end).format(timeFormat))
                }
                Text("−96 to 0 dBFS · microphone level, not room decibels", style = MaterialTheme.typography.bodySmall)
            }
            Text("${clips.size} noise clips")
            for (file in clips.drop(page * 5).take(5)) {
                val stamp = file.nameWithoutExtension.toLongOrNull() ?: continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(stamp).format(soundTime), Modifier.weight(1f))
                    TextButton(onClick = {
                        val wasPlaying = playing == file
                        stop()
                        if (!wasPlaying) {
                            error = null
                            try {
                                val mp = MediaPlayer()
                                player = mp
                                playing = file
                                mp.setOnCompletionListener { if (player === it) stop() }
                                mp.setOnErrorListener { failed, _, _ ->
                                    if (player === failed) { stop(); error = "Could not play clip." }
                                    true
                                }
                                mp.setOnPreparedListener { if (player === it) it.start() }
                                mp.setDataSource(file.path)
                                mp.prepareAsync()
                            } catch (_: Exception) { stop(); error = "Could not play clip." }
                        }
                    }) { Text(if (playing == file) "Stop" else "Play") }
                    TextButton(onClick = {
                        if (playing == file) stop()
                        scope.launch {
                            if (!withContext(Dispatchers.IO) { file.delete() }) error = "Could not delete clip."
                            revision++
                        }
                    }) { Text("Delete") }
                }
            }
            if (clips.size > 5) Row {
                TextButton({ page-- }, enabled = page > 0) { Text("Previous") }
                TextButton({ page++ }, enabled = (page + 1) * 5 < clips.size) { Text("Next") }
            }
            TextButton({ confirm = true }) { Text("Delete night sounds") }
        }
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("Delete all clips and sound levels for this night?") },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } },
            confirmButton = { TextButton({
                confirm = false
                stop()
                scope.launch {
                    if (!withContext(Dispatchers.IO) { SleepAudio.delete(context, night.start) })
                        error = "Could not delete all sounds."
                    revision++
                }
            }) { Text("Delete") } })
    }
}
