package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class CardChallengesTest {
    @Test fun gamesAreSolvableAndStableAcrossRecreation() {
        for (seed in -100..100) {
            val rounds = flagRounds(seed)
            assertEquals(rounds, flagRounds(seed))
            assertEquals(3, rounds.map { it.first.country }.distinct().size)
            for ((flag, answers) in rounds) {
                assertEquals(4, answers.distinct().size)
                assertEquals(1, answers.count { it == flag.country })
            }
            val deck = pairDeck(seed)
            assertEquals(deck, pairDeck(seed))
            assertEquals(8, deck.size)
            assertEquals(setOf(2), deck.groupingBy { it }.eachCount().values.toSet())
        }
    }

    @Test fun tileScramblesAreSolvableWithoutWrappingRows() {
        assertEquals("12 345678", slide("12 345678", 3))
        var reachable = setOf(orderedTiles)
        repeat(9) { reachable = reachable.flatMap { b -> b.indices.map { slide(b, it) } }.toSet() }
        for (seed in 0..250) {
            val board = shuffledTiles(seed)
            assertNotEquals(orderedTiles, board)
            assertTrue(board in reachable)
        }
    }
}
