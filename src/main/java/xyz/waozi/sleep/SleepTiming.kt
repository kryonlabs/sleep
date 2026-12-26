package xyz.waozi.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import java.time.*
import kotlin.math.roundToLong

internal data class SleepTiming(val midpoint: LocalTime, val correction: Long) {
    val label get() = when (midpoint.hour) {
        in 0..2, in 21..23 -> "Early"
        in 3..4 -> "Intermediate"
        in 5..8 -> "Late"
        else -> "Daytime"
    }
}

// Weekends stand in for free days. Only correct for extra sleep, never for shorter weekends.
internal fun NightMetrics.sleepTiming(zone: ZoneId): SleepTiming? {
    if (weekday.size < 5 || weekend.size < 2) return null
    val middle = weekendMean ?: return null
    val (free, work) = nights.partition { Instant.ofEpochMilli(it.end).atZone(zone).dayOfWeek.value >= 6 }
    val extra = free.map { it.minutes() }.average() - work.map { it.minutes() }.average()
    val correction = (extra.coerceAtLeast(0.0) * 5 / 14).roundToLong()
    return SleepTiming(middle.minusMinutes(correction), correction)
}

@Composable internal fun TimingProfile(data: NightMetrics) {
    Text("Chronotype estimate", style = MaterialTheme.typography.titleMedium)
    val timing = data.sleepTiming(ZoneId.systemDefault())
    if (timing == null) {
        Text("Needs five weekdays, two weekend days and a consistent weekend midpoint.", color = dim)
        return
    }
    Text("${timing.label} · ${timing.midpoint.format(timeFormat)}", color = dawn, style = MaterialTheme.typography.headlineSmall)
    val weekend = requireNotNull(data.weekendMean)
    if (timing.label != "Daytime") {
        Canvas(Modifier.fillMaxWidth().height(24.dp).padding(horizontal = 6.dp)) {
            val width = size.width
            val y = center.y
            drawLine(dim.copy(alpha = .25f), Offset(0f, y), Offset(width, y), 5.dp.toPx(), StrokeCap.Round)
            val position = ((timing.midpoint.toSecondOfDay() + 10800) % 86400) / 43200f
            drawCircle(dawn.copy(alpha = .18f), 11.dp.toPx(), Offset(width * position, y))
            drawCircle(dawn, 6.dp.toPx(), Offset(width * position, y))
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            for (label in listOf("21:00", "03:00", "09:00")) Text(label, color = dim, style = MaterialTheme.typography.labelSmall)
        }
    }
    Text("Weekend midpoint ${weekend.format(timeFormat)}, adjusted earlier by ${timing.correction} min for extra weekend sleep. This assumes Saturday and Sunday are free days. Shift work and alarms can skew the estimate.", color = dim)
}
