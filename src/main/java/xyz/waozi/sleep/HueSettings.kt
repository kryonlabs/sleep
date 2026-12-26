package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.WbTwilight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
fun HueSettings() {
    val context = LocalContext.current.applicationContext
    val prefs = remember { Hue.prefs(context) }
    val scope = rememberCoroutineScope()
    var ip by remember { mutableStateOf(prefs.getString("ip", "").orEmpty()) }
    var paired by remember { mutableStateOf(prefs.contains("user")) }
    var selected by remember { mutableStateOf(prefs.getStringSet("lights", emptySet()).orEmpty().toSet()) }
    var lights by remember { mutableStateOf(prefs.getStringSet("names", emptySet()).orEmpty().map {
        HueLight(it.substringBefore(':'), it.substringAfter(':'))
    }.sortedBy { it.name }) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    var minutes by remember { mutableIntStateOf(prefs.getInt("minutes", 20)) }
    var percent by remember { mutableIntStateOf(prefs.getInt("percent", 80)) }
    var error by remember { mutableStateOf(prefs.getString("error", null)) }
    var busy by remember { mutableStateOf(false) }
    fun save() {
        enabled = enabled && selected.isNotEmpty()
        prefs.edit().putStringSet("lights", selected).putBoolean("enabled", enabled)
            .putInt("minutes", minutes).putInt("percent", percent).apply()
        context.app.scope.launch(Dispatchers.IO) { context.app.store.enabled().forEach { Hue.schedule(context, it) } }
    }
    fun refresh() {
        busy = true
        error = null
        scope.launch {
            try {
                val bridge = if (paired) Hue.bridge(prefs) else HueBridge(ip)
                if (!paired) {
                    withContext(Dispatchers.IO) { bridge.pair() }
                    prefs.edit().putString("ip", ip).putString("pin", bridge.pin).putString("user", bridge.user).apply()
                    paired = true
                }
                lights = withContext(Dispatchers.IO) { bridge.lights() }
                prefs.edit().putStringSet("names", lights.map { "${it.id}:${it.name}" }.toSet()).remove("error").apply()
                selected = selected.intersect(lights.map { it.id }.toSet())
                save()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { error = if (e is HueError) e.message else "Can’t reach Hue. Check the bridge address and Wi-Fi connection." }
            finally { busy = false }
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.WbTwilight, null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(32.dp))
                Column(Modifier.weight(1f)) {
                    Text("Hue sunrise", style = MaterialTheme.typography.titleMedium)
                    Text(if (paired) "$ip · ${selected.size} selected" else "Wake up to a gradual glow", style = MaterialTheme.typography.bodySmall)
                }
                if (paired) Switch(enabled, { enabled = it; save() }, enabled = selected.isNotEmpty() && !busy)
            }
            if (!paired) {
                Text("On trusted home Wi-Fi, enter your Philips Hue bridge address. Press the bridge button, then pair within 30 seconds.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(ip, { ip = it.trim() }, Modifier.fillMaxWidth(), enabled = !busy, singleLine = true,
                    label = { Text("Bridge IPv4 address") }, placeholder = { Text("192.168.1.20") })
                Button(::refresh, enabled = !busy && hueLocal(ip)) { Text("Pair bridge") }
            } else {
                if (lights.isEmpty() && !busy) Text("No dimmable lights found. Add lights to your bridge and refresh.")
                lights.forEach { light ->
                    val checked = light.id in selected
                    Row(Modifier.fillMaxWidth().toggleable(checked, !busy, Role.Checkbox) {
                        selected = if (it) selected + light.id else selected - light.id
                        save()
                    }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(light.name, Modifier.weight(1f))
                        Checkbox(checked, null)
                    }
                }
                if (selected.isNotEmpty()) {
                    HorizontalDivider()
                    Text("Begin $minutes min before each alarm", style = MaterialTheme.typography.labelLarge)
                    Slider(minutes.toFloat(), { minutes = it.roundToInt() }, valueRange = 5f..60f, steps = 10, onValueChangeFinished = ::save)
                    Text("Brightness at wake-up · $percent%", style = MaterialTheme.typography.labelLarge)
                    Slider(percent.toFloat(), { percent = it.roundToInt() }, valueRange = 5f..100f, steps = 18, onValueChangeFinished = ::save)
                }
                Row {
                    TextButton(::refresh, enabled = !busy) { Text("Refresh lights") }
                    TextButton({
                        selected = emptySet(); lights = emptyList(); enabled = false
                        paired = false; ip = ""; error = null; prefs.edit().clear().apply(); save()
                    }, enabled = !busy) { Text("Forget bridge") }
                }
            }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
