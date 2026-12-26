package xyz.waozi.sleep

import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ChallengePracticeTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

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
