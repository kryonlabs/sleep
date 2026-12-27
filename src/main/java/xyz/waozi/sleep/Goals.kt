package xyz.waozi.sleep

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.*
import kotlin.math.abs

internal data class GoalProgress(val days: List<Boolean?>) {
    val hits = days.count { it == true }
    val recorded = days.count { it != null }
    val best = days.runningFold(0) { run, hit -> if (hit == true) run + 1 else 0 }.max()
}

internal fun goalProgress(history: List<Night>, start: LocalDate, goal: Int, regularity: Boolean,
    stamp: Long, zone: ZoneId): GoalProgress {
    fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    val groups = history.filter { it.end in 1..stamp && it.end > it.start }.groupBy { local(it.end).toLocalDate() }
    fun midpoint(date: LocalDate): Int? {
        val night = groups[date]?.maxByOrNull { it.end - it.start } ?: return null
        return local(night.start + (night.end - night.start) / 2).toLocalTime().toSecondOfDay()
    }
    return GoalProgress(List(30) { i ->
        val date = start.plusDays(i.toLong())
        if (!regularity) groups[date]?.let { nights -> nights.sumOf { it.end - it.start } >= goal * 60000L }
        else {
            val a = midpoint(date) ?: return@List null
            val b = midpoint(date.minusDays(1)) ?: return@List null
            val shift = abs(a - b)
            minOf(shift, 86400 - shift) <= goal * 60
        }
    })
}

@Composable
internal fun Goals(history: List<Night>, minutes: Int, stamp: Long) {
    val prefs = LocalContext.current.getSharedPreferences("goals", Context.MODE_PRIVATE)
    var start by remember { mutableStateOf(prefs.getString("start", null)?.let(LocalDate::parse)) }
    var regular by remember { mutableStateOf(prefs.getBoolean("regular", false)) }
    var target by remember { mutableIntStateOf(prefs.getInt("target", minutes)) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    val today = day(stamp)
    val zone = ZoneId.systemDefault()
    CardBox {
        Text("30-day goal", style = MaterialTheme.typography.titleMedium)
        val first = start
        if (first == null) Text("Track your sleep duration or timing consistency over 30 days.", color = dim)
        else {
            val progress = remember(history, first, target, regular, today, zone) {
                goalProgress(history, first, target, regular, stamp, zone)
            }
            val end = first.plusDays(29)
            Text(if (regular) "Midpoint shift within $target minutes" else "Record at least ${duration(target.toLong())} per day")
            Text("$first – $end", color = dim)
            Text("${progress.hits} days met · ${progress.recorded} measured", color = mint)
            repeat(3) { row ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(10) { col ->
                        val i = row * 10 + col
                        val hit = progress.days[i]
                        val label = when (hit) { true -> "met"; false -> "missed"; null -> "unmeasured" }
                        val color = when (hit) { true -> mint; false -> lilac; null -> dim.copy(alpha = .2f) }
                        Box(Modifier.weight(1f).aspectRatio(1f).background(color, CircleShape)
                            .semantics { contentDescription = "${first.plusDays(i.toLong())} · $label" })
                    }
                }
            }
            Text("Best streak · ${progress.best} days", style = MaterialTheme.typography.titleMedium)
            val badges = listOf(3, 7, 14, 30).filter { it <= progress.best }
            if (badges.isNotEmpty()) Text("Streak awards · ${badges.joinToString(" / ")} days", color = mint)
            if (today > end) Text("Goal period complete")
            Text(if (regular) "Compares the middle of your longest recording on consecutive wake dates."
                else "Adds all recordings by wake date. Missing dates break a streak.", color = dim)
        }
        TextButton({ choosing = true }) { Text(if (first == null) "Set a 30-day goal" else "Replace goal") }
    }
    if (choosing) {
        var timing by rememberSaveable { mutableStateOf(regular) }
        var tolerance by rememberSaveable { mutableIntStateOf(if (regular) target else 30) }
        AlertDialog(onDismissRequest = { choosing = false }, title = { Text("Start today") }, text = {
            Column {
                FilterChip(!timing, { timing = false }, { Text("Duration · ${duration(minutes.toLong())}") })
                FilterChip(timing, { timing = true }, { Text("Regularity") })
                if (timing) {
                    Text("Maximum daily midpoint shift")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (n in listOf(15, 30, 60)) FilterChip(n == tolerance, { tolerance = n }, { Text("$n min") })
                    }
                }
                if (start != null) Text("This replaces the previous goal and its awards. Your sleep log stays intact.")
            }
        }, confirmButton = { TextButton({
            start = today
            regular = timing
            target = if (timing) tolerance else minutes
            prefs.edit().putString("start", today.toString()).putBoolean("regular", regular).putInt("target", target).apply()
            choosing = false
        }) { Text("Start goal") } }, dismissButton = { TextButton({ choosing = false }) { Text("Cancel") } })
    }
}
