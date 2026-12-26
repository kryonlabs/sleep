package xyz.waozi.sleep

import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.activity.compose.setContent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class SheepTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun wrongSheepRestartsTheThreeRounds() {
        ui.runOnUiThread { ui.activity.setContent {
            var answer by remember { mutableStateOf("") }
            SheepChallenge("308", answer) { answer = it }
        } }
        fun correct() = ui.onNodeWithContentDescription("Sleeping sheep").performClick()
        correct()
        ui.onAllNodesWithContentDescription("Awake sheep")[0].performClick()
        ui.onNodeWithText("Tap the sleeping sheep · 1 of 3").assertExists()
        repeat(3) { round ->
            ui.onNodeWithText("Tap the sleeping sheep · ${round + 1} of 3").assertIsDisplayed()
            correct()
        }
        ui.onNodeWithText("All three sheep are awake").assertExists()
    }
}
