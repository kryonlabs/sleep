package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HeartGattTest {
    private data class Characteristic(val uuid: Int)
    private data class Descriptor(val uuid: Int)

    private val stream = HeartStream()
    private val gatt = HeartGatt<Characteristic, Descriptor>(stream)
    private val heart = Characteristic(0x2a37)
    private val battery = Characteristic(0x2a19)
    private val cccd = Descriptor(0x2902)
    private val packet = byteArrayOf(16, 60, 0, 4)
    private val level = byteArrayOf(75)

    private fun subscribe() {
        gatt.connected { true }
        gatt.discovered(heart, cccd) { _, _ -> true }
        gatt.written(cccd, true) { battery }
    }

    private fun expectRow(time: Long, tag: String, source: Characteristic = heart) {
        val reading = requireNotNull(gatt.changed(source, packet))
        assertEquals(HeartMeasurement(60, listOf(1024)), reading)
        val rows = mutableListOf<String>()
        assertTrue(stream.record(time, reading) { rows.add(it) })
        assertEquals(listOf("$time,60,$tag,1,1024"), rows)
    }

    @Test fun callbacksAdvanceOnceAndOnlyInOrder() {
        val calls = mutableListOf<String>()
        gatt.discovered(heart, cccd) { _, _ -> error("discovery before connection") }
        gatt.connected { calls.add("discover"); true }
        gatt.connected { error("duplicate discovery") }
        gatt.written(cccd, true) { error("write before discovery") }
        gatt.discovered(heart, cccd) { _, _ -> calls.add("subscribe"); true }
        gatt.discovered(heart, cccd) { _, _ -> error("duplicate subscription") }
        assertNull(gatt.changed(heart, packet))
        assertNull(gatt.battery(battery, true, level))
        gatt.written(cccd, true) { calls.add("read"); battery }
        assertEquals(listOf("discover", "subscribe", "read"), calls)
        expectRow(0, "start")
        gatt.written(cccd, true) { error("duplicate battery read") }
        gatt.written(cccd, false) { error("failed duplicate write") }
        assertEquals(75, gatt.battery(battery, true, level))
        assertNull(gatt.battery(battery, true, level))
        expectRow(1000, "rr")
    }

    @Test fun reconnectRejectsEqualObjectsFromPreviousConnection() {
        subscribe()
        gatt.disconnected()
        val newHeart = heart.copy()
        val newBattery = battery.copy()
        val newCccd = cccd.copy()
        gatt.connected { true }
        gatt.discovered(newHeart, newCccd) { _, _ -> true }
        gatt.written(cccd, false) { error("stale failure") }
        gatt.written(cccd, true) { error("stale success") }
        assertNull(gatt.changed(newHeart, packet))
        gatt.written(newCccd, true) { newBattery }
        assertNull(gatt.battery(battery, true, level))
        assertEquals(75, gatt.battery(newBattery, true, level))
        expectRow(0, "start", newHeart)
        assertNull(gatt.changed(heart, packet))
        assertNull(gatt.changed(heart, null))
        expectRow(1000, "rr", newHeart)
    }

    @Test fun failedDiscoveryOrSubscriptionCannotBeCompletedByLateWrites() {
        fun expectInactive() {
            gatt.written(cccd, true) { error("no subscription pending") }
            assertNull(gatt.changed(heart, packet))
            gatt.disconnected()
        }
        gatt.connected { false }
        gatt.discovered(heart, cccd) { _, _ -> error("discovery failed to start") }
        expectInactive()
        gatt.connected { true }
        gatt.discovered(null, cccd) { _, _ -> error("missing measurement") }
        expectInactive()
        gatt.connected { true }
        gatt.discovered(heart, null) { _, _ -> error("missing descriptor") }
        expectInactive()
        gatt.connected { true }
        gatt.discovered(heart, cccd) { _, _ -> false }
        expectInactive()
        gatt.connected { true }
        gatt.discovered(heart, cccd) { _, _ -> true }
        gatt.written(cccd, false) { error("failed write") }
        expectInactive()
    }

    @Test fun failedOrUnavailableBatteryReadLeavesMeasurementsActive() {
        subscribe()
        assertNull(gatt.battery(battery, false, level))
        assertNull(gatt.battery(battery, true, level))
        expectRow(0, "start")
        gatt.disconnected()
        gatt.connected { true }
        gatt.discovered(heart, cccd) { _, _ -> true }
        gatt.written(cccd, true) { null }
        assertNull(gatt.battery(battery, true, level))
        expectRow(1000, "start")
    }

    @Test fun disconnectCancelsPendingWriteAndReadAndInterruptsRecording() {
        gatt.connected { true }
        gatt.discovered(heart, cccd) { _, _ -> true }
        gatt.disconnected()
        gatt.written(cccd, true) { error("write after disconnect") }
        subscribe()
        expectRow(0, "start")
        gatt.disconnected()
        assertNull(gatt.battery(battery, true, level))
        assertNull(gatt.changed(heart, packet))
        assertTrue(stream.record(1000, HeartMeasurement(60, listOf(1024))) {
            assertEquals("1000,60,start,1,1024", it)
        })
    }

    @Test fun nullAndMalformedNotificationsInterruptOnlyTheActiveStream() {
        subscribe()
        expectRow(0, "start")
        assertNull(gatt.changed(battery, null))
        expectRow(1000, "rr")
        assertNull(gatt.changed(heart, null))
        expectRow(2000, "start")
        assertNull(gatt.changed(heart, byteArrayOf(16, 60, 0)))
        expectRow(3000, "start")
    }
}
