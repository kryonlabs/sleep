package xyz.waozi.sleep

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import kotlinx.coroutines.*

internal fun nearestReading(points: List<HeartPoint>, offset: Long): Int {
    val index = points.binarySearchBy(offset) { it.offset }
    if (index >= 0) return index
    val next = -index - 1
    if (next == points.size) return points.lastIndex
    if (next == 0) return 0
    return if (offset - points[next - 1].offset <= points[next].offset - offset) next - 1 else next
}

// A record may extend beyond the night. Never blend two apps' readings or
// arbitrarily choose a value when the same source disagrees at one instant.
internal class HeartSources(private val night: Night) {
    private val samples = sortedMapOf<String, MutableMap<Long, Int>>()

    fun add(source: String, time: Long, bpm: Long) {
        if (time < night.start || time >= night.end || bpm !in 1L..300L) return
        val points = samples.getOrPut(source) { sortedMapOf() }
        val old = points[time]
        points[time] = if (old == null || old == bpm.toInt()) bpm.toInt() else 0
    }

    fun charts() = samples.mapValues { (_, readings) ->
        readings.mapNotNull { (time, bpm) -> if (bpm == 0) null else HeartPoint(time - night.start, bpm) }
    }.filterValues { it.isNotEmpty() }
}

private suspend fun readHeart(client: HealthConnectClient, night: Night): Map<String, List<HeartPoint>> {
    val sources = HeartSources(night)
    val range = TimeRangeFilter.between(Instant.ofEpochMilli(night.start), Instant.ofEpochMilli(night.end))
    var page: String? = null
    do {
        val response = client.readRecords(ReadRecordsRequest(
            recordType = HeartRateRecord::class, timeRangeFilter = range, pageToken = page
        ))
        for (record in response.records) {
            val source = record.metadata.dataOrigin.packageName
            for (sample in record.samples) sources.add(source, sample.time.toEpochMilli(), sample.beatsPerMinute)
        }
        page = response.pageToken
    } while (page != null)
    return sources.charts()
}

@Composable
internal fun rememberHealthStatus(): Int? {
    val context = LocalContext.current
    var status by remember(context) { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(context) {
        val check = scope.launch {
            status = withContext(Dispatchers.IO) {
                HealthConnectClient.getSdkStatus(context)
            }
        }
        onPauseOrDispose { check.cancel() }
    }
    return status
}

@Composable
internal fun HealthHeart(night: Night) {
    val context = LocalContext.current
    if (night.end <= night.start) return
    key(night.start, night.end) {
        val scope = rememberCoroutineScope()
        val permission = HealthPermission.getReadPermission(HeartRateRecord::class)
        var charts by remember { mutableStateOf<Map<String, List<HeartPoint>>>(emptyMap()) }
        var confirm by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf("") }
        val denied = "Allow heart rate read access in Health Connect to view this night."
        fun read(ask: (() -> Unit)? = null) {
            busy = true
            message = ""
            scope.launch {
                try {
                    val client = HealthConnectClient.getOrCreate(context)
                    if (permission !in client.permissionController.getGrantedPermissions()) {
                        if (ask == null) message = denied else ask()
                        return@launch
                    }
                    charts = withContext(Dispatchers.IO) { readHeart(client, night) }
                    if (charts.isEmpty()) message = "No matching readings. Check your wearable’s sharing settings or try a recent night."
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SecurityException) {
                    message = denied
                } catch (_: Exception) {
                    message = "Couldn’t read heart rate. Check Health Connect access and try again."
                } finally {
                    busy = false
                }
            }
        }
        val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            if (permission in it) read() else message = denied
        }
        TextButton(enabled = !busy, onClick = { confirm = true }) { Text("View heart rate from Health Connect") }
        if (message.isNotEmpty()) Text(message)
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("View this night’s heart rate?") },
            text = { Text("Sleep will read heart rate for this night only. Closing the chart discards the readings. Nothing is saved or sent to Health Connect.") },
            confirmButton = { TextButton({ confirm = false; read { request.launch(setOf(permission)) } }) { Text("View readings") } },
            dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } }
        )
        if (charts.isNotEmpty()) AlertDialog(
            onDismissRequest = { charts = emptyMap() },
            title = { Text("Health Connect") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    for ((source, points) in charts) key(source) {
                        Text(source, style = MaterialTheme.typography.labelMedium)
                        HeartChart(night, HeartNight(points, null), "Heart rate")
                    }
                }
            },
            confirmButton = { TextButton({ charts = emptyMap() }) { Text("Close") } }
        )
    }
}
