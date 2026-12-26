package xyz.waozi.sleep

import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class AppearanceTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun browseAndSearch() {
        for (tab in listOf("Tonight", "Alarms", "Diary", "Relax", "Settings")) {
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
