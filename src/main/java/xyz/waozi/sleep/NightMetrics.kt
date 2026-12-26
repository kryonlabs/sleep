package xyz.waozi.sleep

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.*

internal const val quietMax = 2
internal const val strongMin = 12

internal data class MovementSummary(
    val quiet: Int,
    val strong: Int,
    val longestQuiet: Int,
    val quietStart: Int,
    val peakIndex: Int,
)

internal fun movementSummary(values: String): MovementSummary {
    var quiet = 0
    var strong = 0
    var run = 0
    var longest = 0
    var start = 0
    var peak = 0
    values.forEachIndexed { i, code ->
        val level = code - 'A'
        if (level <= quietMax) {
            quiet++
            run++
            if (run > longest) {
                longest = run
                start = i + 1 - run
            }
        } else run = 0
        if (level >= strongMin) strong++
        if (code > values[peak]) peak = i
    }
    return MovementSummary(quiet, strong, longest, start, peak)
}

internal data class TagGroup(val name: String, val with: Int, val without: Int,
    val withMinutes: Long, val withoutMinutes: Long?) {
    val comparable get() = with >= 3 && without >= 3
}

internal data class NightMetrics(
    val nights: List<Night>,
    val weekday: List<LocalTime>,
    val weekend: List<LocalTime>,
    val changes: List<Int>,
    val tags: List<TagGroup>,
) {
    val weekdayMean = weekday.midpointMean()
    val weekendMean = weekend.midpointMean()
    val socialJetLag = if (weekday.size >= 2 && weekend.size >= 2 && weekdayMean != null && weekendMean != null)
        shift(weekdayMean, weekendMean) else null
}

private fun List<LocalTime>.midpointMean(): LocalTime? {
    val x = sumOf { cos(it.toSecondOfDay() * PI / 43200) }
    val y = sumOf { sin(it.toSecondOfDay() * PI / 43200) }
    if (hypot(x, y) < 1e-8) return null
    return LocalTime.ofSecondOfDay((atan2(y, x) * 720 / PI).roundToInt().mod(1440) * 60L)
}

// Signed shortest distance around midnight, in minutes.
private fun shift(a: LocalTime, b: LocalTime) =
    (((b.toSecondOfDay() - a.toSecondOfDay()) + 43200).mod(86400) - 43200).div(60.0).roundToInt()

internal fun nightMetrics(history: List<Night>, stamp: Long, days: Int, zone: ZoneId): NightMetrics {
    fun local(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone)
    val first = local(stamp).toLocalDate().minusDays(days - 1L).atStartOfDay(zone).toInstant().toEpochMilli()
    val main = sortedMapOf<LocalDate, Night>()
    for (night in history) {
        if (night.end == 0L || night.end <= night.start || night.end !in first..stamp) continue
        val date = local(night.end).toLocalDate()
        val old = main[date]
        if (old == null || night.end - night.start > old.end - old.start) main[date] = night
    }
    val mids = main.mapValues { (_, n) -> local(n.start + (n.end - n.start) / 2).toLocalTime() }
    val changes = mids.mapNotNull { (date, time) -> mids[date.minusDays(1)]?.let { abs(shift(it, time)) } }
    val (weekend, weekday) = mids.entries.partition { it.key.dayOfWeek.value >= 6 }
    val nights = main.values.toList()
    val total = nights.sumOf { it.minutes() }
    val tagged = mutableMapOf<String, MutableList<Long>>()
    for (n in nights) for (tag in n.tagSet().map { it.lowercase() }.distinct()) {
        tagged.getOrPut(tag) { mutableListOf() }.add(n.minutes())
    }
    val groups = tagged.map { (name, times) ->
        val others = nights.size - times.size
        TagGroup(name, times.size, others, times.average().roundToLong(),
            if (others == 0) null else ((total - times.sum()).toDouble() / others).roundToLong())
    }.sortedWith(compareByDescending<TagGroup> { it.comparable }.thenByDescending { it.with }.thenBy { it.name })
    return NightMetrics(nights, weekday.map { it.value }, weekend.map { it.value }, changes, groups)
}
