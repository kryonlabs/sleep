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
