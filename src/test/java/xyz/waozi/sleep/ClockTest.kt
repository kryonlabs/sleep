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

    @Test
    fun earlySnoozePreservesOriginalOccurrenceAcrossMidnight() {
        val due = date("2026-03-06T00:05")
        val early = due - 1200000
        val consumed = Wake(1, 5, days = 16, smart = true).consumed(due, early)
        val pending = consumed.snoozed(due, early)!!
        val snooze = early + 600000
        assertEquals(snooze, pending.next(early, zone))
        assertTrue(pending.accepts(snooze, snooze, zone))
        assertFalse(pending.accepts(due, due, zone))
        val done = pending.consumed(snooze, snooze)
        assertFalse(done.accepts(due, due, zone))
        assertFalse(done.accepts(snooze, due, zone))
        assertEquals(date("2026-03-13T00:05"), done.next(snooze, zone))
    }

    @Test
    fun staleDeliveriesAndEditsCannotReviveAlarm() {
        val due = date("2026-03-06T07:00")
        val alarm = Wake(1, 420)
        assertTrue(alarm.accepts(due, due + 50, zone))
        assertFalse(alarm.accepts(due, due - 1, zone))
        assertFalse(alarm.copy(minute = 421).accepts(due, due, zone))
        val done = alarm.consumed(due, due + 50)
        assertFalse(done.enabled)
        assertNull(alarm.snoozed(done.skipUntil, due + 100))
        val pending = done.snoozed(done.skipUntil, due + 100)!!
        assertTrue(pending.enabled)
        assertNull(pending.snoozed(done.skipUntil, due + 200))
        assertFalse(pending.consumed(pending.snooze, pending.snooze).enabled)
    }
}
