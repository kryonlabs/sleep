package xyz.waozi.sleep

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class FocusChallengesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun practice(kind: String) {
        ui.runOnUiThread { ui.activity.setContent {
            var alarm by remember { mutableStateOf(Wake(780, 420, challenge = true)) }
            Column(Modifier.verticalScroll(rememberScrollState())) { AlarmOptions(alarm) { alarm = it } }
        } }
        ui.onNodeWithText(kind).performScrollTo().performClick()
        ui.onNodeWithText("Try $kind challenge").performScrollTo().performClick()
    }

    @Test fun typedMathEditorPracticeRequiresFinalResult() {
        practice("Typed math")
        val expression = ui.onNodeWithText(" = ?", substring = true).fetchSemanticsNode()
            .config[SemanticsProperties.Text].single().text
        val (a, b, c) = Regex("[0-9]+").findAll(expression).map { it.value.toInt() }.toList()
        val result = when {
            '÷' in expression -> a / b - c
            '−' in expression -> (a - b) * c
            expression.startsWith('(') -> (a + b) * c
            else -> a + b * c
        }
        val field = ui.onNode(hasSetTextAction())
        field.performScrollTo().performTextReplacement("0")
        ui.onNodeWithText("Challenge complete").assertDoesNotExist()
        field.performTextReplacement("$result")
        ui.onNodeWithText("Challenge complete").assertExists()
    }

    @Test fun emojiEditorPracticeResetsAndRecallsPositions() {
        practice("Emoji memory")
        val emoji = emojiBoard(0).symbols.map { hasText(it) }.reduce { a, b -> a or b }
        val symbols = ui.onAllNodes(emoji).fetchSemanticsNodes().map {
            it.config[SemanticsProperties.Text].single().text
        }
        assertEquals(9, symbols.size)
        fun tap(text: String) = ui.onNode(hasText(text) and hasAnyAncestor(isDialog()))
            .performScrollTo().performClick()
        fun target() = symbols.indices.single {
            ui.onAllNodesWithText("Find ${symbols[it]} ·", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        tap("Hide emoji")
        tap("${(target() + 1) % 9 + 1}")
        ui.onNodeWithText("Try again · Remember the positions").assertExists()
        tap("Hide emoji")
        repeat(3) { tap("${target() + 1}") }
        ui.onNodeWithText("Challenge complete").assertExists()
    }

    @Test fun typedMathRingerRejectsWrongResult() = ring("Typed math") { equation(it).result.toString() }
    @Test fun emojiRingerRejectsIncompleteRecall() = ring("Emoji memory", ::emojiSolution)

    private fun ring(kind: String, solve: (Int) -> String) {
        val ctx = ui.activity
        val alarm = Wake(780, 420, label = kind, challenge = true, puzzle = kind,
            snoozeLimit = 0, vibrate = false, fadeSeconds = 60)
        try {
            ctx.startForegroundService(Intent(ctx, Ringer::class.java).putExtra("wake", alarm)
                .putExtra("id", alarm.id).putExtra("occurrence", now()))
            ui.waitUntil(12000) { Ringer.ringing.value == kind }
            val solution = solve(Ringer.sequence.value.toInt())
            val close = Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS)
            ctx.startService(close.putExtra("sequence", solution.dropLast(1)))
            Thread.sleep(400)
            assertEquals(kind, Ringer.ringing.value)
            ctx.startService(close.putExtra("sequence", solution))
            ui.waitUntil(10000) { Ringer.ringing.value == null }
        } finally { ctx.stopService(Intent(ctx, Ringer::class.java)) }
    }
}
