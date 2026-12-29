package xyz.waozi.sleep

import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class CuePlanTest {
    private val minute = 60000L
    private val start = 1_000_000L
    private val plan = CuePlan(enabled = true, firstMinutes = 60, everyMinutes = 30, count = 3, gapSeconds = 20, stillMinutes = 5)

    private fun run(plan: CuePlan, from: Long, until: Long, timer: CueTimer = CueTimer(start), moved: (Long) -> Long = { 0L }): List<Pair<Long, Int>> {
        val cues = mutableListOf<Pair<Long, Int>>()
        var at = from
        while (at < until) {
            val cue = timer.due(plan, start + at, moved(at))
            if (cue != null) cues.add(at to cue)
            at += 1000L
        }
        return cues
    }

    @Test fun roundsStartOnTimeAndKeepTheirSpacing() {
        val hour = 60 * minute
        assertEquals(listOf(hour to 0, hour + 20000 to 1, hour + 40000 to 2,
            hour + 30 * minute to 0, hour + 30 * minute + 20000 to 1, hour + 30 * minute + 40000 to 2),
            run(plan, 0, 2 * hour - 1000))
        assertEquals(3, run(plan.copy(everyMinutes = 0), 0, 8 * hour).size)
        assertEquals(1, run(plan.copy(everyMinutes = 0, count = 1), 0, 8 * hour).size)
        assertEquals(emptyList<Pair<Long, Int>>(), run(plan.copy(enabled = false), 0, 8 * hour))
    }

    @Test fun waitsForStillnessAndMovementEndsTheRound() {
        val hour = 60 * minute
        // Movement until ten minutes into the round holds the first cue for five more.
        val late = run(plan, 0, hour + 20 * minute) { start + minOf(it, hour + 10 * minute) }
        assertEquals(listOf(hour + 15 * minute, hour + 15 * minute + 20000, hour + 15 * minute + 40000), late.map { it.first })
        // Moving after the first cue drops the other two. The next round plays again.
        val interrupted = run(plan, 0, hour + 31 * minute) { if (it > hour + 5000) start + hour + 5000 else 0L }
        assertEquals(listOf(hour to 0, hour + 30 * minute to 0, hour + 30 * minute + 20000 to 1, hour + 30 * minute + 40000 to 2), interrupted)
        assertEquals(3, run(plan.copy(stillMinutes = 0), 0, hour + 20 * minute) { start + it }.size)
        assertEquals(emptyList<Pair<Long, Int>>(), run(plan, 0, hour + 29 * minute) { start + it })
    }

    @Test fun aRestartedNightSkipsRoundsThatPassed() {
        val once = plan.copy(everyMinutes = 0)
        assertEquals(emptyList<Pair<Long, Int>>(), run(once, 3 * 60 * minute, 4 * 60 * minute))
        assertEquals(60 * minute + 60 * minute, run(plan.copy(everyMinutes = 60), 95 * minute, 121 * minute).first().first)
    }

    @Test fun overnightPollingSkipsSuspendedAndInterruptedRounds() {
        val night = CuePlan(enabled = true)
        val timer = CueTimer(start)
        val cues = mutableListOf<Pair<Long, Int>>()
        var at = 0L
        var moved = 0L
        while (at < 9 * 60 * minute) {
            // Sleep through the rest of the first round and the entire second round.
            if (at == 300 * minute + 1000L) at = 420 * minute
            if (at == 420 * minute + 5000L) moved = start + at
            val cue = timer.due(night, start + at, moved)
            if (cue != null) cues.add(at to cue)
            at += if (timer.playing) 1000L else 10000L
        }
        assertEquals(listOf(300 * minute to 0, 420 * minute to 0, 480 * minute + 5000L to 0,
            480 * minute + 25000L to 1, 480 * minute + 45000L to 2), cues)
    }

    @Test fun changingTheGapUsesTheActualLastCueForTimingAndMovement() {
        val first = start + plan.firstMinutes * minute
        val shorter = plan.copy(gapSeconds = 10)
        val moving = CueTimer(start)
        assertEquals(0, moving.due(plan, first, 0L))
        assertNull(moving.due(shorter, first + 10000L, first + 5000L))
        assertFalse(moving.playing)

        val still = CueTimer(start)
        assertEquals(0, still.due(plan, first, 0L))
        assertEquals(1, still.due(shorter, first + 10000L, 0L))
        val longer = plan.copy(gapSeconds = 60)
        assertNull(still.due(longer, first + 20000L, 0L))
        assertEquals(2, still.due(longer, first + 70000L, 0L))
    }

    @Test fun aShorterOrDisabledRoundCannotPlayLeftoverCues() {
        val first = start + plan.firstMinutes * minute
        for (changed in listOf(plan.copy(count = 1), plan.copy(enabled = false))) {
            val timer = CueTimer(start)
            assertEquals(0, timer.due(plan, first, 0L))
            assertNull(timer.due(changed, first + 20000L, 0L))
            assertFalse(timer.playing)
            assertNull(timer.due(plan, first + 40000L, 0L))
        }
    }

    @Test fun aSingleRoundStopsOnAlarmOrMissedIntervalEvenWithoutMotionChecks() {
        val once = plan.copy(everyMinutes = 0, stillMinutes = 0)
        val first = start + once.firstMinutes * minute
        for (ringing in listOf(true, false)) {
            val timer = CueTimer(start)
            assertEquals(0, timer.due(once, first, 0L))
            val delay = if (ringing) 20000L else 10 * minute
            assertNull(timer.due(once, first + delay, 0L, ringing))
            assertFalse(timer.playing)
            assertNull(timer.due(once, first + delay + 10000L, 0L))
        }
    }

    @Test fun laterCuesGetLouderUpToTheChosenVolume() {
        val gains = (0..2).map { plan.copy(volume = 60).gain(it) }
        assertTrue(gains[0] < gains[1] && gains[1] < gains[2])
        assertEquals(.36f, gains[2], .001f)
        assertEquals(.36f, plan.copy(volume = 60, louder = false).gain(0), .001f)
        assertEquals(0f, plan.copy(volume = 0).gain(2), 0f)
    }

    @Test fun soundsAreAudibleAndEndInSilence() {
        for (name in cueSounds) {
            val samples = cueSound(name)
            assertTrue(name, samples.maxOf { abs(it.toInt()) } in 8000..32000)
            assertTrue(name, abs(samples.first().toInt()) < 500 && abs(samples.last().toInt()) < 500)
        }
    }

    @Test fun summaryNamesTheWholePlan() {
        assertEquals("After 1 h: 3 cues, 20 s apart. Again every 30 min.", plan.summary)
        assertEquals("After 4 h 30 min: one cue. Once a night.", plan.copy(firstMinutes = 270, count = 1, everyMinutes = 0).summary)
    }
}
