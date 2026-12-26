package xyz.waozi.sleep

import android.content.Intent
import android.provider.AlarmClock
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
            val original = Night(1000, 2000, "AZ", "Dream\n🌙", 4, "#travel", sonar = true)
            val output = ByteArrayOutputStream()
            writeDiary(output, listOf(original.copy(importedHeart = "230,73"), Night(3000, 4000), Night(5000)))
            assertFalse(output.toString("UTF-8").contains("230,73"))
            val restored = readDiary(ByteArrayInputStream(output.toByteArray()))
            assertEquals(original, restored.first())
            val existing = Night(3500, 4500, note = "keep")
            store.save(existing)
            assertEquals(1, store.importNights(restored))
            assertEquals(0, store.importNights(restored))
            assertEquals(listOf(existing, original), store.records())
            assertTrue(runCatching { store.importNights(listOf(Night(5000, 7000), Night(6000, 8000))) }.isFailure)
            assertEquals(2, store.records().size)
            assertEquals(0, store.retime(3500, 1500, 4000))
            assertEquals(0, store.retime(1000, 1500, 2500))
            assertEquals(1, store.retime(3500, 3000, 5000))
            assertEquals("keep", store.records().first().note)
        } finally { db.close() }
    }

    @Test fun importedHeartAndStagesCanBeDeletedIndependently() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ui.activity, SleepDb::class.java).build()
        try {
            val store = db.store()
            val night = Night(1000, 2000, note = "keep", importedStages = "1000,1500,4", importedHeart = "200,62")
            assertEquals(1, store.importNights(listOf(night)))
            assertEquals(0, store.importNights(listOf(Night(1000, 2000))))
            assertEquals(0, store.importNights(listOf(Night(1500, 2500, importedHeart = "100,75"))))
            store.clearImportedHeart(1000, 2500)
            store.clearImportedHeart(500, 2000)
            assertEquals(night, store.records().single())
            store.clearImportedHeart(1000, 2000)
            assertEquals(night.copy(importedHeart = ""), store.records().single())
            store.save(night)
            store.clearImportedStages(1000, 2000)
            assertEquals(night.copy(importedStages = ""), store.records().single())
            store.remove(1000)
            assertTrue(store.records().isEmpty())
        } finally { db.close() }
    }

    @Test fun onlySuccessfulRetimeClearsImportedHeartAndStages() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(ui.activity, SleepDb::class.java).build()
        try {
            val store = db.store()
            val night = Night(1000, 2000, note = "keep", importedStages = "1000,1500,4", importedHeart = "200,62")
            val next = Night(2000, 3000, importedHeart = "200,65")
            store.importNights(listOf(night, next))
            assertEquals(0, store.retime(1000, 800, 2100))
            assertEquals(listOf(next, night), store.records())
            assertEquals(1, store.retime(1000, 800, 1800))
            assertEquals(listOf(next, Night(800, 1800, note = "keep")), store.records())
        } finally { db.close() }
    }

    @Test fun upgradeV8PreservesStagesAndStartsWithEmptyHeart() = runBlocking {
        val ctx = ui.activity
        val name = "upgrade-v8-test.db"
        try {
            ctx.openOrCreateDatabase(name, 0, null).use { db ->
                db.execSQL("""CREATE TABLE IF NOT EXISTS `Night` (`start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `movement` TEXT NOT NULL, `note` TEXT NOT NULL, `rating` INTEGER NOT NULL DEFAULT 0, `tags` TEXT NOT NULL DEFAULT '', `sonar` INTEGER NOT NULL DEFAULT 0, `importedStages` TEXT NOT NULL DEFAULT '', PRIMARY KEY(`start`))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS `Wake` (`id` INTEGER NOT NULL, `minute` INTEGER NOT NULL, `days` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `snooze` INTEGER NOT NULL, `label` TEXT NOT NULL, `smart` INTEGER NOT NULL, `skipUntil` INTEGER NOT NULL, `snoozeMinutes` INTEGER NOT NULL DEFAULT 10, `snoozeLimit` INTEGER NOT NULL DEFAULT -1, `snoozeCount` INTEGER NOT NULL DEFAULT 0, `windowMinutes` INTEGER NOT NULL DEFAULT 20, `vibrate` INTEGER NOT NULL DEFAULT 1, `fadeSeconds` INTEGER NOT NULL DEFAULT 0, `challenge` INTEGER NOT NULL DEFAULT 0, `tone` TEXT NOT NULL DEFAULT '', `puzzle` TEXT NOT NULL DEFAULT 'Math', `checkMinutes` INTEGER NOT NULL DEFAULT 0, `checkAt` INTEGER NOT NULL DEFAULT 0, `fixedAt` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))""")
                db.execSQL("""CREATE TABLE IF NOT EXISTS `Dream` (`stamp` INTEGER NOT NULL, `text` TEXT NOT NULL, PRIMARY KEY(`stamp`))""")
                db.execSQL("INSERT INTO Night VALUES (1000, 2000, '', 'keep', 4, '#travel', 1, '1000,1500,4')")
                db.version = 8
            }
            val db = Room.databaseBuilder(ctx, SleepDb::class.java, name).build()
            try {
                val original = Night(1000, 2000, note = "keep", rating = 4, tags = "#travel", sonar = true,
                    importedStages = "1000,1500,4")
                assertEquals(original, db.store().records().single())
                val updated = original.copy(importedHeart = "200,62")
                db.store().save(updated)
                assertEquals(updated, db.store().records().single())
            } finally { db.close() }
        } finally { ctx.deleteDatabase(name) }
    }

    @Test fun upgradeExistingAlarmsAndDiary() = runBlocking {
        val ctx = ui.activity
        val name = "upgrade-test.db"
        ctx.openOrCreateDatabase(name, 0, null).use { db ->
            db.execSQL("""CREATE TABLE IF NOT EXISTS `Night` (`start` INTEGER NOT NULL, `end` INTEGER NOT NULL, `movement` TEXT NOT NULL, `note` TEXT NOT NULL, PRIMARY KEY(`start`))""")
            db.execSQL("""CREATE TABLE IF NOT EXISTS `Wake` (`id` INTEGER NOT NULL, `minute` INTEGER NOT NULL, `days` INTEGER NOT NULL, `enabled` INTEGER NOT NULL, `snooze` INTEGER NOT NULL, `label` TEXT NOT NULL, `smart` INTEGER NOT NULL, `skipUntil` INTEGER NOT NULL, PRIMARY KEY(`id`))""")
            db.execSQL("INSERT INTO Night VALUES (100, 200, 'AZ', 'Original')")
            db.execSQL("INSERT INTO Wake VALUES (9, 420, 31, 1, 0, 'Weekdays', 1, 0)")
            db.version = 1
        }
        val db = Room.databaseBuilder(ctx, SleepDb::class.java, name).build()
        try {
            assertEquals(Night(100, 200, "AZ", "Original"), db.store().records().single())
            assertEquals(Wake(9, 420, 31, label = "Weekdays", smart = true), db.store().alarm(9))
        } finally { db.close(); ctx.deleteDatabase(name) }
    }

    @Test fun androidAlarmRequestsRemainDrafts() {
        val ctx = ui.activity
        val intent = Intent(ctx, MainActivity::class.java).setAction(AlarmClock.ACTION_SET_ALARM)
            .putExtra(AlarmClock.EXTRA_HOUR, 6).putExtra(AlarmClock.EXTRA_MINUTES, 15)
            .putExtra(AlarmClock.EXTRA_MESSAGE, "Flight").putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, arrayListOf(1, 2, 7))
        val wake = alarmDraftFrom(intent)
        assertEquals(375, wake.minute)
        assertEquals(97, wake.days)
        ctx.startActivity(intent)
        ui.waitUntil(10000) { ui.onAllNodesWithText("Flight").fetchSemanticsNodes().isNotEmpty() }
        ui.activityRule.scenario.recreate()
        ui.onNodeWithText("Flight").assertExists()
        ui.onNodeWithText("Cancel").performClick()
        assertFalse(runBlocking { ctx.app.store.enabled().any { it.label == "Flight" } })
    }

    @Test fun challengeRejectsBypassAndAllowsCorrectAnswer() {
        val ctx = ui.activity
        val alarm = Wake(772, 420, snooze = now() + 5000, label = "Puzzle", challenge = true, checkMinutes = 2,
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
            val stamp = now()
            command(Ringer.DISMISS, problem.first + problem.second)
            ui.waitUntil(10000) { Ringer.ringing.value == null }
            ui.waitUntil(10000) { runBlocking { (ctx.app.store.alarm(alarm.id)?.checkAt ?: 0L) >= stamp + 120000 } }
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
            runBlocking { ctx.change(alarm, true) }
        }
    }

    @Test fun sequenceChallengesRejectAnEmptyAnswer() {
        val ctx = ui.activity
        for (puzzle in listOf("Memory", "Typing", "Sheep")) {
            val alarm = Wake(773, 420, label = puzzle, challenge = true, puzzle = puzzle,
                snoozeLimit = 0, vibrate = false, fadeSeconds = 30)
            try {
                ctx.startForegroundService(Intent(ctx, Ringer::class.java).putExtra("wake", alarm)
                    .putExtra("id", alarm.id).putExtra("occurrence", now()))
                ui.waitUntil(12000) { Ringer.ringing.value == puzzle }
                val close = Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS)
                ctx.startService(close.putExtra("sequence", ""))
                Thread.sleep(400)
                assertEquals(puzzle, Ringer.ringing.value)
                val sequence = Ringer.sequence.value
                if (puzzle == "Memory") assertEquals(5, sequence.toSet().size)
                else if (puzzle == "Sheep") {
                    assertEquals(3, sequence.toSet().size)
                    assertTrue(sequence.all { it in '0'..'8' })
                } else assertEquals(3, sequence.split(" ").size)
                ctx.startService(close.putExtra("sequence", sequence))
                ui.waitUntil(10000) { Ringer.ringing.value == null }
            } finally { ctx.stopService(Intent(ctx, Ringer::class.java)) }
        }
    }

    @Test fun wakeCheckConfirmsOnlyTheCurrentPromptAndRingsOnTimeout() {
        val ctx = ui.activity
        val store = ctx.app.store
        val alarm = Wake(774, 420, days = 127, vibrate = false, fadeSeconds = 30,
            label = "Check", checkMinutes = 2, checkAt = now() - 1000)
        fun deliver(w: Wake) {
            ctx.sendBroadcast(Intent(ctx, AlarmReceiver::class.java).setAction("xyz.waozi.sleep.CHECK")
                .putExtra("id", w.id).putExtra("at", w.checkAt))
        }
        val manager = ctx.getSystemService(android.app.NotificationManager::class.java)!!
        fun prompt() = manager.activeNotifications.firstOrNull { it.tag == "awake" && it.id == alarm.id }
        try {
            runBlocking { store.save(alarm) }
            deliver(alarm)
            ui.waitUntil(10000) { prompt() != null }
            ctx.sendBroadcast(ctx.confirmAwake(alarm.copy(checkAt = alarm.checkAt - 1)))
            Thread.sleep(400)
            assertNotNull(prompt())
            prompt()!!.notification.actions.single().actionIntent.send()
            ui.waitUntil(10000) { runBlocking { store.alarm(alarm.id)?.checkAt == 0L } }
            assertEquals(alarm.copy(checkAt = 0), runBlocking { store.alarm(alarm.id) })
            val missed = alarm.copy(checkAt = now() - 61000)
            runBlocking { store.save(missed) }
            deliver(missed)
            ui.waitUntil(10000) { Ringer.ringing.value == alarm.label }
            assertEquals(0, Ringer.controls.value!!.checkMinutes)
            assertFalse(Ringer.controls.value!!.canSnooze)
            ctx.startService(Intent(ctx, Ringer::class.java).setAction(Ringer.DISMISS))
            ui.waitUntil(10000) { Ringer.ringing.value == null }
            assertEquals(alarm.copy(checkAt = 0), runBlocking { store.alarm(alarm.id) })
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
