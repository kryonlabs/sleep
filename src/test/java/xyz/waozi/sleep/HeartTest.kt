package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HeartTest {
    @Test fun allFlagBytesAtEveryShortPacketLength() {
        // Base flags, rate, header length and little-endian RR words for this payload.
        val expected = mutableMapOf<Pair<Int, Int>, HeartMeasurement>()
        fun layout(flags: Int, rate: Int, header: Int, vararg intervals: Int) {
            for (contact in listOf(0, 2, 6)) {
                expected[flags + contact to header] = HeartMeasurement(rate, emptyList())
                for (n in 1..intervals.size) {
                    expected[flags + contact + 16 to header + 2 * n] = HeartMeasurement(rate, intervals.take(n))
                }
            }
        }
        layout(0, 40, 2, 513, 1027, 1541, 2055)
        layout(1, 296, 3, 770, 1284, 1798)
        layout(8, 40, 4, 1027, 1541, 2055)
        layout(9, 296, 5, 1284, 1798)
        for (flags in 0..255) for (length in 1..10) {
            val payload = byteArrayOf(flags.toByte(), 40, 1, 2, 3, 4, 5, 6, 7, 8).copyOf(length)
            assertEquals("flags=$flags length=$length", expected[flags to length], heartMeasurement(payload))
        }
    }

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
        assertEquals(listOf(HeartPoint(0, 60), HeartPoint(1000, 60), HeartPoint(9000, 70)), night.points)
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

    @Test fun batteryIsOneUnsignedPercentage() {
        for (level in 0..100) assertEquals(level, monitorBattery(byteArrayOf(level.toByte())))
        for (level in 101..255) assertNull(monitorBattery(byteArrayOf(level.toByte())))
        assertNull(monitorBattery(byteArrayOf()))
        assertNull(monitorBattery(byteArrayOf(75, 0)))
    }

    @Test fun reconnectsCorruptRowsAndStaleReadingsBreakTheLine() {
        val resumed = HeartMeasurement(65, emptyList()).row(500, true, restart = true)
        val night = heartNight(sequenceOf("0,60", resumed, "1000,60,start,1,950", "2000,61,rr,1,940",
            "3000,62,rr,2,900", "4000,63,rr,1,920", "33999,65", "63999,70"), 64000)
        assertEquals(listOf(60, 65, 60, 61, 63, 65, 70), night.points.map { it.bpm })
        assertEquals(listOf(0, 1, 2, 4, 6), night.points.indices.filter(night::startsSegment))
        assertEquals(night.points.indices.toList(), chartIndices(night, 64000, 1))
    }

    @Test fun denseChartKeepsExtremaInOrderAndAllSamplesRemainSelectable() {
        val values = listOf(65, 80, 69, 52, 60, 71, 46, 64, 92, 69)
        val night = heartNight(values.mapIndexed { i, bpm -> "$i,$bpm,rr,1,900" }.asSequence(), 10)
        assertEquals(listOf(0, 1, 3, 4, 5, 6, 8, 9), chartIndices(night, 10, 2))
        assertEquals(values, values.indices.map { night.points[nearestReading(night.points, it.toLong())].bpm })
        val overnight = HeartNight(List(36000) { HeartPoint(it * 1000L, 60 + it % 50) }, null)
        val indices = chartIndices(overnight, 36000000L, 360)
        assertTrue(indices.size <= 4 * 360)
        assertEquals(0, indices.first())
        assertEquals(35999, indices.last())
        assertEquals(indices.distinct().sorted(), indices)
    }

    @Test fun patternsUseTheSameValidatedRowsAndIntervalsAsTheChart() {
        val rows = listOf("0,60,start,2,1024,960", "1000,81,rr,1,1088", "bad", "1500,50,rr,2,990",
            "2000,65,resume", "2000,73", "2001,98")
        val chart = heartNight(rows.asSequence(), 2000)
        val summary = requireNotNull(heartSummary(rows.asSequence(), 2000))
        assertEquals(chart.points.map { it.bpm }.average(), summary.average, 0.0001)
        assertEquals(chart.rmssdMs, summary.rmssdMs)
        assertEquals(98.82117688, summary.rmssdMs!!, 0.0001) // RMS of 62.5 and 125 ms
        assertNull(heartSummary(sequenceOf("bad", "0,0"), 2000))
        assertNull(heartSummary(sequenceOf("1000,60"), 2000)!!.rmssdMs)
    }

    @Test fun contactRecoveryMatchesTheZiranBluetoothStream() {
        val stream = HeartStream()
        val rows = mutableListOf<String>()
        val rr = HeartMeasurement(61, listOf(992))
        val plain = HeartMeasurement(66, emptyList())
        fun save(time: Long, reading: HeartMeasurement) = stream.record(time, reading) { rows.add(it) }
        assertFalse(save(-1, rr))
        assertTrue(save(0, rr))
        assertTrue(save(900, HeartMeasurement(62, listOf(960, 1024))))
        stream.interrupt()
        assertTrue(save(1900, rr))
        assertFalse(save(1900, rr))
        assertTrue(save(2900, rr))
        assertFalse(save(12899, plain))
        assertTrue(save(12900, rr))
        assertTrue(save(22900, HeartMeasurement(64, emptyList())))
        assertTrue(save(23000, rr))
        stream.interrupt()
        assertTrue(save(23200, plain))
        assertFalse(save(23300, plain))
        assertTrue(save(23400, rr))
        assertEquals(listOf("0,61,start,1,992", "900,62,rr,2,960,1024", "1900,61,start,1,992",
            "2900,61,start,1,992", "12900,61,start,1,992", "22900,64", "23000,61,start,1,992",
            "23200,66,resume", "23400,61,start,1,992"), rows)
    }

    @Test fun interruptedHeartRowsCannotSwallowTheNextReading() {
        val file = java.io.File.createTempFile("heart", ".csv")
        try {
            val plain = HeartMeasurement(70, emptyList())
            for (tail in listOf("", "700,", "700,6", "700,65,rr,2,980,")) {
                file.writeText("0,61\n$tail")
                assertTrue(HeartStream().record(1000, plain, file))
                assertEquals(listOf("0,61", "1000,70,resume"), file.readLines())
                assertTrue(file.useLines { heartNight(it, 1000) }.startsSegment(1))
            }
            file.writeText("0,6")
            val stream = HeartStream()
            assertTrue(stream.record(1000, plain, file))
            val rr = HeartMeasurement(64, listOf(940))
            assertThrows(java.io.IOException::class.java) {
                stream.record(2000, rr) {
                    file.appendText(it.take(8))
                    throw java.io.IOException()
                }
            }
            assertTrue(stream.record(2000, rr, file))
            assertTrue(stream.record(3000, rr, file))
            assertEquals(listOf("1000,70", "2000,64,start,1,940", "3000,64,rr,1,940"), file.readLines())
        } finally {
            file.delete()
        }
    }

    @Test fun failedWriteKeepsThePreviousTimestampAndBreaksContinuity() {
        val stream = HeartStream()
        val reading = HeartMeasurement(70, listOf(900))
        assertTrue(stream.record(0, reading) {})
        try {
            stream.record(10, reading) { throw java.io.IOException() }
            fail("Expected write failure")
        } catch (_: java.io.IOException) { }
        assertTrue(stream.record(10, reading) { assertEquals("10,70,start,1,900", it) })
        assertTrue(stream.record(20, reading) { assertEquals("20,70,rr,1,900", it) })
    }
}
