package xyz.waozi.sleep

import androidx.health.connect.client.records.SleepSessionRecord as Session
import java.io.InputStream
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale
import kotlin.math.roundToInt

private val date = DateTimeFormatter.ofPattern("dd. MM. uuuu H:mm", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)
private val tag = Regex("(?<!\\S)#[\\p{L}\\p{N}_-]+")

// The Android export has a new header for every recording. Comments use doubled
// quotes and escaped newlines. Event columns follow a variable number of samples.
private fun columns(line: String): Sequence<String> = sequence {
    var i = 0
    while (i <= line.length) {
        val text = StringBuilder()
        if (line.getOrNull(i) == '"') {
            i++
            while (true) {
                require(i < line.length)
                val c = line[i++]
                if (c == '"') {
                    if (line.getOrNull(i) != '"') break
                    i++
                }
                text.append(c)
            }
        } else {
            while (i < line.length && line[i] != ',') text.append(line[i++])
        }
        require(i == line.length || line[i] == ',')
        yield(text.toString())
        i++
    }
}

private val stageEvents = mapOf(
    "AWAKE" to Session.STAGE_TYPE_AWAKE,
    "LIGHT" to Session.STAGE_TYPE_LIGHT,
    "DEEP" to Session.STAGE_TYPE_DEEP,
    "REM" to Session.STAGE_TYPE_REM,
)

private fun importedStages(night: Night, events: List<String>): String {
    // A single marker is insufficient to infer the duration of a stage.
    val boundaries = mutableMapOf<Int, MutableSet<Pair<Long, Boolean>>>()
    for (event in events) {
        val label = event.substringBefore('-')
        val type = stageEvents[label.substringBefore('_')] ?: continue
        val opening = when (label.substringAfter('_')) {
            "START" -> true
            "END" -> false
            else -> continue
        }
        val time = event.substringAfter('-', "").substringBefore('-').toLongOrNull() ?: continue
        if (time > 0) boundaries.getOrPut(type) { mutableSetOf() }.add(time to opening)
    }
    val spans = mutableListOf<StageSpan>()
    for ((type, markers) in boundaries) {
        var start: Long? = null
        for ((time, opening) in markers.sortedWith(compareBy({ it.first }, { it.second }))) {
            if (opening) start = time else {
                start?.let { spans.add(StageSpan(it, time, type)) }
                start = null
            }
        }
    }
    return encodeStages(stageTimeline(night, spans))
}

private val hrEvent = Regex("""HR-([0-9]+)-([0-9]+(?:\.[0-9]+)?)""")

private fun importedHeart(night: Night, events: List<String>): String {
    val readings = HeartSources(night)
    for (event in events) {
        val match = hrEvent.matchEntire(event) ?: continue
        val time = match.groupValues[1].toLongOrNull() ?: continue
        val bpm = match.groupValues[2].toDoubleOrNull() ?: continue
        if (bpm in 1.0..300.0) readings.add("Sleep as Android", time, bpm.roundToInt().toLong())
    }
    // Only offset and BPM. HR events contain no beat intervals.
    val points = readings.charts()["Sleep as Android"].orEmpty()
    return points.joinToString("\n") { "${it.offset},${it.bpm}" }.also {
        // Keep a single imported row within Android's SQLite cursor window.
        require(it.length <= 1_000_000)
    }
}

internal fun readSleepCsv(input: InputStream, stamp: Long = now()): List<Night> =
    input.bufferedReader().use { reader ->
        val rows = mutableListOf<Night>()
        var eventIndices = emptySet<Int>()
        var expectingRecord = false
        reader.forEachLine { raw ->
            val line = raw.removePrefix("\uFEFF")
            if (line.isBlank()) return@forEachLine
            if (!expectingRecord && rows.isNotEmpty() && line.startsWith(",,,,,,,,")) return@forEachLine
            val values = columns(line).iterator()
            val fields = List(8) { values.next() }
            if (!expectingRecord) {
                require(fields == listOf("Id", "Tz", "From", "To", "Sched", "Hours", "Rating", "Comment"))
                eventIndices = values.asSequence().mapIndexedNotNull { index, name ->
                    index.takeIf { name == "Event" }
                }.toSet()
                expectingRecord = true
            } else {
                val zone = ZoneId.of(fields[1])
                val start = fields[0].toLong()
                require(start in 1..stamp)
                val from = Instant.ofEpochMilli(start).atZone(zone).toLocalDateTime().withSecond(0).withNano(0)
                require(from == LocalDateTime.parse(fields[2], date))
                val to = LocalDateTime.parse(fields[3], date)
                val offsets = zone.rules.getValidOffsets(to)
                require(offsets.isNotEmpty())
                val expected = fields[5].toDouble() * 3600000
                require(expected.isFinite() && expected >= 0)
                val end = offsets.map { to.toInstant(it).toEpochMilli() }
                    .minBy { kotlin.math.abs((it - start) - expected) }
                require(end > start && end <= stamp)
                val rating = fields[6].toDouble()
                require(rating in 0.0..5.0)
                val note = fields[7].replace(" \\n ", "\n")
                val tags = tag.findAll(note).map { it.value.lowercase() }.distinct().joinToString(" ")
                val night = Night(start, end, note = note, rating = rating.roundToInt(), tags = tags)
                val events = values.asSequence().filterIndexed { index, _ -> index in eventIndices }.toList()
                require(events.size == eventIndices.size)
                rows.add(night.copy(
                    importedStages = importedStages(night, events),
                    importedHeart = importedHeart(night, events),
                ))
                expectingRecord = false
            }
        }
        require(rows.isNotEmpty() && !expectingRecord)
        rows
    }

