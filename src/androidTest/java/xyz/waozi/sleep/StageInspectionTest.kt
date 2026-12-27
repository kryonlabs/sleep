package xyz.waozi.sleep

import android.content.Context
import androidx.activity.compose.setContent
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.health.connect.client.records.SleepSessionRecord as Session
import org.junit.Rule
import org.junit.Test

class StageInspectionTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun removeBothWearableChartsWithoutRemovingCsvStages() {
        val entry = Night(120000, 360000, importedStages = encodeStages(listOf(
            StageSpan(120000, 360000, Session.STAGE_TYPE_LIGHT)
        )))
        val prefs = ui.activity.getSharedPreferences("health_stages", Context.MODE_PRIVATE)
        val key = "${entry.start}-${entry.end}"
        check(!prefs.contains(key))
        val saved = encodeHealthStages(mapOf(
            "first.watch" to listOf(StageSpan(entry.start, entry.end, Session.STAGE_TYPE_DEEP)),
            "second.watch" to listOf(StageSpan(entry.start, entry.end, Session.STAGE_TYPE_REM)),
        ))
        try {
            prefs.edit().putString(key, saved).apply()
            ui.runOnUiThread { ui.activity.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) { HealthStages(entry) }
            } }
            ui.waitUntil(10000) { ui.onAllNodesWithText("Remove saved stages").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Health Connect stages · first.watch").assertExists()
            ui.onNodeWithText("Health Connect stages · second.watch").assertExists()
            ui.onNodeWithText("Remove saved stages").performScrollTo().performClick()
            ui.onNodeWithText("Health Connect stages", substring = true).assertDoesNotExist()
            ui.onNodeWithText("Sleep as Android stages").assertExists()
            check(!prefs.contains(key))
        } finally { prefs.edit().remove(key).apply() }
    }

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
