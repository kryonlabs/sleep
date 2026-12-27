package xyz.waozi.sleep

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.roundToInt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.SleepSessionRecord
import java.time.Instant
import kotlinx.coroutines.*

private val Night.stageKey get() = "$start-$end"
private val Context.stages get() = getSharedPreferences("health_stages", Context.MODE_PRIVATE)

fun clearHealthStages(context: Context, entry: Night) {
    context.stages.edit().remove(entry.stageKey).apply()
}

private suspend fun readStages(client: HealthConnectClient, entry: Night): Map<String, List<StageSpan>> {
    val sources = StageSources(entry)
    visitHealthSessions(client, Instant.ofEpochMilli(entry.start), Instant.ofEpochMilli(entry.end)) { record ->
        val source = record.metadata.dataOrigin.packageName
        for (stage in record.stages) {
            sources.add(source, StageSpan(stage.startTime.toEpochMilli(), stage.endTime.toEpochMilli(), stage.stage))
        }
    }
    return sources.charts()
}

@Composable
fun HealthStages(entry: Night, healthAvailable: Boolean = rememberHealthStatus() == HealthConnectClient.SDK_AVAILABLE) {
    if (entry.end <= entry.start) return
    key(entry.stageKey) {
        val context = LocalContext.current
        val scope = rememberCoroutineScope()
        if (entry.importedStages.isNotEmpty()) {
            val imported = remember(entry.importedStages) { decodeStages(entry.importedStages) }
            StageChart(entry, imported, "Sleep as Android stages")
            TextButton(onClick = {
                scope.launch { context.app.store.clearImportedStages(entry.start, entry.end) }
            }) { Text("Remove imported stages") }
        }
        var charts by remember { mutableStateOf<Map<String, List<StageSpan>>>(emptyMap()) }
        var confirm by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        var message by remember { mutableStateOf("") }
        LaunchedEffect(Unit) {
            charts = withContext(Dispatchers.IO) {
                decodeHealthStages(context.stages.getString(entry.stageKey, null).orEmpty())
            }
        }
        val permission = HealthPermission.getReadPermission(SleepSessionRecord::class)
        val denied = "Allow Sleep to read sleep in Health Connect, then try again."
        fun load(ask: (() -> Unit)? = null) {
            busy = true
            message = ""
            scope.launch {
                try {
                    val client = HealthConnectClient.getOrCreate(context)
                    if (permission !in client.permissionController.getGrantedPermissions()) {
                        if (ask != null) ask() else message = denied
                        return@launch
                    }
                    val data = withContext(Dispatchers.IO) { readStages(client, entry) }
                    if (data.isEmpty()) {
                        message = "No unambiguous stages received. Check the date and your wearable’s Health Connect sharing."
                    } else {
                        context.stages.edit().putString(entry.stageKey, encodeHealthStages(data)).apply()
                        charts = data
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: SecurityException) {
                    message = denied
                } catch (_: Exception) {
                    message = "Could not read stages. Check Health Connect access and try a recent night."
                } finally {
                    busy = false
                }
            }
        }
        val request = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) {
            if (permission in it) load() else message = denied
        }
        if (charts.isNotEmpty()) {
            for ((source, spans) in charts) key(source) {
                val title = if (source.isEmpty()) "Saved Health Connect stages" else "Health Connect stages · $source"
                StageChart(entry, spans, title)
            }
            TextButton(enabled = !busy, onClick = {
                clearHealthStages(context, entry)
                charts = emptyMap()
                message = ""
            }) { Text("Remove saved stages") }
        }
        if (healthAvailable) {
            TextButton(enabled = !busy, onClick = { confirm = true }) {
                Text(if (charts.isEmpty()) "Get sleep stages" else "Refresh sleep stages")
            }
        }
        if (message.isNotEmpty()) Text(message)
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Save stages from Health Connect?") },
            text = { Text("Read sleep stages for this sleep log entry and store them on this device until removed. Each app has its own chart. New data replaces all saved Health Connect charts for this entry. Nothing is written to Health Connect.") },
            confirmButton = { TextButton(onClick = {
                confirm = false
                load { request.launch(setOf(permission)) }
            }) { Text("Read and save") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun StageChart(entry: Night, spans: List<StageSpan>, title: String) {
    val totals = remember(spans) { stageTotals(spans) }
    val length = entry.end - entry.start
    val colors = listOf(0xfff2a275, 0xffffcf87, 0xffffaebc, 0xffd9aaff, 0xff8cdbe4, 0xff8b9cff, 0xffaae6bf)
    val intervals = remember(entry.start, entry.end, spans) { inspectableStages(entry, spans) }
    var inspecting by rememberSaveable { mutableStateOf(false) }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val selected = index.coerceIn(intervals.indices)
    val current = intervals[selected]
    Text(title, style = MaterialTheme.typography.titleMedium)
    stageLabels.entries.forEachIndexed { colorIndex, (type, label) ->
        val total = totals[type] ?: return@forEachIndexed
        val color = Color(colors[colorIndex])
        Text("$label · ${stageDuration(total)}", color = color)
        Canvas(Modifier.fillMaxWidth().height(16.dp).pointerInput(intervals) {
            detectTapGestures { point ->
                val offset = (point.x.toDouble() / size.width.coerceAtLeast(1) * length).toLong()
                val time = entry.start + offset.coerceIn(0, length - 1)
                index = intervals.indexOfFirst { it.end > time }
                inspecting = true
            }
        }) {
            drawRect(Color.White.copy(alpha = 0.08f))
            for (span in spans) if (span.type == type) {
                val x = size.width * (span.start - entry.start) / length
                drawRect(color, Offset(x, 0f), Size(size.width * (span.end - span.start) / length, size.height))
            }
            if (inspecting) {
                val x = size.width * (current.start - entry.start + (current.end - current.start) / 2) / length
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), 2.dp.toPx())
            }
        }
    }
    val missing = length - totals.values.sum()
    if (missing > 0) Text("Missing or conflicting · ${stageDuration(missing)}")
    TextButton(onClick = { inspecting = !inspecting }) {
        Text(if (inspecting) "Hide intervals" else "Inspect stages")
    }
    if (inspecting) {
        val label = stageLabels[current.type] ?: "Missing or conflicting"
        val detail = "$label · ${current.timeRange()} · ${stageDuration(current.end - current.start)}"
        Text(detail, color = lilac)
        if (intervals.size > 1) {
            Slider(selected.toFloat(), { index = it.roundToInt() },
                modifier = Modifier.semantics { contentDescription = "$title, $detail" },
                valueRange = 0f..intervals.lastIndex.toFloat(), steps = if (intervals.size <= 102) intervals.size - 2 else 0)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton({ index = selected - 1 }, enabled = selected > 0) { Text("Earlier") }
                TextButton({ index = selected + 1 }, enabled = selected < intervals.lastIndex) { Text("Later") }
            }
        }
    }
}

private fun stageDuration(ms: Long) = if (ms < 60000) "<1 min" else duration(ms / 60000)
