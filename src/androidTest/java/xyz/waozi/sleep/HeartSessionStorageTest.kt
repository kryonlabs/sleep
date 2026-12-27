package xyz.waozi.sleep

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class HeartSessionStorageTest {
    private val measurement = UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb")
    private val notifications = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

    private fun monitor() = BluetoothGattCharacteristic(
        measurement, BluetoothGattCharacteristic.PROPERTY_NOTIFY, 0
    ).apply {
        assertTrue(addDescriptor(BluetoothGattDescriptor(notifications, BluetoothGattDescriptor.PERMISSION_WRITE)))
    }

    @Test fun reconnectRepairsPartialRowAndKeepsInterruptedIntervalsSeparate() {
        val stream = HeartStream()
        val session = HeartGatt<BluetoothGattCharacteristic, BluetoothGattDescriptor>(stream)
        val first = monitor()
        val next = monitor()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("heart-session-", ".csv", context.cacheDir)
        try {
            fun discover(target: BluetoothGattCharacteristic): BluetoothGattDescriptor {
                assertEquals(true, session.connected { true })
                val descriptor = requireNotNull(target.getDescriptor(notifications))
                assertEquals(true, session.discovered(target, descriptor) { characteristic, cccd ->
                    assertSame(target, characteristic)
                    assertSame(descriptor, cccd)
                    assertSame(characteristic, cccd.characteristic)
                    true
                })
                return descriptor
            }

            fun save(target: BluetoothGattCharacteristic, offset: Long, vararg packet: Byte) {
                val reading = requireNotNull(session.changed(target, packet))
                assertTrue(stream.record(offset, reading, file))
            }

            val oldDescriptor = discover(first)
            assertEquals(true, session.written(oldDescriptor, true) { null })
            save(first, 1000, 16, 60, 0, 4, 32, 4)
            save(first, 2000, 16, 62, 0, 4)

            // Lost sensor contact interrupts the run even though the subscription stays live.
            var interrupted = false
            assertNull(session.changed(first, byteArrayOf(4, 99)) { interrupted = true })
            assertTrue(interrupted)
            save(first, 3000, 16, 64, 0, 3, 16, 3)
            file.appendText("3500,99,rr,2,800,")
            session.disconnected()
            assertNull(session.changed(first, byteArrayOf(0, 99)))

            val newDescriptor = discover(next)
            assertNull(session.written(oldDescriptor, true) { error("Stale write triggered battery read") })
            assertNull(session.changed(next, byteArrayOf(0, 99)))
            assertEquals(true, session.written(newDescriptor, true) { null })
            assertNull(session.changed(first, byteArrayOf(0, 99)))
            save(next, 4000, 16, 66, 64, 3)

            assertEquals(listOf(
                "1000,60,start,2,1024,1056",
                "2000,62,rr,1,1024",
                "3000,64,start,2,768,784",
                "4000,66,start,1,832"
            ), file.readLines())
            val night = file.useLines { heartNight(it, 4000) }
            assertEquals(listOf(HeartPoint(1000, 60), HeartPoint(2000, 62),
                HeartPoint(3000, 64), HeartPoint(4000, 66)), night.points)
            assertEquals(setOf(2, 3), night.restarts)
            // Only the first run has three intervals. Both differences are 32/1024 seconds.
            assertEquals(31.25, requireNotNull(night.rmssdMs), 0.001)
            val summary = requireNotNull(file.useLines { heartSummary(it, 4000) })
            assertEquals(63.0, summary.average, 0.001)
            assertEquals(31.25, requireNotNull(summary.rmssdMs), 0.001)
        } finally {
            file.delete()
        }
    }
}
