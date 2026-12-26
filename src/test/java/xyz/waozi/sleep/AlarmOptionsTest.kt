package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class AlarmOptionsTest {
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
