package xyz.waozi.sleep

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import kotlinx.coroutines.*

private const val disclosure = "Import reads completed sleep times from the last 29 days without sharing your sleep log. Sync also sends missing sleep times to Health Connect. Overlaps are skipped. Sleep log can separately read and save reported stages on this device when you ask. You can also view heart rate for one night. These readings stay in memory only while the chart is open. Notes, audio and movement stay private. Other apps with access can read exported times. Removing access stops future transfers and keeps existing copies. Delete copies separately in Sleep log and Health Connect."
private const val readDenied = "Allow sleep read access in Health Connect, then import again."
private const val syncDenied = "Allow both read and write access for sleep in Health Connect, then sync again."

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp)) {
                        Text("Sleep and Health Connect", style = MaterialTheme.typography.titleLarge)
                        Text(disclosure)
                        Button(onClick = { finish() }) { Text("Close") }
                    }
                }
            }
        }
    }
}

@Composable
fun HealthSettings(status: Int?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val read = remember { setOf(HealthPermission.getReadPermission(SleepSessionRecord::class)) }
    val both = remember { read + HealthPermission.getWritePermission(SleepSessionRecord::class) }
    fun sync(importOnly: Boolean, ask: (() -> Unit)? = null) {
        val permissions = if (importOnly) read else both
        val denied = if (importOnly) readDenied else syncDenied
        busy = true
        message = ""
        scope.launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
                    message = withContext(Dispatchers.IO) { syncHealth(client, context.app.store, importOnly) }
                } else if (ask != null) ask() else message = denied
            } catch (e: CancellationException) {
                throw e
            } catch (_: SecurityException) {
                message = denied
            } catch (_: Exception) {
                message = "Sync interrupted. Check Health Connect access and retry. Completed transfers are kept."
            } finally {
                busy = false
            }
        }
    }
    val importRequest = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (it.containsAll(read)) sync(true) else message = readDenied
    }
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (it.containsAll(both)) sync(false) else message = syncDenied
    }
    CardBox {
        Text("Health Connect", style = MaterialTheme.typography.titleLarge)
        when (status) {
            null -> Unit
            HealthConnectClient.SDK_AVAILABLE -> {
                Text(disclosure)
                Text("For wearable data, first let your companion app save sleep sessions to Health Connect.", color = dim)
                Button(enabled = !busy, onClick = { sync(true) { importRequest.launch(read) } }) { Text("Import sleep only") }
                OutlinedButton(enabled = !busy, onClick = { sync(false) { request.launch(both) } }) { Text("Sync sleep now") }
                TextButton(onClick = {
                    try {
                        context.startActivity(Intent(HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS))
                    } catch (_: android.content.ActivityNotFoundException) {
                        message = "Open Health Connect in Android Settings to manage sleep access."
                    }
                }) { Text("Manage access") }
            }
            HealthConnectClient.SDK_UNAVAILABLE_PROVIDER_UPDATE_REQUIRED -> Text("Install or update Health Connect in Google Play, then reopen Settings.")
            else -> Text("Health Connect is unavailable. Use a supported Android 9 or newer device with Google Play services.")
        }
        if (message.isNotBlank()) Text(message)
    }
}
