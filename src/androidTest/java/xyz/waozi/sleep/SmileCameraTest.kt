package xyz.waozi.sleep

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class SmileCameraTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun practiceProcessesFrontCameraFramesAndReopensAfterClose() {
        val context = ui.activity
        ui.runOnUiThread { context.setContent { ChallengePractice("Smile") } }
        val start = ui.onNodeWithText("Try Smile challenge")
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            start.performClick()
            ui.onNodeWithText("Allow camera").assertExists()
            ui.onNodeWithText("Challenge complete").assertDoesNotExist()
            ui.onNodeWithText("Close").performClick()
            InstrumentationRegistry.getInstrumentation().uiAutomation.grantRuntimePermission(
                context.packageName, Manifest.permission.CAMERA)
        }
        // Each of these messages requires a successful result from the bundled detector.
        val processed = listOf("Face the camera in good light.", "Smile at the camera.",
            "Keep only your face in view.", "Hold that smile…", "Challenge complete")
            .map { hasText(it) }.reduce { a, b -> a or b }
        repeat(2) {
            start.performClick()
            ui.waitUntil(20000) { ui.onAllNodes(processed).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Close").performClick()
            ui.onNodeWithText("Practice · Smile").assertDoesNotExist()
            assertEquals("", Ringer.smile.value)
        }
    }

    @Test fun dismissalIntentAloneCannotConfirmASmile() {
        val context = ui.activity
        val alarm = Wake(781, 420, label = "Smile test", challenge = true, puzzle = "Smile",
            snoozeLimit = 0, vibrate = false, fadeSeconds = 30)
        try {
            context.startForegroundService(Intent(context, Ringer::class.java).putExtra("wake", alarm)
                .putExtra("id", alarm.id).putExtra("occurrence", now()))
            ui.waitUntil(12000) { Ringer.ringing.value == alarm.label }
            context.startService(Intent(context, Ringer::class.java).setAction(Ringer.DISMISS)
                .putExtra("sequence", Ringer.sequence.value))
            Thread.sleep(400)
            assertEquals(alarm.label, Ringer.ringing.value)
        } finally {
            context.stopService(Intent(context, Ringer::class.java))
            ui.waitUntil(10000) { Ringer.ringing.value == null }
        }
    }
}
