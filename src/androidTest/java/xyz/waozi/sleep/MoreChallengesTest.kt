package xyz.waozi.sleep

import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class MoreChallengesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun privacyControlsStartOff() {
        val ctx = ui.activity
        assertFalse(ctx.autoPrefs.contains("since"))
        assertFalse(SleepAudio.enabled(ctx))
        assertFalse(Sonar.selected(ctx))
        assertNull(ctx.backupTree)
        for (channel in AutomationChannel.entries) assertFalse(Automation.read(ctx, channel).enabled)
        ui.onNodeWithText("Settings").performClick()
        for (title in listOf("Daily diary backups", "Health Connect", "Automatic sleep detection", "Automation")) {
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
            ui.onNodeWithText(title).assertExists()
        }
        assertFalse(ctx.autoPrefs.contains("since"))
    }

    @Test fun barcodePracticeRequiresPairingInEditor() {
        val key = scanKey("CODE_39:WAKE42".toByteArray())
        ui.runOnUiThread { ui.activity.setContent {
            var alarm by remember { mutableStateOf(Wake(775, 420, challenge = true, puzzle = "Barcode:$key")) }
            Column(Modifier.verticalScroll(rememberScrollState())) { AlarmOptions(alarm) { alarm = it } }
        } }
        ui.onNodeWithText("Barcode").assertIsSelected()
        ui.onNodeWithText("Try Barcode challenge").performScrollTo().performClick()
        ui.onNodeWithText("Practice · Barcode").assertExists()
        ui.onNodeWithText("Challenge complete").assertDoesNotExist()
        ui.onNodeWithText("Close").performClick()
        ui.onNodeWithText("Paired · scan a different one").performScrollTo().performClick()
        ui.onNodeWithText("Try Barcode challenge").assertDoesNotExist()
        ui.onNodeWithText("QR").performScrollTo().performClick().assertIsSelected()
        ui.onNodeWithText("Barcode").assertIsNotSelected()
    }

    @Test fun pairedChallengeRejectsAnotherCode() {
        val ctx = ui.activity
        val key = scanKey("original".toByteArray())
        for (kind in listOf("QR", "Barcode", "NFC")) {
            val w = Wake(775, 420, challenge = true, puzzle = "$kind:$key", label = kind,
                vibrate = false, fadeSeconds = 60)
            try {
                ctx.startForegroundService(Intent(ctx, Ringer::class.java).putExtra("wake", w).putExtra("id", w.id))
                ui.waitUntil(10000) { Ringer.ringing.value == kind }
                val close = Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS)
                ctx.startService(close.putExtra("sequence", scanKey("other".toByteArray())))
                Thread.sleep(400)
                assertEquals(kind, Ringer.ringing.value)
                ctx.startService(close.putExtra("sequence", key))
                ui.waitUntil(10000) { Ringer.ringing.value == null }
            } finally { ctx.stopService(Intent(ctx, Ringer::class.java)) }
        }
    }

    @Test fun pianoPlaysAndChecksTheMelody() {
        ui.runOnUiThread { ui.activity.setContent {
            var answer by remember { mutableStateOf("") }
            PianoChallenge("024", answer) { answer = it }
        } }
        ui.waitUntil(10000) { ui.onAllNodesWithText("Repeat the melody", substring = true).fetchSemanticsNodes().isNotEmpty() }
        for ((key, count) in listOf("C" to 1, "D" to 0, "C" to 1, "E" to 2, "G" to 3)) {
            ui.onNodeWithText(key).performClick()
            ui.onNodeWithText("Repeat the melody · $count of 3").assertExists()
        }
        ui.onNodeWithText("Repeat the melody · 3 of 3").assertExists()
    }

    @Test fun matchingCardsAndFlagsRequireAllRounds() {
        var game by mutableIntStateOf(0)
        ui.runOnUiThread { ui.activity.setContent {
            androidx.compose.foundation.layout.Column {
                when (game) {
                    0 -> PairsChallenge("77") { game++ }
                    1 -> FlagsChallenge("77") { game++ }
                    else -> androidx.compose.material3.Text("Solved both")
                }
            }
        } }
        ui.waitUntil(10000) { ui.onAllNodesWithText("Find the pairs", substring = true).fetchSemanticsNodes().isNotEmpty() }
        val deck = pairDeck(77)
        for (symbol in deck.distinct()) {
            for (i in deck.indices.filter { deck[it] == symbol }) ui.onNodeWithText((i + 1).toString()).performClick()
        }
        for ((flag, choices) in flagRounds(77)) {
            ui.onNodeWithText(choices.first { it != flag.country }).performClick()
            ui.onNodeWithText("Try again").assertExists()
            ui.onNodeWithText(flag.country).performClick()
        }
        ui.onNodeWithText("Solved both").assertExists()
    }
}
