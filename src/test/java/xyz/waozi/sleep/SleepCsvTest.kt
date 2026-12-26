package xyz.waozi.sleep

import androidx.health.connect.client.records.SleepSessionRecord as Session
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

    private fun withEvents(vararg events: String): String {
        val labels = events.joinToString("") { ",\"Event\"" }
        val values = events.joinToString("") { ",\"$it\"" }
        return "$header,Snore,Noise,Cycles,DeepSleep,LenAdjust,Geo,\"22:16\"$labels\n" +
            "$row,0,0,0,0,0,\"\",0.25$values\n"
    }

    @Test fun importsOnlyPairedStagesAndKeepsGaps() {
        val csv = withEvents("DEEP_END-${start+90000}", "DEEP_START-${start-3000}",
            "LIGHT_START-${start+60000}", "LIGHT_END-${start+120000}",
            "REM_START-${start+180000}", "REM_START-${start+180000}", "REM_END-${start+240000}-1.0",
            "AWAKE_START-${start+240000}", "AWAKE_END-${start+300000}",
            "LIGHT_END-${start+400000}", "DEEP_START-${start+500000}", "SNORING-$start", "REM_START-bad")
        val night = parse(csv).single()
        assertEquals(listOf(
            StageSpan(start, start+60000, Session.STAGE_TYPE_DEEP),
            StageSpan(start+90000, start+120000, Session.STAGE_TYPE_LIGHT),
            StageSpan(start+180000, start+240000, Session.STAGE_TYPE_REM),
            StageSpan(start+240000, start+300000, Session.STAGE_TYPE_AWAKE),
        ), decodeStages(night.importedStages))
        assertEquals("#dream", night.tags)
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("sleep-export.csv"))
            zip.write(csv.toByteArray())
        }
        assertEquals(night, readSleepExport(bytes.toByteArray().inputStream(), start + 86400000).single())
    }

    @Test fun heartEventsStaySeparateFromStagesAndNeverSupplyBeatIntervals() {
        val end = parse("$header\n$row").single().end
        val csv = withEvents("HR-${end-1}-300.0", "HR-$start-61.5", "HR-$start-62",
            "HR-${start+1}-80", "HR-${start+1}-81", "HR-${start+1}-80",
            "HR-${start-1}-60", "HR-$end-64", "HR-${start+2}-1.0",
            "DEEP_START-$start", "DEEP_END-${start+10000}")
        val night = parse(csv).single()
        assertTrue(night.importedStages.isNotEmpty())
        val heart = heartNight(night.importedHeart.lineSequence(), end - start)
        assertEquals(listOf(HeartPoint(0, 62), HeartPoint(2, 1), HeartPoint(end-start-1, 300)), heart.points)
        assertNull(heart.rmssdMs)
        val bytes = java.io.ByteArrayOutputStream()
        java.util.zip.ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(java.util.zip.ZipEntry("sleep-export.csv"))
            zip.write(csv.toByteArray())
        }
        assertEquals(night, readSleepExport(bytes.toByteArray().inputStream(), start + 86400000).single())
    }

    @Test fun ignoresInvalidHeartValuesOtherLabelsAndNonEventColumns() {
        val csv = withEvents("HR-$start", "HR-$start-NaN", "HR-$start-Infinity", "HR-$start--62",
            "HR-$start-0", "HR-$start-300.1", "HR-$start-70-1", "HR-bad-70", "HRV-$start-65",
            "RR-$start-80", "HR-999999999999999999999-60").replace("0.25", "HR-$start-72")
        assertEquals("", parse(csv).single().importedHeart)
    }

    @Test fun resetsEventColumnsAndRejectsTruncatedRows() {
        val csv = withEvents("REM_START-$start", "REM_END-${start+60000}", "HR-$start-70.0")
        val rows = parse(csv + "$header\n$row")
        assertTrue(rows.first().importedStages.isNotEmpty())
        assertEquals("", rows.last().importedStages)
        assertEquals("0,70", rows.first().importedHeart)
        assertEquals("", rows.last().importedHeart)
        assertTrue(runCatching { parse(csv.substringBeforeLast(',')) }.isFailure)
    }
}