// Read only the diary from a Sleep as Android archive. Never extract archive paths.
internal fun readSleepExport(input: InputStream, stamp: Long = now()): List<Night> {
    input.buffered().use { stream ->
        stream.mark(4)
        val zipped = stream.read() == 0x50 && stream.read() == 0x4b && stream.read() == 3 && stream.read() == 4
        stream.reset()
        if (!zipped) return readSleepCsv(stream, stamp)
        java.util.zip.ZipInputStream(stream).use { zip ->
            var remaining = 64 * 1024 * 1024
            val block = ByteArray(8192)
            while (true) {
                val entry = zip.nextEntry ?: error("Missing sleep-export.csv")
                if (entry.name == "sleep-export.csv") {
                    val limited = object : java.io.FilterInputStream(zip) {
                        override fun read(bytes: ByteArray, off: Int, len: Int): Int {
                            val count = super.read(bytes, off, len)
                            if (count > 0) remaining -= count
                            require(remaining >= 0)
                            return count
                        }
                    }
                    return readSleepCsv(limited, stamp)
                }
                while (true) {
                    val count = zip.read(block)
                    if (count < 0) break
                    remaining -= count
                    require(remaining >= 0)
                }
            }
        }
    }
}

// Plees uses ordinary CSV quoting, including literal line breaks in comments.
private fun java.io.BufferedReader.pleesRecord(): List<String>? {
    val fields = mutableListOf<String>()
    var ch = read()
    if (ch == -1) return null
    while (true) {
        require(fields.size < 8)
        val field = StringBuilder()
        if (ch == '"'.code) {
            while (true) {
                ch = read()
                require(ch != -1)
                if (ch == '"'.code) {
                    ch = read()
                    if (ch != '"'.code) break
                }
                field.append(ch.toChar())
                require(field.length <= 65536)
            }
        } else {
            while (ch != -1 && ch != ','.code && ch != '\r'.code && ch != '\n'.code) {
                require(ch != '"'.code && field.length < 65536)
                field.append(ch.toChar())
                ch = read()
            }
        }
        fields.add(field.toString())
        when (ch) {
            -1, '\n'.code -> return fields
            '\r'.code -> { require(read() == '\n'.code); return fields }
            ','.code -> ch = read()
            else -> error("Unexpected text after quoted field")
        }
    }
}

internal fun readPleesCsv(input: InputStream, stamp: Long = now()): List<Night> =
    input.bufferedReader().use { reader ->
        val schema = listOf("sid", "start", "stop", "rating", "comment", "wakes", "health_connect_id", "health_connect_version")
        val header = requireNotNull(reader.pleesRecord())
        require(header.size in setOf(4, 5, 6, 8) && header.first().removePrefix("\uFEFF") == schema.first() &&
            header.drop(1) == schema.take(header.size).drop(1))
        val rows = mutableListOf<Night>()
        var remaining = 16_000_000
        while (true) {
            val fields = reader.pleesRecord() ?: break
            remaining -= fields.sumOf { it.length + 1 }
            require(remaining >= 0 && fields.size == header.size && fields[0].toLong() >= 0)
            val start = fields[1].toLong()
            val end = fields[2].toLong()
            val rating = fields[3].toInt()
            require(start > 0 && start < end && end <= stamp && rating in 0..5)
            val comment = fields.getOrNull(4).orEmpty()
            val wakes = fields.getOrNull(5)?.toInt()
            require(wakes == null || wakes >= 0)
            val note = if (wakes == null) comment else listOf(comment, "Wake-ups: $wakes").filter { it.isNotEmpty() }.joinToString("\n")
            val tags = tag.findAll(comment).map { it.value.lowercase() }.distinct().joinToString(" ")
            rows.add(Night(start, end, rating = rating, note = note, tags = tags))
        }
        require(rows.isNotEmpty())
        rows
    }
