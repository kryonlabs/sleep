package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HeartTest {
    @Test fun staleReadingsNeverLookLive() {
        val reading = MonitorStatus("64 bpm · recording", 1000)
        assertEquals(reading.message, reading.label(30999))
        assertFalse(reading.label(31000).contains("64 bpm"))
        assertFalse(reading.fresh(999))
        assertEquals("Disconnected", MonitorStatus("Disconnected").label(40000))
    }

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
    @Test fun allFieldsAndMultipleIntervals() {
        assertEquals(HeartMeasurement(260, listOf(1024, 960, 1088)),
            heartMeasurement(byteArrayOf(31, 4, 1, 52, 18, 0, 4, -64, 3, 64, 4)))
        assertEquals(60, heartRate(byteArrayOf(8, 60, 0, 0)))
        assertEquals(60, heartRate(byteArrayOf(2, 60))) // contact unsupported
    }

    @Test fun rejectIncompleteOrUnexpectedFields() {
        listOf(byteArrayOf(8, 60), byteArrayOf(8, 60, 1), byteArrayOf(9, 60, 0, 1),
            byteArrayOf(16, 60), byteArrayOf(16, 60, 1), byteArrayOf(16, 60, 0, 4, 1),
            byteArrayOf(24, 60, 1, 2), byteArrayOf(0, 60, 0, 4), byteArrayOf(32, 60),
            byteArrayOf(-128, 60)).forEach { assertNull(heartMeasurement(it)) }
    }

    @Test fun poolDifferencesAcrossRunsWithoutBridging() {
        val night = heartNight(sequenceOf("0,60,start,2,1024,960", "1000,60,rr,1,1088",
            "9000,70,rr,4,800,800,800,800"), 10000)
        assertEquals(62.5, night.rmssdMs!!, 0.0001)
        assertEquals(listOf(HeartPoint(0, 60)), night.points)
    }

    @Test fun shortRunsLegacyAndInterruptedRecords() {
        assertNull(heartNight(sequenceOf("0,60", "10000,70"), 10000).rmssdMs)
        for (gap in listOf("1000,60", "bad", "1000,60,rr,2,800", "1000,60,rr,1,0",
            "1000,60,rr,1,65535", "1000,60,start,1,800", "0,60,rr,1,800")) {
            assertNull(gap, heartNight(sequenceOf("0,60,start,2,1024,960", gap, "2000,60,rr,1,900"), 2000).rmssdMs)
        }
        assertNull(heartNight(sequenceOf("0,60,start,2,1024,960", "5000,60,rr,1,900"), 5000).rmssdMs)
    }

    @Test fun packetToNightRoundTrip() {
        val reading = heartMeasurement(byteArrayOf(16, 60, 0, 4, -64, 3, 64, 4))!!
        val rows = sequenceOf(reading.row(1000, true), reading.row(2000, true))
        assertEquals(98.8211769, heartNight(rows, 2000).rmssdMs!!, 0.0001)
        assertEquals("1000,60", HeartMeasurement(60, emptyList()).row(1000, true))
    }
}
