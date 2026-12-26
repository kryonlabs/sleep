package xyz.waozi.sleep

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.health.connect.client.records.SleepSessionRecord as Session
import org.junit.Rule
import org.junit.Test

class StageInspectionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun stepThroughAnUnclassifiedGap() {
        val night = Night(60000, 300000, importedStages = encodeStages(listOf(
            StageSpan(60000, 120000, Session.STAGE_TYPE_DEEP),
            StageSpan(180000, 300000, Session.STAGE_TYPE_REM),
        )))
        ui.runOnUiThread { ui.activity.setContent { Column { HealthStages(night) } } }
        ui.onNodeWithText("Sleep as Android stages").assertIsDisplayed()
        ui.onNodeWithText("Inspect stages").performClick()
        ui.onNodeWithText("Earlier").assertIsNotEnabled()
        ui.onNodeWithText("Later").performClick()
        val gap = "${clock(120000).format(timeFormat)} – ${clock(180000).format(timeFormat)}"
        ui.onNodeWithText("Missing or conflicting · $gap · 0h 1m").assertIsDisplayed()
        ui.onNodeWithText("Later").performClick()
        ui.onNodeWithText("Later").assertIsNotEnabled()
        ui.onNodeWithText("Earlier").performClick()
        ui.onNodeWithText("Hide intervals").performClick()
        ui.onNodeWithText("Inspect stages").assertIsDisplayed()
    }
}
