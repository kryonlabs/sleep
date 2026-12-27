package xyz.waozi.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.ZoneId
import kotlin.math.*
import kotlinx.coroutines.delay

@Composable
fun NightDetails(entry: Night) {
    val values = entry.movement
    if (values.isEmpty()) {
        Text("No movement data for this entry", color = dim)
        return
    }
    val stats = remember(values) { movementSummary(values) }
    var cursor by rememberSaveable(entry.start, values) { mutableIntStateOf(stats.peakIndex) }
    fun select(x: Float, width: Int) {
        cursor = (x / width.coerceAtLeast(1) * values.length).toInt().coerceIn(0, values.lastIndex)
    }
    val timed = entry.minutes() in (values.length - 1L)..values.length.toLong()
    fun position(i: Int) = if (timed) clock(entry.start + i * 60000L).format(timeFormat) else "Sample ${i + 1}"
    val readout = "${position(cursor)} · movement ${values[cursor] - 'A'}/25"
    Column(Modifier.fillMaxWidth().padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (entry.sonar) "Sonar movement" else "Phone movement", style = MaterialTheme.typography.titleMedium)
        Text(readout, color = lilac)
        Canvas(Modifier.fillMaxWidth().height(110.dp)
            .pointerInput(values) { detectTapGestures { select(it.x, size.width) } }
            .pointerInput(values) { detectHorizontalDragGestures { change, _ -> select(change.position.x, size.width) } }
            .semantics { contentDescription = "Movement chart. $readout" }) {
            val width = size.width / values.length
            val bottom = size.height
            for (threshold in listOf(quietMax, strongMin, 25)) {
                val y = bottom * (25 - threshold) / 26
                drawLine(dim.copy(alpha = .3f), Offset(0f, y), Offset(size.width, y))
            }
            values.forEachIndexed { index, code ->
                val level = code - 'A'
                val x = width * (index + .5f)
                drawLine(if (level >= strongMin) lilac else mint, Offset(x, bottom),
                    Offset(x, bottom * (25 - level) / 26), (width * .8f).coerceIn(1f, 8.dp.toPx()))
            }
            val x = width * (cursor + .5f)
            drawLine(lilac, Offset(x, 0f), Offset(x, bottom), 2.dp.toPx())
            drawCircle(lilac, 4.dp.toPx(), Offset(x, bottom * (25 - (values[cursor] - 'A')) / 26))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(position(0), color = dim)
            Text(position(values.lastIndex), color = dim)
        }
        if (values.length > 1) {
            Slider(cursor.toFloat(), { cursor = it.roundToInt() },
                Modifier.semantics { contentDescription = "Inspect movement, $readout" },
                valueRange = 0f..values.lastIndex.toFloat())
        }
        Text("${values.length} samples · peak ${values[stats.peakIndex] - 'A'}/25 at ${position(stats.peakIndex)}")
        Text("Still (0–$quietMax) · ${stats.quiet} samples · ${100L * stats.quiet / values.length}%")
        Text("Restless ($strongMin–25) · ${stats.strong} samples · ${100L * stats.strong / values.length}%")
        if (stats.longestQuiet > 0) Text("Longest still stretch · ${stats.longestQuiet} samples from ${position(stats.quietStart)}")
        Text(if (timed) "Each sample shows peak movement over up to one minute. Movement cannot identify sleep stages."
            else "Some sample times are unavailable. The chart shows recording order only.",
            color = dim, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
fun Insights(history: List<Night>, goal: Int) {
    var days by rememberSaveable { mutableIntStateOf(30) }
    val stamp by produceState(now(), history) {
        while (true) { value = now(); delay(60000) }
    }
    val zone = ZoneId.systemDefault()
    val data = remember(history, days, stamp, zone) { nightMetrics(history, stamp, days, zone) }
    CardBox {
        Text("Night patterns", style = MaterialTheme.typography.titleLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (period in listOf(30, 90, 365)) {
                FilterChip(days == period, { days = period }, { Text("$period d") })
            }
        }
        Text("Longest recording per wake date · ${data.nights.size} of $days days", color = dim)
        if (data.nights.isNotEmpty()) PatternSummary(data, goal)
        else Text("No completed nights in this period.")
    }
}

@Composable
private fun PatternSummary(data: NightMetrics, goal: Int) {
    val minutes = data.nights.map { it.minutes() }
    val ratings = data.nights.map { it.rating }.filter { it in 1..5 }
    val tracked = data.nights.filter { it.movement.isNotEmpty() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Average ${duration(minutes.average().roundToLong())} · ${minutes.count { it >= goal }} met goal")
        Text("Range ${duration(minutes.min())} – ${duration(minutes.max())}", color = dim)
        if (ratings.isNotEmpty()) Text("Rating %.1f / 5 · %d rated".format(ratings.average(), ratings.size))
        if (tracked.isNotEmpty()) {
            val samples = tracked.sumOf { it.movement.length.toLong() }
            val strong = tracked.sumOf { n -> n.movement.count { it - 'A' >= strongMin }.toLong() }
            Text("Strong movement (12–25) · ${strong * 100 / samples}% of $samples samples across ${tracked.size} recordings")
        }
        HorizontalDivider()
        HeartPatterns(data.nights)
        Text("Regularity", style = MaterialTheme.typography.titleMedium)
        if (data.changes.isEmpty()) Text("Record consecutive wake dates to compare timing.")
        else Text("Average midpoint shift · ${data.changes.average().roundToInt()} min across ${data.changes.size} consecutive pairs")
        Text("Social jet lag", style = MaterialTheme.typography.titleMedium)
        Text("Average recording midpoint by wake date", color = dim)
        Text("Mon–Fri · ${data.weekdayMean?.format(timeFormat) ?: "—"} (${data.weekday.size})")
        Text("Sat–Sun · ${data.weekendMean?.format(timeFormat) ?: "—"} (${data.weekend.size})")
        val lag = data.socialJetLag
        when {
            data.weekday.size < 2 || data.weekend.size < 2 -> Text("Needs at least two weekdays and two weekend days.", color = dim)
            lag == null -> Text("Midpoints are too dispersed for a single average.", color = dim)
            lag == 0 -> Text("Same midpoint on weekends", color = mint)
            else -> Text("${abs(lag)} min ${if (lag > 0) "later" else "earlier"} on weekends", color = mint)
        }
        HorizontalDivider()
        TimingProfile(data)
        HorizontalDivider()
        Text("Time recorded by tag", style = MaterialTheme.typography.titleMedium)
        if (data.tags.isEmpty()) Text("Add tags to sleep log entries to compare nights.", color = dim)
        else TagSummary(data.tags)
    }
}

@Composable
private fun TagSummary(tags: List<TagGroup>) {
    var limit by remember(tags) { mutableIntStateOf(4) }
    Text("Averages need 3 nights per group. Missing tags count as untagged for that comparison. Differences don’t establish cause.",
        color = dim, style = MaterialTheme.typography.bodySmall)
    for (tag in tags.take(limit)) {
        Text("${tag.name} · ${tag.with} with / ${tag.without} without", color = lilac)
        if (tag.comparable) {
            val other = requireNotNull(tag.withoutMinutes)
            val delta = tag.withMinutes - other
            Text("${duration(tag.withMinutes)} vs ${duration(other)} (${if (delta > 0) "+" else ""}$delta min)")
        } else Text("Too few nights to compare", color = dim)
    }
    if (tags.size > limit) TextButton({ limit += 4 }) { Text("More tags") }
}
