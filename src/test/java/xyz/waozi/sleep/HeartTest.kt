package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HeartTest {
    @Test fun unsignedAndLittleEndian() {
        assertEquals(180, heartRate(byteArrayOf(0, -76)))
        assertEquals(260, heartRate(byteArrayOf(1, 4, 1)))
        assertEquals(60, heartRate(byteArrayOf(0x16, 60, 0, 4)))
    }
    @Test fun rejectMissingContactAndInvalidReadings() {
        listOf(byteArrayOf(), byteArrayOf(1, 50), byteArrayOf(4, 80), byteArrayOf(0, 0), byteArrayOf(1, -1, -1)).forEach {
            assertNull(heartRate(it))
        }
    }
    @Test fun preserveGapsAndIgnorePartialOrOutOfOrderSamples() {
        val lines = sequenceOf("-1,64", "0,72", "100,0", "90000,62", "80000,70", "90000,63", "99999,60", "123,")
        assertEquals(listOf(HeartPoint(0,72), HeartPoint(90000,62)), heartPoints(lines, 90000))
    }
}
