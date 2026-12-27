package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class SmileChallengeTest {
    @Test fun requiresThreeConsecutiveConfidentReadings() {
        for (interruption in listOf(null, 0f, 0.799f, Float.NaN, 1.01f)) {
            val streak = SmileStreak()
            assertFalse(streak.observe(0.95f))
            assertFalse(streak.observe(0.95f))
            assertFalse(streak.observe(interruption))
            assertFalse(streak.observe(0.8f))
            assertFalse(streak.observe(1f))
            assertTrue(streak.observe(0.92f))
        }
    }

    @Test fun practiceAndPreviousRingsCannotAnswerANewRound() {
        val current = challengeSequence("Smile")
        for (wrong in listOf("", "Smile", "true", challengeSequence("Smile"))) {
            assertFalse(challengeSolved("Smile", 1 to 1, current, wrong))
        }
        assertFalse(challengeSolved("Smile", 1 to 1, "", ""))
    }
}
