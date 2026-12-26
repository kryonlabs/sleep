package xyz.waozi.sleep

import android.Manifest.permission.RECORD_AUDIO
import android.content.SharedPreferences
import android.content.pm.PackageManager.PERMISSION_GRANTED
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
internal fun monitorPreference(name: String): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) { SleepAudio.prefs(context) }
    var value by remember(name) { mutableStateOf(prefs.getBoolean(name, false)) }
    DisposableEffect(name, prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == name) value = prefs.getBoolean(name, false)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        value = prefs.getBoolean(name, false)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    return value
}

@Composable
fun SonarSettings(tracking: Boolean) {
    val context = LocalContext.current
    val prefs = SleepAudio.prefs(context)
    val selected = monitorPreference("sonar")
    val recording = monitorPreference("enabled")
    val busy by Sonar.busy.collectAsState()
    val calibrated by Sonar.ready.collectAsState()
    val problem by Sonar.problem.collectAsState()
    var denied by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        denied = !allowed
        if (allowed && !tracking && !Sonar.running && !prefs.getBoolean("enabled", false)) {
            Sonar.problem.value = null
            prefs.edit().putBoolean("sonar", true).apply()
        }
    }
    LifecycleResumeEffect(selected) {
        denied = selected && context.checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED
        onPauseOrDispose {}
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Sonar movement", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(selected, onCheckedChange = { requested ->
                if (requested) permission.launch(RECORD_AUDIO) else {
                    prefs.edit().putBoolean("sonar", false).apply()
                    Sonar.problem.value = null
                }
            }, enabled = !tracking && !busy && (!recording || selected))
        }
        Text("Use the phone’s speaker and microphone to sense nearby motion with a quiet 21 kHz tone. Sonar saves movement levels only.",
            style = MaterialTheme.typography.bodySmall)
        if (recording) Text("Turn off noise recording to select sonar.")
        if (selected) {
            Text("Place the phone on a stable bedside table within 1 m. Keep the speaker and microphone clear. Disconnect headphones and stop other audio. Finish tracking if you hear any sound.")
            Text("Tracking starts only after a signal check. Stay still for the first few seconds.", style = MaterialTheme.typography.bodySmall)
            if (calibrated) Text("Sonar active")
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (denied) Text("Allow microphone access in app settings to use sonar.", color = MaterialTheme.colorScheme.error)
    }
}
