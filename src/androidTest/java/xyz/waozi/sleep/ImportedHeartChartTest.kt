package xyz.waozi.sleep

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import java.io.File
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

    @Test fun bluetoothSummaryAndInspectionIncludeIntermediateBeats() {
        val night = Night(60000, 70000)
        val data = heartNight(sequenceOf("0,60,start,1,900", "1000,99,rr,1,920", "2000,51,rr,1,950"), 10000)
        ui.runOnUiThread { ui.activity.setContent { HeartChart(night, data, "Bluetooth heart rate") } }
        ui.onNodeWithText("70 bpm average").assertIsDisplayed()
        ui.onNodeWithText("51–99 bpm · 3 readings").assertIsDisplayed()
        ui.onNodeWithText("Inspect readings").performClick()
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1f) }
        ui.onNodeWithText("· 99 bpm", substring = true).assertIsDisplayed()
    }

    @Test fun stepBetweenReadingsInADenseNight() {
        val night = Night(60000, 60000 + 28800000)
        val data = HeartNight(List(28800) { HeartPoint(it * 1000L, 60 + it % 10) }, null)
        ui.runOnUiThread { ui.activity.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) { HeartChart(night, data, "Bluetooth heart rate") }
        } }
        ui.onNodeWithText("Inspect readings").performScrollTo().performClick()
        ui.onNodeWithText("Earlier").assertIsNotEnabled()
        ui.onNodeWithText("Later").performScrollTo().performClick()
        ui.onNodeWithText("Reading 2 of 28800").assertExists()
        ui.onNodeWithText("· 61 bpm", substring = true).assertExists()
        ui.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))
            .performSemanticsAction(SemanticsActions.SetProgress) { it(28799f) }
        ui.onNodeWithText("Later").assertIsNotEnabled()
        ui.onNodeWithText("Earlier").performScrollTo().performClick()
        ui.onNodeWithText("Reading 28799 of 28800").assertExists()
        ui.onNodeWithText("· 68 bpm", substring = true).assertExists()
        ui.onNodeWithText("Hide readings").performScrollTo().performClick()
        ui.onNodeWithText("Inspect readings").assertExists()
    }

    @Test fun patternsKeepSourcesSeparateAndGiveEachNightEqualWeight() {
        val first = Night(1234000, 1244000, importedHeart = "0,50\n1000,60\n2000,70")
        val second = Night(87634000, 87644000, importedHeart = "0,80")
        val directory = File(ui.activity.noBackupFilesDir, "heart")
        directory.mkdirs()
        val file = File(directory, "${first.start}.csv")
        check(file.createNewFile())
        try {
            file.writeText("0,90,start,3,1024,960,1024\n")
            ui.runOnUiThread { ui.activity.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) { HeartPatterns(listOf(first, second)) }
            } }
            ui.onNodeWithText("Compare heart rate").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText("RMSSD").fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("%.1f bpm · average of 2 nightly values".format(70.0)).assertExists()
            ui.onNodeWithText("Bluetooth monitor").assertExists()
            ui.onNodeWithText("RMSSD").performScrollTo().performClick()
            ui.onNodeWithText("%.1f ms".format(62.5), substring = true).assertExists()
            ui.onNodeWithText("Hide heart trends").performScrollTo().performClick()
            ui.onNodeWithText("Bluetooth monitor").assertDoesNotExist()
        } finally { file.delete() }
    }
}
