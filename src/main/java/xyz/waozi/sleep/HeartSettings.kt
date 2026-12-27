package xyz.waozi.sleep

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.le.*
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.os.ParcelUuid
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.*
import kotlin.math.roundToInt

@Composable
internal fun MonitorReading(start: Long? = null) {
    val context = LocalContext.current
    val status by Heart.status.collectAsState()
    val current = status ?: return
    val battery by Heart.batteryAtConnect.collectAsState()
    var time by remember(current) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    LaunchedEffect(current) {
        current.savedAt?.let {
            delay(it + HEART_STALE_MS - android.os.SystemClock.elapsedRealtime())
            time = android.os.SystemClock.elapsedRealtime()
        }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.Favorite, "Heart monitor")
        Column(Modifier.weight(1f)) {
            Text(current.label(time))
            battery?.let { Text("Monitor battery at connection · $it%", style = MaterialTheme.typography.labelMedium) }
        }
        if (start != null && !current.fresh(time)) {
            TextButton({ Heart.reconnect(context, start) }) { Text("Reconnect") }
        }
    }
}

@SuppressLint("MissingPermission")
@Composable
fun HeartSettings(tracking: Boolean) {
    val context = LocalContext.current
    val prefs = remember { Heart.prefs(context) }
    val adapter = remember { context.getSystemService(BluetoothManager::class.java)?.adapter }
    val devices = remember { mutableStateMapOf<String, String>() }
    var address by remember { mutableStateOf(prefs.getString("address", null)) }
    var name by remember { mutableStateOf(prefs.getString("name", "Heart monitor").orEmpty()) }
    var enabled by remember { mutableStateOf(prefs.getBoolean("enabled", false)) }
    // Android may deliver a queued callback after stopScan or after a new search starts.
    var search by remember { mutableStateOf<Any?>(null) }
    val scanning = search != null
    var checking by remember { mutableStateOf(false) }
    val owner = remember { Any() }
    LifecycleResumeEffect(owner) {
        onPauseOrDispose {
            search = null
            Heart.endCheck(owner)
            checking = false
        }
    }
    LaunchedEffect(checking, tracking) {
        if (!checking) return@LaunchedEffect
        if (!tracking) delay(60000L)
        Heart.endCheck(owner)
        checking = false
    }
    var message by remember { mutableStateOf<String?>(null) }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK && !tracking) search = Any()
        else message = "Bluetooth must be on to find your monitor."
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (heartPermissions.any { context.checkSelfPermission(it) != PERMISSION_GRANTED }) {
            message = "Allow Bluetooth discovery in app permissions to find a monitor."
        } else if (!tracking) {
            try {
                if (adapter?.isEnabled == true) search = Any()
                else enableBluetooth.launch(android.content.Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            } catch (_: SecurityException) {
                message = "Check Bluetooth permissions in Android settings."
            } catch (_: android.content.ActivityNotFoundException) {
                message = "Turn on Bluetooth in Android settings to find your monitor."
            }
        }
    }
    val request = search
    LaunchedEffect(request, tracking) {
        if (tracking) {
            search = null
            devices.clear()
            return@LaunchedEffect
        }
        if (request == null || request !== search) return@LaunchedEffect
        message = null
        devices.clear()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (request !== search) return
                runCatching { devices[result.device.address] = result.scanRecord?.deviceName ?: result.device.name ?: "Heart monitor" }
            }
            override fun onScanFailed(errorCode: Int) {
                if (request !== search) return
                search = null
                message = "Bluetooth scan failed. Wait a moment and try again."
            }
        }
        try {
            val scanner = adapter?.bluetoothLeScanner
            if (scanner == null) { message = "Turn on Bluetooth to find your monitor."; return@LaunchedEffect }
            if (android.os.Build.VERSION.SDK_INT < 31 &&
                androidx.core.location.LocationManagerCompat.isLocationEnabled(
                    context.getSystemService(android.location.LocationManager::class.java)!!
                ).not()) {
                message = "Turn on Location in Android settings to find Bluetooth monitors."
                return@LaunchedEffect
            }
            val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(heartService)).build()
            try {
                scanner.startScan(listOf(filter), ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
                delay(15000)
                if (request === search && devices.isEmpty()) message = "No monitor found. Wear the sensor and enable heart rate broadcasting."
            } finally { runCatching { scanner.stopScan(callback) } }
        } catch (e: CancellationException) { throw e }
        catch (_: RuntimeException) { message = "Check Bluetooth and app permissions." }
        finally { if (request === search) search = null }
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Rounded.Favorite, null, tint = MaterialTheme.colorScheme.tertiary)
                Column(Modifier.weight(1f)) {
                    Text("Overnight heart rate", style = MaterialTheme.typography.titleMedium)
                    Text(if (address == null) "Bluetooth LE monitor" else "$name · ${address?.takeLast(5)}", style = MaterialTheme.typography.bodySmall)
                }
                if (address != null) Switch(enabled, {
                    enabled = it
                    prefs.edit().putBoolean("enabled", it).apply()
                }, enabled = !tracking && !checking)
            }
            Text("Readings stay on this device. Recording runs only during sleep tracking.", style = MaterialTheme.typography.bodyMedium)
            if (tracking) {
                MonitorReading()
                Text("Finish tracking to change your monitor.")
            }
            else if (checking) {
                MonitorReading()
                Text("This check stops after one minute. No readings are saved.", style = MaterialTheme.typography.bodySmall)
                TextButton({ Heart.endCheck(owner); checking = false }) { Text("Stop check") }
            }
            else if (adapter == null) Text("Bluetooth isn’t available on this device.")
            else {
                Row {
                    FilledTonalButton({
                        if (scanning) search = null else permissions.launch(heartPermissions)
                    }) { Text(if (scanning) "Stop search" else "Find monitor") }
                    if (address != null) TextButton({
                        prefs.edit().clear().apply()
                        enabled = false; address = null; message = null; devices.clear(); search = null
                    }) { Text("Forget") }
                }
                devices.toMap().forEach { (id, label) ->
                    ListItem(headlineContent = { Text(label) }, supportingContent = { Text(id.takeLast(5)) },
                        trailingContent = { TextButton({
                            search = null
                            address = id; name = label; enabled = true; message = null
                            prefs.edit().putString("address", id).putString("name", label).putBoolean("enabled", true).apply()
                            devices.clear()
                        }) { Text("Select") } })
                }
                address?.let { id ->
                    OutlinedButton(enabled = !scanning, onClick = {
                        message = null
                        checking = Heart.checkMonitor(context, owner)
                        if (!checking) message = "Finish tracking or another monitor check first."
                    }) { Text("Check monitor") }
                    TextButton({
                        message = runCatching {
                            val device = adapter.getRemoteDevice(id)
                            when {
                                device.bondState == BluetoothDevice.BOND_BONDED -> "Already paired with Android."
                                device.createBond() -> "Complete pairing on your phone."
                                else -> "This monitor didn’t start pairing."
                            }
                        }.getOrElse { "Check Bluetooth and Nearby devices permission." }
                    }) { Text("Pair with Android if required") }
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

@Composable
fun HeartGraph(night: Night) {
    val context = LocalContext.current
    var data by remember(night.start, night.end) { mutableStateOf(HeartNight(emptyList(), null)) }
    var readError by remember(night.start, night.end) { mutableStateOf(false) }
    LaunchedEffect(night.start, night.end) {
        try { data = withContext(Dispatchers.IO) { Heart.read(context, night) } }
        catch (_: java.io.IOException) { readError = true }
    }
    if (readError) {
        Text("Couldn’t read this night’s heart rate data.", color = MaterialTheme.colorScheme.error)
        return
    }
    HeartChart(night, data, "Bluetooth heart rate")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HeartChart(night: Night, data: HeartNight, title: String) {
    val points = data.points
    if (points.isEmpty()) return
    var selected by remember(points) { mutableIntStateOf(-1) }
    val low = remember(points) { points.minOf { it.bpm } }
    val high = remember(points) { points.maxOf { it.bpm } }
    val average = remember(points) { points.sumOf { it.bpm.toLong() } / points.size }
    val duration = ((night.end.takeIf { it > 0 } ?: now()) - night.start).coerceAtLeast(1)
    val ink = MaterialTheme.colorScheme.onTertiaryContainer
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Favorite, null, Modifier.size(18.dp))
                Text(title, style = MaterialTheme.typography.titleMedium)
            }
            Text("$average bpm average", style = MaterialTheme.typography.headlineSmall)
            Text("$low–$high bpm · ${points.size} readings", style = MaterialTheme.typography.labelMedium)
            data.rmssdMs?.let {
                Text("Nightly RMSSD · %.1f ms".format(it), style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.fillMaxWidth().height(100.dp).padding(4.dp)
                .pointerInput(points, duration) {
                    detectTapGestures { tap ->
                        selected = nearestReading(points, (tap.x / size.width * duration).toLong())
                    }
                }.drawWithCache {
                    val indices = chartIndices(data, duration, size.width.toInt())
                    fun position(point: HeartPoint) = Offset(size.width * point.offset / duration,
                        size.height * (high + 3 - point.bpm) / (high - low + 6))
                    val positions = indices.map { position(points[it]) }
                    onDrawBehind {
                        for (i in 0..2) {
                            val y = size.height * i / 2f
                            drawLine(ink.copy(alpha = .16f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                        }
                        indices.forEachIndexed { i, index ->
                            if (data.startsSegment(index)) drawCircle(ink, 2.dp.toPx(), positions[i])
                            else drawLine(ink, positions[i - 1], positions[i], 1.6.dp.toPx(), StrokeCap.Round)
                        }
                        points.getOrNull(selected)?.let { point ->
                            val xy = position(point)
                            drawLine(ink.copy(alpha = .5f), Offset(xy.x, 0f), Offset(xy.x, size.height), 1.dp.toPx())
                            drawCircle(ink, 4.dp.toPx(), xy)
                        }
                    }
                })
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clock(night.start).toString().take(5), style = MaterialTheme.typography.labelSmall)
                Text(clock(night.start + duration).toString().take(5), style = MaterialTheme.typography.labelSmall)
            }
            if (selected < 0) {
                TextButton({ selected = 0 }) { Text("Inspect readings") }
            } else {
                val point = points[selected]
                val time = clock(night.start + point.offset).withNano(0).toString()
                Text("$time · ${point.bpm} bpm", style = MaterialTheme.typography.titleMedium)
                if (points.size > 1) Slider(
                    value = selected.toFloat(), onValueChange = { selected = it.roundToInt() },
                    steps = if (points.size <= 102) points.size - 2 else 0,
                    valueRange = 0f..points.lastIndex.toFloat(),
                    modifier = Modifier.semantics { contentDescription = "Heart rate at $time, ${point.bpm} beats per minute" }
                )
                if (points.size > 1) {
                    Text("Reading ${selected + 1} of ${points.size}", style = MaterialTheme.typography.labelMedium)
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (points.size > 1) {
                        TextButton({ if (selected > 0) selected-- }, enabled = selected > 0) { Text("Earlier") }
                        TextButton({ if (selected in 0 until points.lastIndex) selected++ }, enabled = selected < points.lastIndex) { Text("Later") }
                    }
                    TextButton({ selected = -1 }) { Text("Hide readings") }
                }
            }
        }
    }
}
