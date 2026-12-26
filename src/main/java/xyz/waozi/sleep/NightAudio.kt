package xyz.waozi.sleep

import android.Manifest.permission.RECORD_AUDIO
import android.media.MediaPlayer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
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
    val enabled = monitorPreference("enabled")
    val sonar = monitorPreference("sonar")
    val busy by Sonar.busy.collectAsState()
    var denied by remember { mutableStateOf(false) }
    var threshold by remember { mutableIntStateOf(prefs.getInt("threshold", -35)) }
    val problem by SleepAudio.problem.collectAsState()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        denied = !it
        if (it && !Sonar.selected(context) && !Sonar.running && !tracking)
            prefs.edit().putBoolean("enabled", true).apply()
    }
    LifecycleStartEffect(context, enabled) {
        denied = enabled && !SleepAudio.enabled(context)
        onStopOrDispose {}
    }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Record sleep noises", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(enabled, onCheckedChange = {
                if (it) permission.launch(RECORD_AUDIO) else {
                    prefs.edit().putBoolean("enabled", false).apply()
                    SleepAudio.stop()
                }
            }, enabled = enabled || (!tracking && !sonar && !busy))
        }
        if (sonar) Text("Turn off sonar to record noises.")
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

private val candidateTime = DateTimeFormatter.ofPattern("HH:mm:ss.S")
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
        var analyze by rememberSaveable { mutableStateOf(false) }
        var onlyMatches by rememberSaveable { mutableStateOf(false) }
        val findings = remember { mutableStateMapOf<File, List<SnoreCandidate>?>() }
        val scope = rememberCoroutineScope()
        fun stop() {
            player?.release()
            player = null
            playing = null
        }
        fun play(file: File, offsetMs: Long = 0L) {
            stop()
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
                mp.setOnPreparedListener {
                    if (player === it) {
                        if (offsetMs > 0) it.seekTo(offsetMs, MediaPlayer.SEEK_CLOSEST)
                        it.start()
                    }
                }
                mp.setDataSource(file.path)
                mp.prepareAsync()
            } catch (_: Exception) { stop(); error = "Could not play clip." }
        }
        LifecycleStartEffect(dir) { onStopOrDispose { stop() } }
        LaunchedEffect(revision) {
            SleepAudio.awaitFlush()
            try {
                val data = withContext(Dispatchers.IO) { dir.levels() to dir.clips() }
                levels = data.first
                clips = data.second
                for (removed in findings.keys - clips.toSet()) findings.remove(removed)
                if (clips.isEmpty()) {
                    analyze = false
                    onlyMatches = false
                }
            } catch (_: java.io.IOException) { error = "Could not read sound history." }
        }
        LaunchedEffect(analyze, clips) {
            if (analyze) {
                for (file in clips) {
                    if (file in findings) continue
                    val events = withContext(Dispatchers.IO) {
                        try { file.snoreCandidates() } catch (_: java.io.IOException) { null }
                    }
                    if (file in clips) findings[file] = events
                }
            } else findings.clear()
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (levels.isNotEmpty() || clips.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
            if (clips.isNotEmpty()) {
                TextButton({
                    stop()
                    analyze = !analyze
                    onlyMatches = false
                    page = 0
                }) { Text(if (analyze) "Clear snore review" else "Find possible snores") }
                Text("Checks saved clips on this device for brief, low-pitched vibrations. Other sounds can match. This cannot diagnose a sleep condition.",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (analyze) {
                val matches = findings.values.sumOf { it?.size ?: 0 }
                val failed = findings.values.count { it == null }
                Text("$matches possible snores · ${findings.size - failed} of ${clips.size} clips checked")
                if (failed > 0) Text("Could not read $failed clips.", color = MaterialTheme.colorScheme.error)
                if (matches > 0 || onlyMatches) FilterChip(onlyMatches, {
                    stop()
                    page = 0
                    onlyMatches = !onlyMatches
                }, { Text("Matching clips only") })
            }
            val visible = if (onlyMatches) clips.filter { !findings[it].isNullOrEmpty() } else clips
            val currentPage = minOf(page, (visible.size - 1).coerceAtLeast(0) / 5)
            for (file in visible.drop(currentPage * 5).take(5)) {
                val stamp = file.nameWithoutExtension.toLongOrNull() ?: continue
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(clock(stamp).format(soundTime), Modifier.weight(1f))
                    TextButton(onClick = {
                        if (playing == file) stop() else play(file)
                    }) { Text(if (playing == file) "Stop" else "Play") }
                    TextButton(onClick = {
                        if (playing == file) stop()
                        scope.launch {
                            if (!withContext(Dispatchers.IO) { file.delete() }) error = "Could not delete clip."
                            revision++
                        }
                    }) { Text("Delete") }
                }
                if (analyze) for (event in findings[file].orEmpty()) {
                    TextButton({ play(file, event.at - stamp) }) {
                        Text("Play possible snore · ${clock(event.at).format(candidateTime)} · ${event.durationMs} ms")
                    }
                }
            }
            if (visible.size > 5) Row {
                TextButton({ stop(); page = currentPage - 1 }, enabled = currentPage > 0) { Text("Previous") }
                TextButton({ stop(); page = currentPage + 1 }, enabled = (currentPage + 1) * 5 < visible.size) { Text("Next") }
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
