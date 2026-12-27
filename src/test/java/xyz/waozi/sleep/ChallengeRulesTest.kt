package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class ChallengeRulesTest {
    @Test fun eachChallengeRejectsBlankAnswersAndAcceptsItsSolution() {
        val puzzles = listOf("Math", "Typed math", "Emoji memory", "Numbers", "Odd one out", "Dream diary", "Memory", "Typing", "Shake", "Walk",
            "Light", "Smile", "Flags", "Pairs", "Tiles", "Sheep", "Maze", "Piano", "QR:paired", "Barcode:paired", "NFC:tag")
        val displayed = challengeGroups.values.flatten()
        assertEquals(puzzles.size, displayed.size)
        assertEquals(puzzles.map { it.substringBefore(':') }.toSet(), displayed.toSet())
        for (puzzle in puzzles) {
            val sum = challengeSum()
            val sequence = challengeSequence(puzzle)
            assertFalse(puzzle, challengeSolved(puzzle, sum, sequence, ""))
            val answer = when (puzzle) {
                "Math" -> (sum.first + sum.second).toString()
                "Typed math" -> equation(sequence.toInt()).result.toString()
                "Emoji memory" -> emojiSolution(sequence.toInt())
                "Dream diary" -> "A long walk in the rain"
                "Odd one out" -> sequence.replace(":", "/taps:")
                "Numbers" -> ('1'..'9').fold("") { path, digit ->
                    tapNumber(sequence, path, sequence.substringAfter(':').indexOf(digit))
                }
                else -> sequence
            }
            assertTrue(puzzle, challengeSolved(puzzle, sum, sequence, answer))
        }
    }

    @Test fun oddSymbolRequiresThreeCorrectTapsForThisRing() {
        assertTrue(oddAnswer("ring:283", "ring/taps:283"))
        for (wrong in listOf("ring:283", "ring/taps:28", "previous/taps:283", "ring/taps:238")) {
            assertFalse(oddAnswer("ring:283", wrong))
        }
        assertFalse(oddAnswer("ring:222", "ring/taps:222"))
    }

    @Test fun pairedScanAndNumericIntentUseExpectedChallenge() {
        val sum = 12 to 17
        for (kind in listOf("QR", "Barcode", "NFC")) {
            assertTrue(needsPairing(kind))
            assertTrue(needsPairing("$kind:"))
            assertFalse(needsPairing("$kind:key"))
            assertFalse(challengeSolved(kind, sum, challengeSequence(kind), ""))
            assertFalse(challengeSolved("$kind:key", sum, challengeSequence("$kind:key"), "other"))
        }
        assertFalse(challengeSolved("Math", sum, "", "29", -1))
        assertTrue(challengeSolved("Math", sum, "", "", 29))
        assertFalse(challengeSolved("Dream diary", sum, "", ".........1"))
    }
}
