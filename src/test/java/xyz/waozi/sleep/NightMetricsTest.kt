package xyz.waozi.sleep

import java.time.*
import org.junit.Assert.*
import org.junit.Test

class NightMetricsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 1, 11) // Sunday
    private val stamp = today.atTime(19, 0).toInstant(zone).toEpochMilli()
    private fun night(ago: Int, mid: Int = 240, minutes: Int = 480, tags: String = ""): Night {
        val center = today.minusDays(ago.toLong()).atStartOfDay().plusMinutes(mid.toLong()).toInstant(zone).toEpochMilli()
        return Night(center - minutes * 30000L, center + minutes * 30000L, tags = tags)
    }

    @Test fun boundariesAndQuietRuns() {
        assertEquals(MovementSummary(5, 2, 3, 4, 7), movementSummary("ACLMABCZ"))
        assertEquals(MovementSummary(0, 1, 0, 0, 0), movementSummary("M"))
        assertEquals(0, movementSummary("").longestQuiet)
    }

    @Test fun calendarWindowsExcludeOpenFutureAndDuplicateDates() {
        val history = listOf(0, 29, 30, 89, 90, 364, 365).map { night(it) } +
            listOf(night(0, 780, 40), Night(stamp), Night(stamp - 1, stamp + 1), Night(stamp, stamp))
        for ((days, count) in listOf(30 to 2, 90 to 4, 365 to 6)) {
            val data = nightMetrics(history, stamp, days, zone)
            assertEquals(count, data.nights.size)
            assertEquals(480L, data.nights.last().minutes())
        }
    }

    @Test fun midpointWrapsAtMidnightAndSkipsMissingDates() {
        val data = nightMetrics(listOf(night(0, 50), night(1, 70), night(2, -10), night(4, 10)), stamp, 30, zone)
        assertEquals(LocalTime.MIDNIGHT, data.weekdayMean)
        assertEquals(LocalTime.of(1, 0), data.weekendMean)
        assertEquals(60, data.socialJetLag)
        assertEquals(listOf(80, 20), data.changes)
    }

    @Test fun ambiguousOrSparseMidpointsHaveNoEstimate() {
        val data = nightMetrics(listOf(night(0, 0), night(1, 720), night(2), night(3)), stamp, 30, zone)
        assertNull(data.weekendMean)
        assertNull(data.socialJetLag)
        assertNull(nightMetrics(listOf(night(0), night(3)), stamp, 30, zone).socialJetLag)
    }

    @Test fun tagCountsArePerNightAndUseWholeComparisonGroup() {
        val data = nightMetrics((0..5).map {
            if (it < 3) night(it, minutes = 420, tags = "Cafe cafe all") else night(it, tags = "all")
        }, stamp, 30, zone)
        assertEquals(TagGroup("cafe", 3, 3, 420, 480), data.tags.first())
        assertTrue(data.tags.first().comparable)
        assertFalse(data.tags.last().comparable)
        assertNull(data.tags.last().withoutMinutes)
    }
}
