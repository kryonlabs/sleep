package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class CalendarAlarmTest {
    @Test fun earlyMeetingCanRequireAnAlarmOnThePreviousDay() {
        val start = Instant.parse("2026-03-09T00:15:00Z").toEpochMilli()
        val meeting = Appointment(start, "Flight")
        val stamp = start - 7 * 86400000L
        val wake = meeting.draft(45, stamp, ZoneOffset.UTC)!!
        val due = start - 45 * 60000L
        assertEquals(23 * 60 + 30, wake.minute)
        assertEquals(due, wake.next(stamp, ZoneId.of("Australia/Sydney")))
        assertFalse(wake.accepts(due - 86400000, due))
        assertTrue(wake.accepts(due, due))
        val fired = wake.consumed(due, due)
        assertFalse(fired.enabled)
        assertEquals(due + 600000L, fired.snoozed(due, due)!!.next(due))
        assertNull(meeting.draft(45, due))
    }
}
