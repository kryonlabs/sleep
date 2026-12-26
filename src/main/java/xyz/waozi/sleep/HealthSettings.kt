package xyz.waozi.sleep

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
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

private const val disclosure = "Sync exchanges completed sleep start and end times from the last 29 days with Health Connect. Overlaps are skipped. Diary can separately read and save reported stages on this device when you ask. Notes, audio and movement stay private. Other apps with access can read exported times. Removing access stops future transfers and keeps existing copies. Delete copies separately in Diary and Health Connect."
private const val denied = "Allow both read and write access for sleep in Health Connect, then sync again."

class HealthPrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().padding(24.dp)) {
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
fun HealthSettings() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val permissions = remember { setOf(
        HealthPermission.getReadPermission(SleepSessionRecord::class),
        HealthPermission.getWritePermission(SleepSessionRecord::class),
    ) }
    fun sync(ask: (() -> Unit)? = null) {
        busy = true
        message = ""
        scope.launch {
            try {
                val client = HealthConnectClient.getOrCreate(context)
                if (client.permissionController.getGrantedPermissions().containsAll(permissions)) {
                    message = withContext(Dispatchers.IO) { syncHealth(client, context.app.store) }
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
    val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
        if (it.containsAll(permissions)) sync() else message = denied
    }
    CardBox {
        Text("Health Connect", style = MaterialTheme.typography.titleLarge)
        when (HealthConnectClient.getSdkStatus(context)) {
            HealthConnectClient.SDK_AVAILABLE -> {
                Text(disclosure)
                Button(enabled = !busy, onClick = { sync { request.launch(permissions) } }) { Text("Sync sleep now") }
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
