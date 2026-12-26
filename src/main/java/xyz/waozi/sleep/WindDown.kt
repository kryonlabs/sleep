package xyz.waozi.sleep

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.SystemClock.elapsedRealtime
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

internal fun SharedPreferences.readMix() = NatureMix(
    getFloat("Rain", .4f), getFloat("Surf", 0f), getFloat("Wind", 0f))

@Composable
fun WindDown() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("windDown", Context.MODE_PRIVATE) }
    var mix by remember { mutableStateOf(prefs.readMix()) }
    var minutes by remember { mutableIntStateOf(prefs.getInt("minutes", 30)) }
    var fade by remember { mutableIntStateOf(prefs.getInt("fade", 30)) }
    val end by WindDownService.until.collectAsState()
    val error by WindDownService.problem.collectAsState()
    var remaining by remember { mutableLongStateOf(0L) }
    val playing = end != 0L
    LaunchedEffect(end) {
        while (end > 0) {
            remaining = (end - elapsedRealtime()).coerceAtLeast(0) / 1000
            delay(500)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(3f).clip(MaterialTheme.shapes.medium), contentAlignment = Alignment.BottomStart) {
            Image(painterResource(R.drawable.coast), null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            Text("Sleep sounds", Modifier.padding(14.dp), color = androidx.compose.ui.graphics.Color.White,
                style = MaterialTheme.typography.titleLarge.copy(shadow = androidx.compose.ui.graphics.Shadow(night, blurRadius = 9f)))
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((name, preset) in soundPresets) FilterChip(mix == preset, {
                prefs.edit().putFloat("Rain", preset.rain).putFloat("Surf", preset.surf).putFloat("Wind", preset.wind).apply()
                mix = preset
                WindDownService.mix.value = preset
            }, { Text(name) })
        }
        for ((label, value) in listOf("Rain" to mix.rain, "Surf" to mix.surf, "Wind" to mix.wind)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(when (label) { "Rain" -> Icons.Rounded.WaterDrop; "Surf" -> Icons.Rounded.Waves; else -> Icons.Rounded.Air },
                    null, Modifier.size(20.dp), tint = mint)
                Text(label, Modifier.width(58.dp).padding(start = 8.dp))
                Slider(value, {
                    prefs.edit().putFloat(label, it).apply()
                    mix = prefs.readMix()
                    WindDownService.mix.value = mix
                }, Modifier.weight(1f))
                Text("${(value * 100).toInt()}%", Modifier.width(52.dp))
            }
        }
        Text("Timer · $minutes min")
        Slider(minutes.toFloat(), {
            minutes = it.toInt()
            prefs.edit().putInt("minutes", minutes).apply()
        }, enabled = !playing, valueRange = 5f..120f, steps = 22)
        Text("Fade out over $fade seconds")
        Slider(fade.toFloat(), {
            fade = it.toInt()
            prefs.edit().putInt("fade", fade).apply()
        }, enabled = !playing, valueRange = 5f..60f, steps = 10)
        Button(onClick = {
            val intent = Intent(context, WindDownService::class.java)
            if (playing) context.stopService(intent) else context.startForegroundService(intent)
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = playing || mix.audible) {
            Text(if (playing) "Stop · %d:%02d".format(remaining / 60, remaining % 60) else "Play sounds")
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        HorizontalDivider()
        BreathingGuide()
    }
}

@Composable
private fun BreathingGuide() {
    var started by remember { mutableLongStateOf(0L) }
    var elapsed by remember { mutableLongStateOf(0L) }
    LaunchedEffect(started) {
        while (started != 0L) {
            elapsed = elapsedRealtime() - started
            if (elapsed >= 60000) { started = 0; break }
            delay(33)
        }
    }
    Text("Paced breathing", style = MaterialTheme.typography.titleMedium)
    Text("Breathe in for 4 seconds and out for 6. Follow the circle for one minute.")
    if (started != 0L) {
        val breath = breathAt(elapsed)
        val color = MaterialTheme.colorScheme.primaryContainer
        Box(Modifier.fillMaxWidth().height(176.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(172.dp)) {
                val r = size.width * (.27f + .16f * breath.expansion)
                drawCircle(Brush.radialGradient(listOf(color, mint.copy(alpha = .27f)), radius = r), r)
                for (i in 0..3) drawCircle(mint.copy(alpha = .65f / (i + 1)), r + i * 3.dp.toPx(), style = Stroke(1.dp.toPx()))
            }
            Text(if (breath.inhale) "In · ${breath.seconds}" else "Out · ${breath.seconds}",
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    } else if (elapsed >= 60000) Text("One minute complete")
    OutlinedButton({
        elapsed = 0
        started = if (started == 0L) elapsedRealtime() else 0L
    }) { Text(if (started == 0L) "Start breathing guide" else "End guide") }
}
