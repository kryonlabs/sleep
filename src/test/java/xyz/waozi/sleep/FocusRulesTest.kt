package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class FocusRulesTest {
    @Test fun equationsRequireTheWholeResult() {
        val operators = mutableSetOf<String>()
        repeat(200) { seed ->
            val (expression, result) = equation(seed)
            val parts = expression.replace("(", "").replace(")", "").split(" ")
            val (a, b, c) = listOf(0, 2, 4).map { parts[it].toInt() }
            val ops = parts[1] + parts[3]
            operators += ops
            assertEquals(when (ops) {
                "+×" -> if (expression.startsWith('(')) (a + b) * c else a + b * c
                "−×" -> (a - b) * c
                "÷−" -> { assertEquals(0, a % b); a / b - c }
                else -> error(expression)
            }, result)
            assertTrue(result in 1..999)
            fun solved(text: String) = challengeSolved("Typed math", 1 to 2, "$seed", text, result)
            assertTrue(solved("$result"))
            for (wrong in listOf("$result ", "+$result", result.toString().dropLast(1), "${result + 1}"))
                assertFalse(solved(wrong))
        }
        assertEquals(setOf("+×", "−×", "÷−"), operators)
    }

    @Test fun emojiRecallRequiresThreeDistinctPositionsForThisBoard() {
        repeat(100) { seed ->
            val board = emojiBoard(seed)
            assertEquals(9, board.symbols.toSet().size)
            assertEquals(3, board.targets.toSet().size)
            assertTrue(board.targets.all { it in board.symbols.indices })
            val path = board.targets.joinToString("")
            fun solved(text: String) = challengeSolved("Emoji memory", 1 to 2, "$seed", text)
            assertTrue(solved("$seed:$path"))
            for (wrong in listOf("$seed", path, "$seed:${path.take(2)}", "$seed:${path.reversed()}", "${seed+1}:$path"))
                assertFalse(solved(wrong))
        }
    }
}
