package xyz.waozi.sleep

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MonitorCheckTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun backgroundingSettingsEndsAnActiveMonitorCheck() {
        val prefs = Heart.prefs(ui.activity)
        prefs.edit().putString("address", "invalid").apply()
        try {
            ui.runOnUiThread { ui.activity.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) { HeartSettings(false) }
            } }
            ui.onNodeWithText("Check monitor").performScrollTo().performClick()
            ui.onNodeWithText("Stop check").assertExists()
            ui.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
            assertNull(Heart.status.value)
            ui.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            ui.onNodeWithText("Stop check").assertDoesNotExist()
            ui.onNodeWithText("Find monitor").assertExists()
        } finally {
            Heart.stop()
            prefs.edit().clear().apply()
        }
    }

    @Test fun failedCheckDoesNotRecordOrStopTheNextNight() {
        val context = ui.activity.applicationContext
        val prefs = Heart.prefs(context)
        val files = File(context.noBackupFilesDir, "heart")
        val before = files.list()?.toSet().orEmpty()
        prefs.edit().putString("address", "invalid").putBoolean("enabled", true).apply()
        try {
            ui.runOnUiThread { ui.activity.setContent {
                Column(Modifier.verticalScroll(rememberScrollState())) { HeartSettings(false) }
            } }
            ui.onNodeWithText("Check monitor").performScrollTo().performClick()
            ui.onNodeWithText("Check Bluetooth and reconnect your monitor.").assertExists()
            ui.onNodeWithText("Stop check").performScrollTo().performClick()
            ui.waitForIdle()
            assertNull(Heart.status.value)
            assertEquals(before, files.list()?.toSet().orEmpty())
            val owner = Any()
            assertTrue(Heart.checkMonitor(context, owner))
            assertFalse(Heart.checkMonitor(context, Any()))
            Heart.start(context, 123L)
            Heart.endCheck(owner)
            assertNotNull(Heart.status.value)
            assertFalse(Heart.checkMonitor(context, owner))
            assertNull(Heart.batteryAtConnect.value)
        } finally {
            Heart.stop()
            prefs.edit().clear().apply()
        }
    }
}
