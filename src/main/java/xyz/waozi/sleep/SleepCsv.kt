package xyz.waozi.sleep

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
// quotes and escaped newlines. Columns after Comment contain unrelated sensor data.
private fun columns(line: String): List<String> {
    val fields = mutableListOf<String>()
    var i = 0
    repeat(8) {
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
        fields.add(text.toString())
        i++
    }
    return fields
}

internal fun readSleepCsv(input: InputStream, stamp: Long = now()): List<Night> =
    input.bufferedReader().use { reader ->
        val rows = mutableListOf<Night>()
        var expectingRecord = false
        reader.forEachLine { raw ->
            val line = raw.removePrefix("\uFEFF")
            if (line.isBlank()) return@forEachLine
            if (!expectingRecord && rows.isNotEmpty() && line.startsWith(",,,,,,,,")) return@forEachLine
            val fields = columns(line)
            if (!expectingRecord) {
                require(fields == listOf("Id", "Tz", "From", "To", "Sched", "Hours", "Rating", "Comment"))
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
                rows.add(Night(start, end, note = note, rating = rating.roundToInt(), tags = tags))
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
