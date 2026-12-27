package xyz.waozi.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun HeartPatterns(nights: List<Night>) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    TextButton({ open = !open }) { Text(if (open) "Hide heart trends" else "Compare heart rate") }
    if (!open) return
    val bluetooth = remember(nights) { mutableStateMapOf<LocalDate, HeartSummary>() }
    val imported = remember(nights) { mutableStateMapOf<LocalDate, HeartSummary>() }
    var finished by remember(nights) { mutableStateOf(false) }
    var failures by remember(nights) { mutableIntStateOf(0) }
    LaunchedEffect(nights) {
        for (night in nights.asReversed()) {
            ensureActive()
            val date = day(night.end)
            if (night.importedHeart.isNotEmpty()) {
                withContext(Dispatchers.Default) {
                    heartSummary(night.importedHeart.lineSequence(), night.end - night.start)
                }?.let { imported[date] = it }
            }
            try {
                withContext(Dispatchers.IO) { Heart.summary(context, night) }?.let { bluetooth[date] = it }
            } catch (_: IOException) { failures++ }
        }
        finished = true
    }
    if (bluetooth.isNotEmpty()) HeartSeries("Bluetooth monitor", bluetooth.toSortedMap())
    if (imported.isNotEmpty()) HeartSeries("Sleep as Android", imported.toSortedMap())
    if (failures > 0) Text("Couldn’t read $failures recordings. Reopen heart trends to retry.", color = MaterialTheme.colorScheme.error)
    else if (finished && bluetooth.isEmpty() && imported.isEmpty()) Text("No saved heart readings for these nights.", color = dim)
    HorizontalDivider()
}

@Composable
private fun HeartSeries(title: String, summaries: Map<LocalDate, HeartSummary>) {
    var variability by remember { mutableStateOf(false) }
    val hasIntervals = summaries.values.any { it.rmssdMs != null }
    val showRmssd = variability && hasIntervals
    val samples = summaries.mapNotNull { (date, summary) ->
        val value = if (showRmssd) summary.rmssdMs else summary.average
        value?.let { date to it }
    }
    val unit = if (showRmssd) "ms" else "bpm"
    val dates = DateTimeFormatter.ofPattern("MMM d, yyyy")
    fun reading(index: Int) = "${samples[index].first.format(dates)} · %.1f $unit".format(samples[index].second)
    var selectedDate by remember(showRmssd) { mutableStateOf<LocalDate?>(null) }
    val selected = samples.indexOfFirst { it.first == selectedDate }.takeIf { it >= 0 } ?: samples.lastIndex
    val low = samples.minOf { it.second }
    val high = samples.maxOf { it.second }
    val from = samples.first().first.toEpochDay()
    val span = samples.last().first.toEpochDay() - from
    fun fraction(i: Int) = if (span == 0L) .5f else (samples[i].first.toEpochDay() - from).toFloat() / span
    Text(title, style = MaterialTheme.typography.titleMedium)
    if (hasIntervals) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(!showRmssd, { variability = false }, { Text("Heart rate") })
        FilterChip(showRmssd, { variability = true }, { Text("RMSSD") })
    }
    if (samples.size > 1) Text("%.1f $unit · average of %d nightly values".format(samples.map { it.second }.average(), samples.size))
    if (samples.size > 1) {
        Canvas(Modifier.fillMaxWidth().height(90.dp).padding(6.dp).pointerInput(samples) {
            detectTapGestures { tap ->
                selectedDate = samples[samples.indices.minBy { abs(fraction(it) * size.width - tap.x) }].first
            }
        }) {
            fun position(i: Int) = Offset(size.width * fraction(i),
                if (low == high) size.height / 2 else size.height * ((high - samples[i].second) / (high - low)).toFloat())
            samples.indices.forEach { i ->
                if (i > 0 && samples[i - 1].first.plusDays(1) == samples[i].first)
                    drawLine(mint.copy(alpha = .5f), position(i - 1), position(i), 1.5.dp.toPx())
                drawCircle(mint, 2.dp.toPx(), position(i))
            }
            drawCircle(lilac, 5.dp.toPx(), position(selected))
        }
        Slider(selected.toFloat(), { selectedDate = samples[it.roundToInt()].first },
            Modifier.semantics { contentDescription = "Inspect $title, ${reading(selected)}" },
            valueRange = 0f..samples.lastIndex.toFloat())
    }
    Text(reading(selected), color = lilac)
}
