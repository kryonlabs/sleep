package xyz.waozi.sleep

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class ImportedHeartChartTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun twoReadingsCanBeSelectedWithoutDraggingToTheVeryEnd() {
        val csv = """Id,Tz,From,To,Sched,Hours,Rating,Comment,Event,Event
            |60000,UTC,01. 01. 1970 0:01,01. 01. 1970 1:01,,1,0,,HR-75000-61,HR-95000-73
        """.trimMargin()
        val night = readSleepExport(csv.byteInputStream()).single()
        val data = heartNight(night.importedHeart.lineSequence(), night.end - night.start)
        ui.runOnUiThread { ui.activity.setContent { HeartChart(night, data, "Sleep as Android heart rate") } }
        ui.onNodeWithText("67 bpm average").assertIsDisplayed()
        ui.onNodeWithText("Nightly RMSSD", substring = true).assertDoesNotExist()
        ui.onNodeWithText("Inspect readings").performClick()
        ui.onNodeWithText("· 61 bpm", substring = true).assertIsDisplayed()
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress)).performSemanticsAction(SemanticsActions.SetProgress) { it(0.8f) }
        ui.onNodeWithText("· 73 bpm", substring = true).assertIsDisplayed()
    }
}
