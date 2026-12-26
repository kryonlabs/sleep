package xyz.waozi.sleep

import androidx.health.connect.client.records.SleepSessionRecord as Session
import org.junit.Assert.*
import org.junit.Test

class StageTimelineTest {
    private val deep = Session.STAGE_TYPE_DEEP
    private val rem = Session.STAGE_TYPE_REM
    private val night = Night(100, 200)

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

    @Test fun absentInvalidOrOutsideStagesYieldNoTimeline() {
        assertTrue(stageTimeline(night, listOf(StageSpan(50, 100, deep), StageSpan(110, 90, rem), StageSpan(120, 150, -1))).isEmpty())
        assertTrue(decodeStages(encodeStages(emptyList())).isEmpty())
    }
}
