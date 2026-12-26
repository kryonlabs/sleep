package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class SleepTimingTest {
    private val zone = ZoneOffset.UTC
    private val monday = LocalDate.of(2026, 12, 14)
    private fun week(freeHours: Long, days: Int = 7, hour: Int = 9): SleepTiming? {
        val nights = List(days) { i ->
            val end = monday.plusDays(i.toLong()).atTime(hour, 0).toInstant(zone).toEpochMilli()
            Night(end - (if (i >= 5) freeHours else 7L) * 3600000L, end)
        }
        return nightMetrics(nights, nights.last().end, 30, zone).sleepTiming(zone)
    }
    @Test fun requiresFreeDaysAndDoesNotAddTimeForShortWeekends() {
        assertNull(week(7, 6))
        assertEquals(SleepTiming(LocalTime.of(6, 0), 0), week(6))
    }
    @Test fun correctsWeekendOversleepAndWrapsMidnight() {
        assertEquals(SleepTiming(LocalTime.of(3, 47), 43), week(9))
        assertEquals(SleepTiming(LocalTime.of(23, 47), 43), week(9, hour = 5))
        assertEquals("Early", week(9, hour = 5)?.label)
    }
}
