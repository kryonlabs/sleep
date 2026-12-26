@file:Suppress("DEPRECATION")
package xyz.waozi.sleep

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.bluetooth.*
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.UUID

private fun heartUuid(short: String) = UUID.fromString("0000$short-0000-1000-8000-00805f9b34fb")
internal val heartService = heartUuid("180d")
private val measurement = heartUuid("2a37")
private val notifications = heartUuid("2902")
internal val heartPermissions get() = if (Build.VERSION.SDK_INT >= 31) arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    else arrayOf(ACCESS_FINE_LOCATION)

internal data class HeartMeasurement(val bpm: Int, val rr: List<Int>) {
    fun row(elapsed: Long, gap: Boolean): String {
        if (rr.isEmpty()) return "$elapsed,$bpm"
        val tag = if (gap) "start" else "rr"
        return "$elapsed,$bpm,$tag,${rr.size},${rr.joinToString(",")}"
    }
}

// 0x2A37 carries RR in 1/1024 s, oldest first. Keep raw ticks until reporting.
internal fun heartMeasurement(bytes: ByteArray): HeartMeasurement? {
    fun u8(i: Int) = bytes[i].toInt() and 255
    fun u16(i: Int) = u8(i) + 256 * u8(i + 1)
    if (bytes.size < 2) return null
    val flags = u8(0)
    if (flags and 0xe0 != 0 || flags and 6 == 4) return null
    val wide = flags and 1 != 0
    var pos = if (wide) 3 else 2
    if (flags and 8 != 0) pos += 2 // Energy expended
    if (bytes.size < pos) return null
    val bpm = if (wide) u16(1) else u8(1)
    if (bpm !in 1..300) return null
    val remaining = bytes.size - pos
    if (remaining % 2 != 0 || (flags and 16 != 0) != (remaining > 0)) return null
    return HeartMeasurement(bpm, List(remaining / 2) { u16(pos + 2 * it) })
}

internal fun heartRate(bytes: ByteArray) = heartMeasurement(bytes)?.bpm
internal data class HeartPoint(val offset: Long, val bpm: Int)
internal data class HeartNight(val points: List<HeartPoint>, val rmssdMs: Double?)

// Pool successive differences only from runs of at least three consecutive intervals.
private class RrSummary {
    private var previous = 0
    private var run = 0
    private var firstSquare = 0.0
    private var squares = 0.0
    private var pairs = 0

    fun gap() {
        previous = 0
        run = 0
    }

    fun add(ticks: Int) {
        if (ticks !in 205..2048) return gap() // 200–2000 ms
        if (previous != 0) {
            val delta = (ticks - previous) * (1000.0 / 1024)
            val square = delta * delta
            if (run == 1) firstSquare = square else {
                if (run == 2) { squares += firstSquare; pairs++ }
                squares += square
                pairs++
            }
        }
        previous = ticks
        run++
    }

    fun result() = if (pairs == 0) null else kotlin.math.sqrt(squares / pairs)
}

internal fun heartNight(lines: Sequence<String>, duration: Long): HeartNight {
    val summary = RrSummary()
    var last = -1L
    val points = mutableListOf<HeartPoint>()
    for (line in lines) {
        val fields = line.split(',')
        val offset = fields[0].toLongOrNull()
        val bpm = fields.getOrNull(1)?.toIntOrNull()
        if (offset == null || offset <= last || offset > duration || bpm == null || bpm !in 1..300) {
            summary.gap()
            continue
        }
        // Two-column rows are legacy BPM readings. Count protects against partial writes.
        val count = fields.getOrNull(3)?.toIntOrNull()
        if (fields.size == 2) summary.gap() else {
            if (count == null || count <= 0 || count != fields.size - 4 || fields[2] !in listOf("start", "rr")) {
                summary.gap()
                continue
            }
            if (fields[2] == "start" || offset - last > 3000) summary.gap()
            for (i in 4 until fields.size) summary.add(fields[i].toIntOrNull() ?: 0)
        }
        last = offset
        if (fields.size == 2 || points.isEmpty() || offset - points.last().offset >= 10000) {
            points.add(HeartPoint(offset, bpm))
        }
    }
    return HeartNight(points, summary.result())
}

internal fun heartPoints(lines: Sequence<String>, duration: Long) = heartNight(lines, duration).points

internal data class MonitorStatus(val message: String, val savedAt: Long? = null) {
    fun fresh(at: Long) = savedAt != null && at - savedAt in 0L until 30000L
    fun label(at: Long) = if (savedAt != null && !fresh(at)) "No recent heart rate. Check sensor contact." else message
}

