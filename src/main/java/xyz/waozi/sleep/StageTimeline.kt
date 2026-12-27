package xyz.waozi.sleep

import androidx.health.connect.client.records.SleepSessionRecord as Session
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val stageLabels = linkedMapOf(
    Session.STAGE_TYPE_OUT_OF_BED to "Out of bed",
    Session.STAGE_TYPE_AWAKE to "Awake",
    Session.STAGE_TYPE_AWAKE_IN_BED to "Awake in bed",
    Session.STAGE_TYPE_REM to "REM",
    Session.STAGE_TYPE_LIGHT to "Light",
    Session.STAGE_TYPE_DEEP to "Deep",
    Session.STAGE_TYPE_SLEEPING to "Asleep, unspecified",
)

internal data class StageSpan(val start: Long, val end: Long, val type: Int)

internal class StageSources(private val night: Night) {
    private val reports = sortedMapOf<String, MutableList<StageSpan>>()

    fun add(source: String, span: StageSpan) {
        reports.getOrPut(source) { mutableListOf() }.add(span)
    }

    fun charts() = reports.mapValues { (_, spans) -> stageTimeline(night, spans) }
        .filterValues { it.isNotEmpty() }
}

// One preference per night. Android package names cannot contain tabs or newlines.
internal fun encodeHealthStages(charts: Map<String, List<StageSpan>>) =
    charts.entries.joinToString("\n") { (source, spans) -> "$source\t${encodeStages(spans)}" }

internal fun decodeHealthStages(text: String): Map<String, List<StageSpan>> {
    if (text.isEmpty()) return emptyMap()
    // Older saves contain only spans. Their origin cannot be recovered.
    if ('\t' !in text) return mapOf("" to decodeStages(text))
    return text.lineSequence().associate { line ->
        line.substringBefore('\t') to decodeStages(line.substringAfter('\t'))
    }
}

// Count agreeing observations once. Leave gaps and contradictory observations unclassified.
internal fun stageTimeline(night: Night, observations: List<StageSpan>): List<StageSpan> {
    val changes = sortedMapOf<Long, MutableList<Pair<Int, Int>>>()
    for (span in observations) {
        val start = maxOf(night.start, span.start)
        val end = minOf(night.end, span.end)
        if (start >= end || span.type !in stageLabels) continue
        changes.getOrPut(start) { mutableListOf() }.add(span.type to 1)
        changes.getOrPut(end) { mutableListOf() }.add(span.type to -1)
    }
    val result = mutableListOf<StageSpan>()
    val active = mutableMapOf<Int, Int>()
    var previous = night.start
    for ((time, events) in changes) {
        val type = active.keys.singleOrNull()
        if (type != null && previous < time) {
            val last = result.lastOrNull()
            if (last != null && last.end == previous && last.type == type) {
                result[result.lastIndex] = last.copy(end = time)
            } else result += StageSpan(previous, time, type)
        }
        for ((stage, delta) in events) {
            val count = active.getOrDefault(stage, 0) + delta
            if (count == 0) active.remove(stage) else active[stage] = count
        }
        previous = time
    }
    return result
}

// For inspection only. Gaps never count towards a reported stage or leave the device.
internal fun inspectableStages(night: Night, spans: List<StageSpan>): List<StageSpan> = buildList {
    var cursor = night.start
    for (span in spans) {
        if (cursor < span.start) add(StageSpan(cursor, span.start, Session.STAGE_TYPE_UNKNOWN))
        add(span)
        cursor = span.end
    }
    if (cursor < night.end) add(StageSpan(cursor, night.end, Session.STAGE_TYPE_UNKNOWN))
}

internal fun stageTotals(spans: List<StageSpan>) = spans.groupBy { it.type }
    .mapValues { (_, group) -> group.sumOf { it.end - it.start } }

internal fun encodeStages(spans: List<StageSpan>) = spans.joinToString(";") { "${it.start},${it.end},${it.type}" }

internal fun decodeStages(text: String): List<StageSpan> = text.split(';').filter { it.isNotEmpty() }.map {
    val (start, end, type) = it.split(',')
    StageSpan(start.toLong(), end.toLong(), type.toInt())
}

internal fun StageSpan.timeRange(zone: ZoneId = ZoneId.systemDefault()): String {
    val from = Instant.ofEpochMilli(start).atZone(zone)
    val to = Instant.ofEpochMilli(end).atZone(zone)
    val pattern = buildString {
        if (from.toLocalDate() != to.toLocalDate()) append("MMM d, ")
        append("HH:mm")
        if (start % 60000 != 0L || end % 60000 != 0L) append(":ss")
        if (end - start < 1000) append(".SSS")
        if (from.offset != to.offset || listOf(from, to).any {
                zone.rules.getValidOffsets(it.toLocalDateTime()).size > 1
            }) append(" xxx")
    }
    val formatter = DateTimeFormatter.ofPattern(pattern, Locale.getDefault())
    return "${from.format(formatter)} – ${to.format(formatter)}"
}
