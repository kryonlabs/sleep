package xyz.waozi.sleep

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.*
import java.time.format.DateTimeFormatter
import kotlin.math.*

internal data class Trends(
    val first: LocalDate,
    val minutes: List<Long?>,
    val bedtime: LocalTime?,
    val wake: LocalTime?,
)

private fun List<LocalTime>.clockMean(): LocalTime? {
    val angles = map { it.toSecondOfDay() * PI / 43200 }
    val x = angles.sumOf { cos(it) }
    val y = angles.sumOf { sin(it) }
    // Opposite times have no unique mean.
    if (hypot(x, y) < 1e-9) return null
    val minute = (atan2(y, x) * 720 / PI).roundToInt().mod(1440)
    return LocalTime.ofSecondOfDay(minute * 60L)
}

internal fun trends(history: List<Night>, stamp: Long, days: Int, zone: ZoneId): Trends {
    fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    val first = local(stamp).toLocalDate().minusDays(days - 1L)
    val from = first.atStartOfDay(zone).toInstant().toEpochMilli()
    val records = history.filter { it.end > it.start && it.end != 0L && it.end in from..stamp }
    val groups = records.groupBy { local(it.end).toLocalDate() }
    return Trends(
        first,
        List(days) { i -> groups[first.plusDays(i.toLong())]?.sumOf { it.end - it.start }?.div(60000) },
        records.map { local(it.start).toLocalTime() }.clockMean(),
        records.map { local(it.end).toLocalTime() }.clockMean(),
    )
}

@Composable
fun SleepTrends(history: List<Night>, stamp: Long, goal: Int) {
    var days by rememberSaveable { mutableIntStateOf(7) }
    val zone = ZoneId.systemDefault()
    val data = remember(history, stamp, days, zone) { trends(history, stamp, days, zone) }
    val logged = data.minutes.filterNotNull()
    CardBox {
        Text("Sleep trends", fontWeight = FontWeight.SemiBold, fontSize = 18.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (period in listOf(7, 30)) {
                FilterChip(days == period, { days = period }, { Text("$period days") })
            }
        }
        if (logged.isEmpty()) {
            Text("No completed recordings in the last $days days", color = dim)
            return@CardBox
        }
        Text("Daily average  ·  ${duration(logged.average().roundToLong())}")
        Text("${logged.size} of $days days recorded by wake date", color = dim, fontSize = 13.sp)
        val balance = logged.sum() - logged.size * goal
        Text("${duration(abs(balance))} ${if (balance < 0) "below" else "above"} goal on logged days", color = mint)
        val rated = history.filter { it.end in 1..stamp && day(it.end) >= data.first && it.rating > 0 }
        if (rated.isNotEmpty()) Text("Average rating · %.1f / 5".format(rated.map { it.rating }.average()))
        val scale = maxOf(1L, logged.max(), goal.toLong())
        val format = DateTimeFormatter.ofPattern("MMM d")
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp).height(72.dp),
            horizontalArrangement = Arrangement.spacedBy(if (days == 7) 8.dp else 2.dp),
        ) {
            data.minutes.forEachIndexed { i, total ->
                val date = data.first.plusDays(i.toLong()).format(format)
                Box(
                    Modifier.weight(1f).fillMaxHeight().background(dim.copy(alpha = .12f), CircleShape)
                        .semantics { contentDescription = "$date, ${total?.let(::duration) ?: "no recording"}" },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (total != null) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(total.toFloat() / scale)
                            .background(if (total >= goal) mint else lilac, CircleShape))
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(data.first.format(format), color = dim, fontSize = 12.sp)
            Text("${logged.count { it >= goal }} met goal", color = mint, fontSize = 12.sp)
            Text("Today", color = dim, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for ((label, time) in listOf("Avg. bedtime" to data.bedtime, "Avg. wake" to data.wake)) {
                Column {
                    Text(label, color = dim, fontSize = 13.sp)
                    Text(time?.format(timeFormat) ?: "—", fontSize = 18.sp)
                }
            }
        }
    }
}
