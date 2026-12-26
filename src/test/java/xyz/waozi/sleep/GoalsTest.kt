package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class GoalsTest {
    private val start = LocalDate.of(2026, 1, 1)
    private val base = start.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
    private fun night(d: Int, midpoint: Int, minutes: Int): Night {
        val center = base + d * 86400000L + midpoint * 60000L
        return Night(center - minutes * 30000L, center + minutes * 30000L)
    }
    @Test fun napCountsOnceAndMissingDatesBreakStreaks() {
        val rows = listOf(night(0, 200, 420), night(0, 800, 60), night(1, 240, 480), night(3, 240, 540), night(4, 240, 300), night(30, 240, 520))
        val progress = goalProgress(rows, start, 480, false, Long.MAX_VALUE, ZoneOffset.UTC)
        assertEquals(3, progress.hits)
        assertEquals(4, progress.recorded)
        assertEquals(2, progress.best)
    }
    @Test fun timingWrapsAcrossMidnightAndNeedsConsecutiveDates() {
        val rows = listOf(night(0, -5, 480), night(1, 5, 480), night(3, 2, 480))
        val progress = goalProgress(rows, start, 15, true, Long.MAX_VALUE, ZoneOffset.UTC)
        assertEquals(1, progress.hits)
        assertEquals(1, progress.recorded)
    }
}
