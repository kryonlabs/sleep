package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class AlarmOptionsTest {
    @Test fun checkOnlyFollowsDismissalOfCurrentOccurrence() {
        val alarm = Wake(1, 420, checkMinutes = 5).consumed(300, 300)
        assertNull(alarm.afterDismiss(299, 400))
        assertNull(alarm.copy(checkMinutes = 0).afterDismiss(300, 400))
        assertNull(alarm.snoozed(300, 400)!!.afterDismiss(300, 500))
        val pending = alarm.afterDismiss(300, 400)!!
        assertEquals(300400L, pending.checkAt)
        assertFalse(pending.enabled)
        assertNull(pending.afterDismiss(300, 500))
    }

    @Test fun limitResetsOnNextScheduledOccurrence() {
        val w = Wake(1, 420, days = 127, snoozeMinutes = 3, snoozeLimit = 1)
        val due = w.next(1)
        val delayed = w.consumed(due, due).snoozed(due, due)!!
        assertEquals(due + 180000, delayed.snooze)
        val second = delayed.consumed(delayed.snooze, delayed.snooze)
        assertNull(second.snoozed(second.skipUntil, second.skipUntil))
        val tomorrow = second.next(second.skipUntil)
        assertTrue(second.consumed(tomorrow, tomorrow).canSnooze)
    }

    @Test fun successiveSnoozesRoundDownToOneMinuteAndResetTomorrow() {
        var wake = Wake(1, 420, days = 127, snoozeMinutes = 15, halveSnooze = true).consumed(100, 100)
        for (duration in listOf(15, 7, 3, 1, 1, 1)) {
            val stamp = wake.skipUntil + 30000L
            assertEquals(duration, wake.nextSnoozeMinutes)
            val pending = wake.snoozed(wake.skipUntil, stamp)!!
            assertEquals(stamp + duration * 60000L, pending.snooze)
            wake = pending.consumed(pending.snooze, pending.snooze)
        }
        val tomorrow = wake.next(wake.skipUntil)
        assertEquals(15, wake.consumed(tomorrow, tomorrow).nextSnoozeMinutes)
    }

    @Test fun totalTimeCapsLastSnoozeAndServiceCannotExceedIt() {
        val alarm = Wake(1, 420, snoozeMinutes = 10, snoozeBudgetMinutes = 13, halveSnooze = true)
        val first = alarm.consumed(1, 1).snoozed(1, 1000)!!
        val second = first.consumed(first.snooze, first.snooze + 9000)
        assertEquals(3, second.nextSnoozeMinutes)
        val pending = second.snoozed(second.skipUntil, second.skipUntil)!!
        assertEquals(second.skipUntil + 180000, pending.snooze)
        val last = pending.consumed(pending.snooze, pending.snooze)
        assertFalse(last.canSnooze)
        assertNull(last.snoozed(last.skipUntil, last.skipUntil))
    }

    @Test fun fixedDurationAndCountLimitsRemainIndependent() {
        val alarm = Wake(1, 420, snoozeMinutes = 10, snoozeBudgetMinutes = 25)
        assertEquals(5, alarm.copy(snoozeCount = 2).nextSnoozeMinutes)
        assertEquals(0, alarm.copy(snoozeCount = 2, snoozeLimit = 2).nextSnoozeMinutes)
        assertEquals(0, alarm.copy(snoozeCount = Int.MAX_VALUE).nextSnoozeMinutes)
        assertEquals(1, alarm.copy(halveSnooze = true, snoozeCount = 10).nextSnoozeMinutes)
        assertEquals(0, alarm.copy(halveSnooze = true, snoozeCount = 11).nextSnoozeMinutes)
        assertEquals(10, alarm.copy(snoozeBudgetMinutes = 0, snoozeCount = 100).nextSnoozeMinutes)
    }

    @Test fun disabledSnoozeCannotBeRequestedByService() {
        val w = Wake(1, 420, snoozeLimit = 0).consumed(50, 50)
        assertNull(w.snoozed(50, 100))
    }
}