@SuppressLint("MissingPermission")
internal object Heart {
    val status = MutableStateFlow<MonitorStatus?>(null)
    private fun report(message: String) { status.value = MonitorStatus(message) }
    fun prefs(c: Context) = c.getSharedPreferences("heart", Context.MODE_PRIVATE)
    private fun directory(c: Context) = File(c.noBackupFilesDir, "heart")
    private fun file(c: Context, start: Long) = File(directory(c), "$start.csv")
    private var connection: BluetoothGatt? = null
    private var active: Long? = null
    private var last = -10000L

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED
    fun serviceType(c: Context) = if (Build.VERSION.SDK_INT >= 29 && allowed(c) && prefs(c).getBoolean("enabled", false))
        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0

    @Synchronized fun start(c: Context, start: Long) {
        stop()
        val prefs = prefs(c)
        if (!prefs.getBoolean("enabled", false)) return
        active = start
        last = -10000L
        reconnect(c, start)
    }

    @Synchronized fun reconnect(c: Context, start: Long) {
        if (active != start) return
        disconnect()
        val address = prefs(c).getString("address", null) ?: return
        if (!allowed(c)) { report("Allow Nearby devices to record heart rate."); return }
        report("Waiting for monitor signal")
        connection = runCatching {
            val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter?.isEnabled == true) adapter.getRemoteDevice(address)
                .connectGatt(c.applicationContext, true, Listener(c.applicationContext), BluetoothDevice.TRANSPORT_LE) else null
        }.getOrNull()
        if (connection == null) report("Check Bluetooth and reconnect your monitor.")
    }

    @Synchronized fun stop() {
        active = null
        status.value = null
        disconnect()
    }

    private fun disconnect() {
        val gatt = connection
        connection = null
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
    }

    @Synchronized fun delete(c: Context, start: Long) {
        if (active == start) stop()
        file(c, start).delete()
    }
    @Synchronized fun clear(c: Context) {
        stop()
        directory(c).deleteRecursively()
        prefs(c).edit().clear().apply()
    }
    fun read(c: Context, night: Night): HeartNight {
        val end = night.end.takeIf { it > 0 } ?: now()
        val file = file(c, night.start)
        return if (file.exists()) file.useLines { heartNight(it, end - night.start) } else HeartNight(emptyList(), null)
    }

    private class Listener(val context: Context) : BluetoothGattCallback() {
        private var gap = true
        private fun current(gatt: BluetoothGatt, block: () -> Unit) = synchronized(Heart) {
            if (gatt === connection) try { block() } catch (_: SecurityException) {
                report("Allow Nearby devices to reconnect.")
            }
        }
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = current(gatt) {
            gap = true
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!gatt.discoverServices()) report("Couldn’t read monitor services.")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) report("Monitor disconnected")
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = current(gatt) {
            val characteristic = gatt.getService(heartService)?.getCharacteristic(measurement)
            val descriptor = characteristic?.getDescriptor(notifications)
            val subscribed = status == BluetoothGatt.GATT_SUCCESS && characteristic != null && descriptor != null &&
                gatt.setCharacteristicNotification(characteristic, true) &&
                if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                else {
                    descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    gatt.writeDescriptor(descriptor)
                }
            if (!subscribed) report("Monitor couldn’t share heart rate.")
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = current(gatt) {
            if (status != BluetoothGatt.GATT_SUCCESS) report("Check monitor pairing.")
            else if (Heart.status.value?.savedAt == null) report("Connected · waiting for a reading")
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            characteristic.value?.let { onCharacteristicChanged(gatt, characteristic, it) }
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) = current(gatt) {
            if (characteristic.uuid != measurement) return@current
            val start = active ?: return@current
            val reading = heartMeasurement(value) ?: run {
                gap = true
                if (value.isNotEmpty() && value[0].toInt() and 6 == 4) report("Check heart monitor contact.")
                return@current
            }
            val bpm = reading.bpm
            val elapsed = now() - start
            val rr = reading.rr
            if (rr.isEmpty()) gap = true
            if (elapsed <= last) { gap = true; return@current }
            if (rr.isEmpty() && elapsed - last < 10000) return@current
            val row = reading.row(elapsed, gap)
            gap = true
            try {
                directory(context).mkdirs()
                file(context, start).appendText("$row\n")
                last = elapsed
                gap = rr.isEmpty()
                status.value = MonitorStatus("$bpm bpm · recording", android.os.SystemClock.elapsedRealtime())
            } catch (_: java.io.IOException) { report("Couldn’t save readings. Check available storage.") }
        }
    }
}
