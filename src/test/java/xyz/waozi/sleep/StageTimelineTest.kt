package xyz.waozi.sleep

import androidx.health.connect.client.records.SleepSessionRecord as Session
import org.junit.Assert.*
import org.junit.Test

class StageTimelineTest {
    private val deep = Session.STAGE_TYPE_DEEP
    private val rem = Session.STAGE_TYPE_REM
    private val night = Night(100, 200)

    @Test fun overlappingAppsKeepIndependentChartsAndOnlyLocalConflictsBecomeGaps() {
        val sources = StageSources(night)
        sources.add("watch.b", StageSpan(90, 220, rem))
        sources.add("watch.a", StageSpan(100, 200, deep))
        sources.add("watch.a", StageSpan(120, 140, rem))
        sources.add("watch.b", StageSpan(110, 170, rem))
        sources.add("watch.c", StageSpan(100, 200, deep))
        sources.add("watch.c", StageSpan(100, 200, rem))

        val charts = sources.charts()
        assertEquals(listOf("watch.a", "watch.b"), charts.keys.toList())
        assertEquals(listOf(StageSpan(100, 120, deep), StageSpan(140, 200, deep)), charts["watch.a"])
        assertEquals(listOf(StageSpan(100, 200, rem)), charts["watch.b"])
        assertEquals(charts, decodeHealthStages(encodeHealthStages(charts)))
    }

    @Test fun oldHealthSavesHaveNoOriginAndImportedStagesKeepTheirOwnFormat() {
        val old = "100,140,$deep;150,200,$rem"
        val spans = listOf(StageSpan(100, 140, deep), StageSpan(150, 200, rem))
        assertEquals(mapOf("" to spans), decodeHealthStages(old))
        assertEquals(old, encodeStages(spans))
        assertEquals(spans, decodeStages(old))
        assertTrue(decodeHealthStages("").isEmpty())
    }

    @Test fun clipsAndMergesAgreeingReportsWithoutFillingGaps() {
        val span = StageSpan(90, 120, deep)
        val result = stageTimeline(night, listOf(StageSpan(170, 230, rem), span, span,
            StageSpan(110, 140, deep), StageSpan(140, 150, deep)))
        assertEquals(listOf(StageSpan(100, 150, deep), StageSpan(170, 200, rem)), result)
        assertEquals(mapOf(deep to 50L, rem to 30L), stageTotals(result))
        assertEquals(result, decodeStages(encodeStages(result)))
    }

    @Test fun conflictingReportsLeaveAnUnclassifiedIntervalRegardlessOfOrder() {
        val reports = listOf(StageSpan(100, 160, deep), StageSpan(130, 180, rem), StageSpan(180, 200, Session.STAGE_TYPE_UNKNOWN))
        val expected = listOf(StageSpan(100, 130, deep), StageSpan(160, 180, rem))
        assertEquals(expected, stageTimeline(night, reports))
        assertEquals(expected, stageTimeline(night, reports.reversed()))
    }

    @Test fun inspectionIncludesLeadingInternalAndTrailingGapsWithoutChangingTotals() {
        val spans = listOf(StageSpan(110, 130, deep), StageSpan(130, 145, rem), StageSpan(150, 180, deep))
        val gap = Session.STAGE_TYPE_UNKNOWN
        assertEquals(listOf(StageSpan(100, 110, gap), spans[0], spans[1], StageSpan(145, 150, gap),
            spans[2], StageSpan(180, 200, gap)), inspectableStages(night, spans))
        assertEquals(mapOf(deep to 50L, rem to 15L), stageTotals(spans))
        assertEquals(listOf(StageSpan(100, 200, gap)), inspectableStages(night, emptyList()))
    }

    @Test fun absentInvalidOrOutsideStagesYieldNoTimeline() {
        assertTrue(stageTimeline(night, listOf(StageSpan(50, 100, deep), StageSpan(110, 90, rem), StageSpan(120, 150, -1))).isEmpty())
        assertTrue(decodeStages(encodeStages(emptyList())).isEmpty())
    }

    @Test fun shortStagesShowDistinctEndpoints() {
        val utc = java.time.ZoneOffset.UTC
        assertEquals("00:01:05 – 00:01:35", StageSpan(65000, 95000, deep).timeRange(utc))
        assertEquals("00:01:05.100 – 00:01:05.900", StageSpan(65100, 65900, deep).timeRange(utc))
    }

    @Test fun repeatedWallTimesIncludeOffsetsEvenWithinOneSideOfTheClockChange() {
        val zone = java.time.ZoneId.of("America/New_York")
        val first = java.time.Instant.parse("2025-11-02T05:15:00Z").toEpochMilli()
        assertEquals("01:15 -04:00 – 01:15 -05:00", StageSpan(first, first + 3600000, deep).timeRange(zone))
        assertEquals("01:15 -04:00 – 01:16 -04:00", StageSpan(first, first + 60000, deep).timeRange(zone))
    }
}
