package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class NumberChallengeTest {
    private val grid = "ring:391524867"
    private val solution = "ring:240537861"

    @Test
    fun requiresEveryPositionInOrder() {
        var answer = ""
        for (cell in listOf(2, 4, 0, 5, 3, 7, 8, 6, 1)) {
            assertFalse(solvedNumbers(grid, answer))
            answer = tapNumber(grid, answer, cell)
        }
        assertEquals(solution, answer)
        assertTrue(solvedNumbers(grid, answer))
    }

    @Test
    fun wrongTapRestartsTheCount() {
        val partial = tapNumber(grid, "", 2)
        assertEquals("", tapNumber(grid, partial, 0))
        assertEquals("", tapNumber(grid, partial, 2))
        assertEquals("", tapNumber(grid, partial, 9))
        assertEquals("ring:24", tapNumber(grid, partial, 4))
    }

    @Test
    fun rejectsStaleReplayedAndMalformedAnswers() {
        assertFalse(solvedNumbers("new:391524867", solution))
        assertFalse(solvedNumbers("ring:391524876", solution))
        assertFalse(solvedNumbers("ring:391524866", solution))
        assertFalse(solvedNumbers("", ""))
        for (bad in listOf(grid, solution + "0", "ring:240537861x", "ring:240537862",
            "ring:24053786x", "ring:240537869", "ring:123456789", "240537861")) {
            assertFalse(solvedNumbers(grid, bad))
        }
    }

    @Test
    fun freshBoardsAreShuffledAndSolvable() {
        repeat(50) {
            val challenge = newNumberGrid()
            val board = challenge.substringAfter(':')
            assertNotEquals("123456789", board)
            val answer = ('1'..'9').fold("") { path, digit ->
                tapNumber(challenge, path, board.indexOf(digit))
            }
            assertTrue(solvedNumbers(challenge, answer))
            assertFalse(solvedNumbers(newNumberGrid(), answer))
        }
    }
}
