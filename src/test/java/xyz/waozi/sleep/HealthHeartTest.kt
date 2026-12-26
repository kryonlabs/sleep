package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HealthHeartTest {
    @Test fun clipsOverlappingRecordsAndPreservesIndependentSources() {
        val sources = HeartSources(Night(100, 200))
        sources.add("watch", 99, 40)
        sources.add("watch", 199, 60)
        sources.add("watch", 100, 55)
        sources.add("watch", 100, 55)
        sources.add("watch", 200, 80)
        sources.add("strap", 100, 63)
        assertEquals(mapOf("watch" to listOf(HeartPoint(0, 55), HeartPoint(99, 60)),
            "strap" to listOf(HeartPoint(0, 63))), sources.charts())
    }

    @Test fun excludesConflictsAcrossPagesAndInvalidReadings() {
        val sources = HeartSources(Night(100, 200))
        for (bpm in listOf(60L, 65L, 60L)) sources.add("watch", 110, bpm)
        sources.add("watch", 120, 0)
        sources.add("watch", 130, Long.MAX_VALUE)
        assertTrue(sources.charts().isEmpty())
    }

    @Test fun inspectionSnapsToActualSamplesIncludingEdges() {
        val points = listOf(HeartPoint(20, 60), HeartPoint(40, 70), HeartPoint(90, 50))
        assertEquals(listOf(0, 0, 0, 1, 1, 2, 2), listOf(0L, 20, 30, 31, 40, 76, 110).map { nearestReading(points, it) })
        assertEquals(0, nearestReading(points.take(1), 100))
        assertEquals(-1, nearestReading(emptyList(), 0))
    }
}
