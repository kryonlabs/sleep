package xyz.waozi.sleep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AutoSleepTest {
    @Test fun ignoresDisabledAndPreConsentEstimates() {
        assertNull(detectedNight(10, 20, true, 0, 30))
        assertNull(detectedNight(10, 20, true, 11, 30))
    }

    @Test fun recordsOnlySuccessfulCompletedSegments() {
        assertNull(detectedNight(10, 20, false, 10, 30))
        assertNull(detectedNight(10, 10, true, 10, 30))
        assertNull(detectedNight(10, 9, true, 10, 30))
        assertNull(detectedNight(10, 31, true, 10, 30))
        assertEquals(Night(10, 30, tags = "#automatic"), detectedNight(10, 30, true, 10, 30))
    }
}
