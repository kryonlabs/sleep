package xyz.waozi.sleep

import android.app.AlarmManager
import android.content.Intent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SleepTest {
    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) {
        val match = hasText(text, substring = true)
        try {
            ui.waitUntil(15000) { ui.onAllNodes(match).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: ComposeTimeoutException) {
            val active = runBlocking { ui.activity.app.store.active() != null }
            val controls = listOf("Start sleep", "Finish sleep", "Reconnect").filter { label ->
                ui.onAllNodes(hasText(label, substring = true)).fetchSemanticsNodes().isNotEmpty()
            }
            throw AssertionError("Missing $text. Active night=$active, tracking=${Tracker.running.value}, controls=$controls", e)
        }
        ui.onNode(match).performScrollTo().performClick()
    }

    @Test fun accelerometerMinuteSurvivesFinish() {
        val store = ui.activity.app.store
        tap("Start sleep")
        ui.waitUntil(15000) { Tracker.running.value }
        val start = runBlocking { requireNotNull(store.active()).start }
        try {
            ui.waitUntil(10000) { Tracker.lastMotionSampleMs > 0L }
            val minute = runBlocking {
                kotlinx.coroutines.withTimeout(80000) {
                    store.nights().first { rows -> rows.any { it.start == start && it.movement.isNotEmpty() } }
                        .single { it.start == start }
                }
            }
            Assert.assertFalse(minute.sonar)
            Assert.assertEquals(0L, minute.end)
            Assert.assertTrue(minute.movement.all { it in 'A'..'Z' })
            tap("Finish sleep")
            ui.waitUntil(15000) { !Tracker.running.value }
            val saved = runBlocking { store.records().single { it.start == start } }
            Assert.assertTrue(saved.end - start >= 60000)
            Assert.assertTrue(saved.movement.startsWith(minute.movement))
            Assert.assertTrue(saved.movement.length > minute.movement.length)
        } finally {
            if (Tracker.running.value) {
                tap("Finish sleep")
                ui.waitUntil(15000) { !Tracker.running.value }
            }
            runBlocking { store.remove(start) }
        }
    }

    @Test fun failedMonitorRetryKeepsSameNight() {
        val context = ui.activity.applicationContext
        val store = ui.activity.app.store
        Heart.prefs(context).edit().putBoolean("enabled", true).putString("address", "invalid").apply()
        try {
            tap("Start sleep")
            ui.waitUntil(15000) { Tracker.running.value }
            val start = runBlocking { requireNotNull(store.active()).start }
            tap("Reconnect")
            ui.onNodeWithText("Check Bluetooth and reconnect your monitor.").assertExists()
            Assert.assertEquals(start, runBlocking { store.active()?.start })
            tap("Finish sleep")
            ui.waitUntil(15000) { !Tracker.running.value }
            Assert.assertNull(Heart.status.value)
            Heart.reconnect(context, start)
            Assert.assertNull(Heart.status.value)
            runBlocking { store.remove(start) }
        } finally {
            Heart.prefs(context).edit().clear().apply()
        }
    }

    @Test
    fun trackingAndDiary() {
        tap("Start sleep")
        ui.waitUntil(15000) { Tracker.running.value }
        tap("Finish sleep")
        ui.waitUntil(15000) { !Tracker.running.value }
        ui.onNodeWithText("Sleep log").performClick()
        ui.onNodeWithText("30 days").performClick().assertIsSelected()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Phone movement"))
        ui.onNode(hasSetTextAction()).performScrollTo().performTextInput("Quiet night")
        ui.onNode(hasSetTextAction()).assertTextContains("Quiet night")
        ui.onNodeWithContentDescription("Save note").performScrollTo().assertIsDisplayed().performClick()
        val store = ui.activity.app.store
        ui.waitUntil(10000) {
            runBlocking { store.nights().first().any { it.note == "Quiet night" } }
        }
        ui.activityRule.scenario.recreate()
        ui.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Quiet night"))
        ui.onNodeWithContentDescription("Delete night").performClick()
        ui.onNodeWithText("Delete").performClick()
        ui.waitUntil(15000) { runBlocking { store.nights().first().isEmpty() } }
        tap("Log sleep manually")
        ui.onNodeWithText("Save night").performClick()
        ui.waitUntil(10000) {
            runBlocking { store.nights().first().singleOrNull()?.minutes() == 480L }
        }
    }

    @Test fun launcherShortcutsOpenTheirDestinations() {
        val ctx = ui.activity
        val manager = ctx.getSystemService(android.content.pm.ShortcutManager::class.java)!!
        ui.waitUntil(10000) { manager.dynamicShortcuts.size == 4 }
        val shortcuts = manager.dynamicShortcuts.associate { it.shortLabel.toString() to it.intent!! }
        for ((shortcut, tab) in listOf("Sleep log" to "Sleep log", "Sleep sounds" to "Relax", "Alarms" to "Alarms")) {
            ctx.startActivity(shortcuts.getValue(shortcut))
            ui.waitUntil(10000) { ui.onAllNodes(hasText(tab) and isSelected()).fetchSemanticsNodes().isNotEmpty() }
        }
        ctx.startActivity(shortcuts.getValue("New alarm"))
        ui.waitUntil(10000) { ui.onAllNodesWithText("Cancel").fetchSemanticsNodes().isNotEmpty() }
        ui.onNodeWithText("Cancel").performClick()
    }

    @Test
    fun alarmEditor() {
        ui.onNodeWithText("Alarms").performClick()
        tap("Add alarm")
        val monday = DayOfWeek.MONDAY.getDisplayName(TextStyle.FULL, Locale.getDefault())
        ui.onNodeWithContentDescription(monday).performScrollTo().performClick()
        ui.onNodeWithContentDescription("Wake on movement").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Halve each snooze").performScrollTo().performClick()
        ui.onNodeWithContentDescription("Halve each snooze").assertIsOn()
        ui.onNodeWithText("15 min total").performScrollTo().assertIsDisplayed().performClick()
        ui.onNodeWithText("15 min total").assertIsSelected()
        ui.onNode(hasSetTextAction()).performScrollTo().performTextReplacement("Morning")
        ui.activityRule.scenario.recreate()
        ui.onNode(hasSetTextAction()).assertTextContains("Morning")
        ui.onNodeWithContentDescription("Halve each snooze").assertIsOn()
        ui.onNodeWithText("15 min total").assertIsSelected()
        ui.onNodeWithText("Save alarm").performClick()
        val store = ui.activity.app.store
        ui.waitUntil(10000) { runBlocking { store.alarms().first().any { it.label == "Morning" } } }
        val saved = runBlocking { store.alarms().first().single { it.label == "Morning" } }
        Assert.assertTrue(saved.smart)
        Assert.assertEquals(1, saved.days)
        Assert.assertTrue(saved.halveSnooze)
        Assert.assertEquals(15, saved.snoozeBudgetMinutes)
        tap("Morning")
        tap("Delete alarm")
        ui.waitUntil(10000) { runBlocking { store.alarms().first().isEmpty() } }
    }

    @Test fun ringingAlarmHonorsRemainingSnoozeTime() {
        val ctx = ui.activity
        val alarm = Wake(4211, 420, snooze = now() + 6000, snoozeCount = 1, label = "Short snooze",
            halveSnooze = true, snoozeMinutes = 10, snoozeBudgetMinutes = 13, vibrate = false, fadeSeconds = 60)
        try {
            runBlocking { ctx.change(alarm) }
            ui.waitUntil(25000) { Ringer.ringing.value == alarm.label }
            Assert.assertEquals(3, requireNotNull(Ringer.controls.value).nextSnoozeMinutes)
            val start = now()
            ctx.startService(Intent(ctx, Ringer::class.java).setAction(Ringer.SNOOZE))
            ui.waitUntil(10000) {
                runBlocking { ctx.app.store.alarm(alarm.id)?.snoozeCount == 2 }
            }
            val saved = runBlocking { requireNotNull(ctx.app.store.alarm(alarm.id)) }
            Assert.assertTrue(saved.snooze in (start + 180000L)..(now() + 180000L))
            Assert.assertFalse(saved.canSnooze)
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
            runBlocking { ctx.change(alarm, true) }
        }
    }

    @Test
    fun alarmAndSnooze() {
        val ctx = ui.activity
        val alarm = Wake(4242, 420, snooze = now() + 6000, label = "Sleep test")
        try {
            runBlocking { ctx.change(alarm) }
            Assert.assertNotNull(ctx.getSystemService(AlarmManager::class.java)!!.nextAlarmClock)
            ui.waitUntil(25000) { Ringer.ringing.value == alarm.label }
            ctx.startService(Intent(ctx, Ringer::class.java).setAction(Ringer.SNOOZE))
            ui.waitUntil(10000) {
                Ringer.ringing.value == null &&
                    runBlocking { (ctx.app.store.alarm(alarm.id)?.snooze ?: 0) > now() + 550000 }
            }
        } finally {
            ctx.stopService(Intent(ctx, Ringer::class.java))
            runBlocking { ctx.change(alarm, true) }
        }
    }
}
