package xyz.waozi.sleep

import android.Manifest
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.LifecycleResumeEffect

@Composable
fun AutoSleepSettings() {
    val app = LocalContext.current.app
    val prefs = remember(app) { app.autoPrefs }
    var enabled by remember { mutableStateOf(prefs.contains("since")) }
    var error by remember { mutableStateOf(prefs.getString("error", null)) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            enabled = p.contains("since")
            error = p.getString("error", null)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LifecycleResumeEffect(app) {
        if (prefs.contains("since") && !app.autoAllowed) app.configureAuto(false)
        onPauseOrDispose { }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) app.configureAuto(true)
        else error = "Allow physical activity in Android app permissions to enable detection."
    }
    CardBox {
        Text("Automatic sleep detection", style = MaterialTheme.typography.titleLarge)
        Text("Google Play services estimates sleep from phone motion and light. After waking, completed estimates are saved in Sleep log with the #automatic tag. Overlapping entries are skipped. No microphone or location access is needed. Turning this off keeps existing entries. Delete them in Sleep log.")
        Switch(checked = enabled, modifier = Modifier.semantics { contentDescription = "Automatic sleep detection" }, onCheckedChange = { checked ->
            if (checked && !app.autoAllowed) permission.launch(Manifest.permission.ACTIVITY_RECOGNITION)
            else app.configureAuto(checked)
        })
        error?.let { Text(it) }
    }
}
