package xyz.waozi.sleep

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*

class DreamTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun dismissalChecksAndSavesDream() {
        val ctx = ui.activity
        val store = ctx.app.store
        val alarm = Wake(779, 420, label = "Dream", challenge = true, puzzle = "Dream diary", vibrate = false, fadeSeconds = 60)
        val dream = "I was floating above a lake"
        fun dismiss(text: String) {
            ctx.startService(Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS).putExtra("sequence", text))
        }
        try {
            ctx.startForegroundService(Intent(ctx, Ringer::class.java).putExtra("wake", alarm).putExtra("id", alarm.id))
            ui.waitUntil(10000) { Ringer.ringing.value == "Dream" }
            dismiss("............")
            Thread.sleep(400)
            Assert.assertEquals("Dream", Ringer.ringing.value)
            dismiss(dream)
            ui.waitUntil(10000) { Ringer.ringing.value == null && runBlocking { store.dreams().first().any { it.text == dream } } }
            ui.onNodeWithText("Sleep log").performClick()
            ui.onNodeWithContentDescription("Dream diary").performClick()
            ui.waitUntil(10000) { ui.onAllNodesWithText(dream).fetchSemanticsNodes().isNotEmpty() }
            ui.onNodeWithText("Delete").performClick()
            ui.onNodeWithText("Delete").performClick()
            ui.waitUntil(10000) { runBlocking { store.dreams().first().isEmpty() } }
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
            runBlocking { store.dreams().first().filter { it.text == dream }.forEach { store.remove(it) } }
        }
    }
}
