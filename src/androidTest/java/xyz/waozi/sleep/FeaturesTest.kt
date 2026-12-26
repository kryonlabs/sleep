package xyz.waozi.sleep

import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FeaturesTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test fun diaryRoundTripPreservesExistingEntries() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ui.activity, SleepDb::class.java).build()
        try {
            val store = db.store()
            val original = Night(1000, 2000, "AZ", "Dream\n🌙", 4, "#travel")
            val output = ByteArrayOutputStream()
            writeDiary(output, listOf(original, Night(3000, 4000), Night(5000)))
            val restored = readDiary(ByteArrayInputStream(output.toByteArray()))
            assertEquals(original, restored.first())
            val existing = Night(3500, 4500, note = "keep")
            store.save(existing)
            assertEquals(1, store.importNights(restored))
            assertEquals(0, store.importNights(restored))
            assertEquals(listOf(existing, original), store.records())
            assertTrue(runCatching { store.importNights(listOf(Night(5000, 7000), Night(6000, 8000))) }.isFailure)
            assertEquals(2, store.records().size)
        } finally { db.close() }
    }

    @Test fun challengeRejectsBypassAndAllowsCorrectAnswer() {
        val ctx = ui.activity
        val alarm = Wake(772, 420, snooze = now() + 5000, label = "Puzzle", challenge = true,
            snoozeLimit = 0, vibrate = false, fadeSeconds = 30)
        fun command(action: String, answer: Int = -1) {
            ctx.startService(Intent(ctx, Ringer::class.java).setAction(action).putExtra("answer", answer))
        }
        try {
            runBlocking { ctx.change(alarm) }
            ui.waitUntil(25000) { Ringer.ringing.value == alarm.label }
            command(Ringer.SNOOZE)
            command(Ringer.DISMISS, 0)
            Thread.sleep(500)
            assertEquals(alarm.label, Ringer.ringing.value)
            val problem = Ringer.problem.value
            command(Ringer.DISMISS, problem.first + problem.second)
            ui.waitUntil(10000) { Ringer.ringing.value == null }
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
            runBlocking { ctx.change(alarm, true) }
        }
    }

    @Test fun relaxationAndSettings() {
        val ctx = ui.activity
        try {
            ui.onNodeWithText("Relax").performClick()
            ui.onNodeWithText("Play sounds").performScrollTo().performClick()
            ui.waitUntil(12000) { WindDownService.until.value > 0 }
            ui.onNodeWithText("Stop ·", substring = true).performScrollTo().performClick()
            ui.waitUntil(10000) { WindDownService.until.value == 0L }
            ui.onNodeWithText("Start breathing guide").performScrollTo().performClick()
            ui.onNodeWithText("End guide").performScrollTo().performClick()
            ui.onNodeWithText("Settings").performClick()
            ui.onNodeWithText("Bedtime reminder").assertExists()
            ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Restore"))
        } finally { ctx.stopService(Intent(ctx, WindDownService::class.java)) }
    }
}
