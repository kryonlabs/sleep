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

    @Test fun disabledSnoozeCannotBeRequestedByService() {
        val w = Wake(1, 420, snoozeLimit = 0).consumed(50, 50)
        assertNull(w.snoozed(50, 100))
    }
}
