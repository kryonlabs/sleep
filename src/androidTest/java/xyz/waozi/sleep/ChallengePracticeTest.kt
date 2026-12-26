package xyz.waozi.sleep

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChallengePracticeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun oddSymbolAlarmRejectsPartialAnswer() {
        val ctx = ui.activity
        val alarm = Wake(779, 420, label = "Odd symbols", challenge = true, puzzle = "Odd one out",
            snoozeLimit = 0, vibrate = false, fadeSeconds = 30)
        try {
            ctx.startForegroundService(Intent(ctx, Ringer::class.java).putExtra("wake", alarm)
                .putExtra("id", alarm.id).putExtra("occurrence", now()))
            ui.waitUntil(12000) { Ringer.ringing.value == alarm.label }
            val close = Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS)
            val solution = Ringer.sequence.value.replace(":", "/taps:")
            ctx.startService(close.putExtra("sequence", solution.dropLast(1)))
            Thread.sleep(400)
            assertEquals(alarm.label, Ringer.ringing.value)
            ctx.startService(close.putExtra("sequence", solution))
            ui.waitUntil(10000) { Ringer.ringing.value == null }
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
        }
    }

    @Test fun oddSymbolResetsAfterMistakeAndCompletesThreeRounds() {
        ui.runOnUiThread { ui.activity.setContent { ChallengePractice("Odd one out") } }
        ui.onNodeWithText("Try Odd one out challenge").performClick()
        fun tapSymbol(unique: Boolean) {
            val symbols = "68MWEFPQ35HN".map { it.toString() }
            val symbol = symbols.single {
                ui.onAllNodesWithText(it).fetchSemanticsNodes().size == if (unique) 1 else 8
            }
            ui.onAllNodesWithText(symbol)[0].performScrollTo().performClick()
        }
        tapSymbol(true)
        ui.onNodeWithText("Find the different symbol · 2 of 3").assertExists()
        tapSymbol(false)
        ui.onNodeWithText("Try again · Find the different symbol").assertExists()
        repeat(3) { tapSymbol(true) }
        ui.onNodeWithText("Challenge complete").assertExists()
    }

    @Test fun practiceRunsIndependentlyOfTheRinger() {
        val before = Ringer.controls.value
        ui.runOnUiThread { ui.activity.setContent { ChallengePractice("Numbers") } }
        ui.onNodeWithText("Try Numbers challenge").performClick()
        for (number in 1..9) ui.onNodeWithText(number.toString()).performScrollTo().performClick()
        ui.onNodeWithText("Challenge complete").assertIsDisplayed()
        ui.onNodeWithText("Try again").performClick()
        ui.onNodeWithText("Tap 1 of 9").assertExists()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("Practice · Numbers").assertDoesNotExist()
        assertEquals(before, Ringer.controls.value)
    }
}
