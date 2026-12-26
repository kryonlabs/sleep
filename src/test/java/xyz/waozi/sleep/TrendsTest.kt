package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class TrendsTest {
    private val zone = ZoneId.of("America/New_York")
    private fun at(value: String) = LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()
    private val stamp = at("2026-03-10T12:00")

    @Test
    fun averagesAroundMidnight() {
        val records = listOf(
            Night(at("2026-03-08T23:50"), at("2026-03-09T07:50")),
            Night(at("2026-03-10T00:10"), at("2026-03-10T08:10")),
        )
        val result = trends(records, stamp, 7, zone)
        assertEquals(LocalTime.MIDNIGHT, result.bedtime)
        assertEquals(LocalTime.of(8, 0), result.wake)
        assertEquals(listOf(480L, 480L), result.minutes.takeLast(2))
        assertEquals(5, result.minutes.count { it == null })
    }

    @Test
    fun calendarWindowsUseWakeDateAndElapsedTime() {
        val records = listOf(
            Night(at("2026-02-08T18:00"), at("2026-02-09T00:00")),
            Night(at("2026-03-03T23:30"), at("2026-03-04T06:00")),
            Night(at("2026-03-04T14:00"), at("2026-03-04T14:30")),
            Night(at("2026-03-08T01:00"), at("2026-03-08T04:00")),
        )
        assertEquals(listOf(420L, 120L), trends(records, stamp, 7, zone).minutes.filterNotNull())
        val month = trends(records, stamp, 30, zone)
        assertEquals(30, month.minutes.size)
        assertEquals(360L, month.minutes.first())
    }

    @Test
    fun emptyRangeExcludesActiveFutureAndOlderRecords() {
        val records = listOf(
            Night(stamp - 60000), Night(stamp, stamp + 60000),
            Night(at("2026-02-08T18:00"), at("2026-02-08T23:59")),
        )
        val result = trends(records, stamp, 30, zone)
        assertTrue(result.minutes.all { it == null })
        assertNull(result.bedtime)
        assertNull(result.wake)
    }
}
