package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class ClockTest {
    private val zone = ZoneId.of("America/New_York")

    private fun date(value: String) =
        LocalDateTime.parse(value).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun onceAndRepeat() {
        val friday = date("2026-03-06T07:00")
        val once = Wake(1, 420)
        assertEquals(
            date("2026-03-13T07:00"),
            once.copy(days = 16, skipUntil = friday).next(friday - 600000, zone),
        )
        assertEquals(friday, once.next(friday - 1, zone))
        assertEquals(date("2026-03-07T07:00"), once.next(friday, zone))
        assertEquals(date("2026-03-09T07:00"), once.copy(days = 31).next(friday, zone))
        assertEquals(date("2026-03-13T07:00"), once.copy(days = 16).next(friday, zone))
    }

    @Test
    fun earlyWakeAcrossMidnight() {
        val alarm = Wake(1, 5, days = 16, skipUntil = date("2026-03-06T00:05"))
        assertEquals(date("2026-03-13T00:05"), alarm.next(date("2026-03-05T23:55"), zone))
    }

    @Test
    fun daylightSavingGap() {
        assertEquals(date("2026-03-08T03:30"), Wake(1, 150).next(date("2026-03-08T01:30"), zone))
    }

    @Test
    fun snoozeAndDuration() {
        val stamp = date("2026-03-06T07:00")
        assertEquals(stamp + 600000, Wake(1, 420, snooze = stamp + 600000).next(stamp, zone))
        assertEquals(480L, Night(stamp - 480 * 60000, stamp).minutes())
    }
}
