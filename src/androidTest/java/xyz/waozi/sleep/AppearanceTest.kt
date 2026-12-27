package xyz.waozi.sleep

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class AppearanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun backupDetailsAreOptionalAndImportersRemainReachable() {
        ui.onNodeWithText("Settings").performClick()
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("Sleep log backups")
        ui.onNodeWithText("Sleep log backup").assertExists()
        ui.onNodeWithText("Restore").assertHasClickAction()
        ui.onNodeWithText("Export").assertHasClickAction()
        ui.onNodeWithText("Backups exclude dreams", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Plees Tracker · CSV").assertDoesNotExist()
        ui.onNodeWithText("Import from another app").performScrollTo().performClick()
        ui.onNodeWithText("Sleep as Android · CSV or ZIP").assertHasClickAction()
        ui.onNodeWithText("Plees Tracker · CSV").performScrollTo().assertIsDisplayed()
        ui.onNodeWithText("Hide import options").performScrollTo().performClick()
        ui.onNodeWithText("What’s included?").performScrollTo().performClick()
        ui.onNodeWithText("Restore skips overlapping nights.", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun eachTabKeepsItsPlaceAndReselectingScrollsToTop() {
        ui.onNodeWithText("Settings").performClick()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Hue sunrise"))
        ui.onNodeWithText("Hue sunrise").assertIsDisplayed()
        ui.onNodeWithText("Alarms").performClick()
        ui.onNodeWithText("Add alarm", substring = true).assertIsDisplayed()
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.onNodeWithText("Hue sunrise").assertIsDisplayed()
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Hue sunrise").assertIsDisplayed()
        ui.onNode(hasText("Settings") and hasClickAction()).performClick()
        ui.onNodeWithText("Search settings").assertIsDisplayed()
    }

    @Test fun backOnlyClosesSearchOnTheSleepLogTab() {
        ui.onNodeWithText("Sleep log").performClick()
        ui.onNodeWithContentDescription("Search sleep log").performClick()
        ui.onNodeWithText("Notes, tags or YYYY-MM-DD").assertIsDisplayed()
        ui.onNodeWithText("Settings").performClick()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNode(hasText("Tonight") and hasClickAction()).assertIsSelected()
        ui.onNodeWithText("Sleep log").performClick()
        ui.onNodeWithText("Notes, tags or YYYY-MM-DD").assertIsDisplayed()
        ui.runOnUiThread { ui.activity.onBackPressedDispatcher.onBackPressed() }
        ui.onNodeWithText("Notes, tags or YYYY-MM-DD").assertDoesNotExist()
        ui.onNode(hasText("Sleep log") and hasClickAction()).assertIsSelected()
    }

    @Test fun browseAndSearch() {
        for (tab in listOf("Tonight", "Alarms", "Sleep log", "Relax", "Settings")) {
            ui.onNode(hasText(tab) and hasClickAction()).performClick().assertIsSelected()
            ui.waitForIdle()
            val bitmap = ui.onRoot().captureToImage().asAndroidBitmap()
            ui.activity.openFileOutput("screen-$tab.png", 0).use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        ui.onAllNodes(hasSetTextAction())[0].performTextInput("hue")
        ui.onNodeWithText("Hue sunrise").assertExists()
        ui.onNodeWithText("Bedtime reminder").assertDoesNotExist()
        ui.onAllNodes(hasSetTextAction())[0].performTextReplacement("bluetooth")
        ui.onNodeWithText("Overnight heart rate").assertExists()
        ui.onNodeWithText("Hue sunrise").assertDoesNotExist()
        ui.onNodeWithContentDescription("Clear settings search").performClick()
        ui.onNodeWithText("Bedtime reminder").assertExists()
    }
}
