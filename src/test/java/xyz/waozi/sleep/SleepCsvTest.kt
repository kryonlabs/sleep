package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test
import java.time.Instant

class SleepCsvTest {
    private val header = "Id,Tz,From,To,Sched,Hours,Rating,Comment,Framerate"
    private val start = Instant.parse("2026-01-03T22:15:30Z").toEpochMilli()
    private val row = """"$start","UTC","03. 01. 2026 22:15","04. 01. 2026 6:15","","8.0","4.0","Quiet, ""nice"" \n #Dream",1"""
    private fun parse(csv: String) = readSleepCsv(csv.byteInputStream(), start + 86400000)

    @Test fun preservesEscapedCommentsAndSkipsNoiseRows() {
        val result = parse("\uFEFF$header\r\n$row\r\n,,,,,,,,,,,,1,2,3\r\n").single()
        assertEquals(start, result.start)
        assertEquals(479L, result.minutes())
        assertEquals("Quiet, \"nice\"\n#Dream", result.note)
        assertEquals("#dream", result.tags)
        assertEquals(4, result.rating)
        assertEquals("", result.movement)
    }

    @Test fun onlyReadsTheDiaryFromZip() {
        fun archive(path: String): ByteArray {
            val bytes = java.io.ByteArrayOutputStream()
            java.util.zip.ZipOutputStream(bytes).use { zip ->
                zip.putNextEntry(java.util.zip.ZipEntry("noise.json"))
                zip.write("[]".toByteArray())
                zip.putNextEntry(java.util.zip.ZipEntry(path))
                zip.write("$header\n$row".toByteArray())
            }
            return bytes.toByteArray()
        }
        val expected = parse("$header\n$row")
        assertEquals(expected, readSleepExport(archive("sleep-export.csv").inputStream(), start + 86400000))
        assertEquals(expected, readSleepExport("$header\n$row".byteInputStream(), start + 86400000))
        assertTrue(runCatching { readSleepExport(archive("nested/sleep-export.csv").inputStream()) }.isFailure)
    }

    @Test fun rejectsMalformedRecordsBeforeWriting() {
        for (csv in listOf(header, "$header\n$row\n$header", "$header\n${row.replace("UTC", "Invalid")}",
            "$header\n${row.replace("04. 01.", "05. 01.")}", "$header\n${row.dropLast(4)}")) {
            assertTrue(runCatching { parse(csv) }.isFailure)
        }
    }
}
