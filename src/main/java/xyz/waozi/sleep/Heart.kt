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
private val batteryService = heartUuid("180f")
private val batteryLevel = heartUuid("2a19")
internal fun monitorBattery(bytes: ByteArray) = bytes.singleOrNull()?.toInt()?.takeIf { it in 0..100 }
private val notifications = heartUuid("2902")
internal val heartPermissions get() = if (Build.VERSION.SDK_INT >= 31) arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT)
    else arrayOf(ACCESS_FINE_LOCATION)

internal data class HeartMeasurement(val bpm: Int, val rr: List<Int>) {
    fun row(elapsed: Long, gap: Boolean, restart: Boolean = false): String {
        if (rr.isEmpty()) return if (restart) "$elapsed,$bpm,resume" else "$elapsed,$bpm"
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
internal const val HEART_STALE_MS = 30000L
internal data class HeartNight(val points: List<HeartPoint>, val rmssdMs: Double?, val restarts: Set<Int> = emptySet()) {
    fun startsSegment(index: Int) = index == 0 || index in restarts ||
        points[index].offset - points[index - 1].offset >= HEART_STALE_MS
}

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

private inline fun visitHeartRows(lines: Sequence<String>, duration: Long,
    accept: (Long, Int, Boolean) -> Unit): Double? {
    val summary = RrSummary()
    var last = -1L
    var interrupted = false
    for (line in lines) {
        val fields = line.split(',')
        val offset = fields[0].toLongOrNull()
        val bpm = fields.getOrNull(1)?.toIntOrNull()
        if (offset == null || offset <= last || offset > duration || bpm == null || bpm !in 1..300) {
            summary.gap()
            interrupted = true
            continue
        }
        // Two-column rows are legacy BPM readings. Count protects against partial writes.
        val count = fields.getOrNull(3)?.toIntOrNull()
        val resume = fields.size == 3 && fields[2] == "resume"
        if (fields.size == 2 || resume) summary.gap() else {
            if (count == null || count <= 0 || count != fields.size - 4 || fields[2] !in listOf("start", "rr")) {
                summary.gap()
                interrupted = true
                continue
            }
            if (fields[2] == "start" || offset - last > 3000) summary.gap()
            for (i in 4 until fields.size) summary.add(fields[i].toIntOrNull() ?: 0)
        }
        accept(offset, bpm, interrupted || resume || fields.getOrNull(2) == "start")
        interrupted = false
        last = offset
    }
    return summary.result()
}

internal fun heartNight(lines: Sequence<String>, duration: Long): HeartNight {
    val points = mutableListOf<HeartPoint>()
    val restarts = mutableSetOf<Int>()
    val rmssd = visitHeartRows(lines, duration) { offset, bpm, restart ->
        if (points.isNotEmpty() && restart) restarts.add(points.size)
        points.add(HeartPoint(offset, bpm))
    }
    return HeartNight(points, rmssd, restarts)
}

internal data class HeartSummary(val average: Double, val rmssdMs: Double?)

// The patterns view can span a year. Retain only two values per night.
internal fun heartSummary(lines: Sequence<String>, duration: Long): HeartSummary? {
    var total = 0L
    var count = 0L
    val rmssd = visitHeartRows(lines, duration) { _, bpm, _ ->
        total += bpm
        count++
    }
    return if (count == 0L) null else HeartSummary(total.toDouble() / count, rmssd)
}

internal fun heartPoints(lines: Sequence<String>, duration: Long) = heartNight(lines, duration).points

internal data class MonitorStatus(val message: String, val savedAt: Long? = null) {
    fun fresh(at: Long) = savedAt != null && at - savedAt in 0L until HEART_STALE_MS
    fun label(at: Long) = if (savedAt != null && !fresh(at)) "No recent heart rate. Check sensor contact." else message
}

// One stream per night, retained across GATT reconnects. A failed append must not
// advance the saved timestamp or join intervals across the missing sample.
internal class HeartStream {
    private var last = -1L
    private var restart = true
    private var gap = true

    fun interrupt() {
        restart = true
        gap = true
    }

    fun record(elapsed: Long, reading: HeartMeasurement, file: File): Boolean {
        val resumed = restart && file.discardPartialRow()
        return record(elapsed, reading, resumed) { row ->
            file.parentFile?.mkdirs()
            file.appendText("$row\n")
        }
    }

    fun record(elapsed: Long, reading: HeartMeasurement, resumed: Boolean = false, append: (String) -> Unit): Boolean {
        if (elapsed <= last) { gap = true; return false }
        if (reading.rr.isEmpty()) {
            gap = true
            if (!restart && elapsed - last < 10000) return false
        }
        val row = reading.row(elapsed, gap, restart && (last >= 0 || resumed))
        interrupt()
        append(row)
        last = elapsed
        restart = false
        gap = reading.rr.isEmpty()
        return true
    }
}

@SuppressLint("MissingPermission")
internal object Heart {
    val batteryAtConnect = MutableStateFlow<Int?>(null)
    val status = MutableStateFlow<MonitorStatus?>(null)
    private fun report(message: String) { status.value = MonitorStatus(message) }
    fun prefs(c: Context) = c.getSharedPreferences("heart", Context.MODE_PRIVATE)
    private fun directory(c: Context) = File(c.noBackupFilesDir, "heart")
    private fun file(c: Context, start: Long) = File(directory(c), "$start.csv")
    private var connection: BluetoothGatt? = null
    private var active: Long? = null
    private var preview: Any? = null
    private var stream = HeartStream()

    private fun allowed(c: Context) = Build.VERSION.SDK_INT < 31 || c.checkSelfPermission(BLUETOOTH_CONNECT) == PERMISSION_GRANTED
    fun serviceType(c: Context) = if (Build.VERSION.SDK_INT >= 29 && allowed(c) && prefs(c).getBoolean("enabled", false))
        ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE else 0

    @Synchronized fun start(c: Context, start: Long) {
        stop()
        val prefs = prefs(c)
        if (!prefs.getBoolean("enabled", false)) return
        active = start
        stream = HeartStream()
        reconnect(c, start)
    }

    @Synchronized fun reconnect(c: Context, start: Long) {
        if (active != start) return
        connect(c)
    }

    @Synchronized fun checkMonitor(c: Context, owner: Any): Boolean {
        if (active != null || preview != null || !prefs(c).contains("address")) return false
        preview = owner
        connect(c)
        return true
    }

    @Synchronized fun endCheck(owner: Any) {
        // A tracking service can take over while the settings screen is leaving composition.
        if (preview === owner) stop()
    }

    private fun connect(c: Context) {
        disconnect()
        val address = prefs(c).getString("address", null) ?: return
        if (!allowed(c)) { report("Allow Nearby devices to record heart rate."); return }
        report("Waiting for monitor signal")
        connection = runCatching {
            val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter?.isEnabled == true) adapter.getRemoteDevice(address)
                .connectGatt(c.applicationContext, preview == null, Listener(c.applicationContext), BluetoothDevice.TRANSPORT_LE) else null
        }.getOrNull()
        if (connection == null) report("Check Bluetooth and reconnect your monitor.")
    }

    @Synchronized fun stop() {
        preview = null
        active = null
        status.value = null
        disconnect()
    }

    private fun disconnect() {
        val gatt = connection
        connection = null
        stream.interrupt()
        batteryAtConnect.value = null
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

    fun summary(c: Context, night: Night): HeartSummary? {
        val file = file(c, night.start)
        return if (file.exists()) file.useLines { heartSummary(it, night.end - night.start) } else null
    }

    private class Listener(val context: Context) : BluetoothGattCallback() {
        private val session = HeartGatt<BluetoothGattCharacteristic, BluetoothGattDescriptor>(stream)
        private fun current(gatt: BluetoothGatt, block: () -> Unit) = synchronized(Heart) {
            if (gatt === connection) try { block() } catch (_: SecurityException) {
                report("Allow Nearby devices to reconnect.")
            }
        }
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = current(gatt) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (session.connected { gatt.discoverServices() } == false) report("Couldn’t read monitor services.")
            } else {
                session.disconnected()
                batteryAtConnect.value = null
                if (newState == BluetoothProfile.STATE_DISCONNECTED) report("Monitor disconnected")
            }
        }
        override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = current(gatt) {
            val characteristic = if (status == BluetoothGatt.GATT_SUCCESS)
                gatt.getService(heartService)?.getCharacteristic(measurement) else null
            val descriptor = characteristic?.getDescriptor(notifications)
            val queued = session.discovered(characteristic, descriptor) { target, cccd ->
                gatt.setCharacteristicNotification(target, true) &&
                    if (Build.VERSION.SDK_INT >= 33) gatt.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
                    else {
                        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        gatt.writeDescriptor(cccd)
                    }
            }
            if (queued == false) report("Monitor couldn’t share heart rate.")
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = current(gatt) {
            val subscribed = session.written(descriptor, status == BluetoothGatt.GATT_SUCCESS) {
                report("Connected · waiting for a reading")
                // Android allows one outstanding GATT request. Subscribe before reading optional battery data.
                gatt.getService(batteryService)?.getCharacteristic(batteryLevel)?.takeIf {
                    it.properties and BluetoothGattCharacteristic.PROPERTY_READ != 0 && gatt.readCharacteristic(it)
                }
            }
            if (subscribed == false) report("Check monitor pairing.")
        }
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            receiveBattery(gatt, characteristic, characteristic.value, status)
        }
        override fun onCharacteristicRead(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            receiveBattery(gatt, characteristic, value, status)
        }
        private fun receiveBattery(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray?, status: Int) = current(gatt) {
            session.battery(characteristic, status == BluetoothGatt.GATT_SUCCESS, value)?.let { batteryAtConnect.value = it }
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            receiveMeasurement(gatt, characteristic, characteristic.value)
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) {
            receiveMeasurement(gatt, characteristic, value)
        }
        private fun receiveMeasurement(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray?) = current(gatt) {
            val reading = session.changed(characteristic, value) {
                if (value != null && value.isNotEmpty() && value[0].toInt() and 6 == 4) report("Check heart monitor contact.")
            } ?: return@current
            val bpm = reading.bpm
            if (preview != null) {
                val intervals = if (reading.rr.any { it in 205..2048 }) " · beat intervals detected" else ""
                status.value = MonitorStatus("$bpm bpm$intervals", android.os.SystemClock.elapsedRealtime())
                return@current
            }
            val start = active ?: return@current
            try {
                val saved = stream.record(now() - start, reading, file(context, start))
                if (saved) status.value = MonitorStatus("$bpm bpm · recording", android.os.SystemClock.elapsedRealtime())
            } catch (_: java.io.IOException) { report("Couldn’t save readings. Check available storage.") }
        }
    }
}

// Keep each pixel column's endpoints and extrema in time order. Never merge across a break.
internal fun chartIndices(data: HeartNight, duration: Long, width: Int): List<Int> = buildList {
    val points = data.points
    fun column(index: Int) = (points[index].offset.toDouble() / duration * width).toInt()
    var first = 0
    while (first < points.size) {
        val x = column(first)
        var low = first
        var high = first
        var next = first + 1
        while (next < points.size && !data.startsSegment(next) && column(next) == x) {
            if (points[next].bpm < points[low].bpm) low = next
            if (points[next].bpm > points[high].bpm) high = next
            next++
        }
        add(first)
        val earlier = minOf(low, high)
        val later = maxOf(low, high)
        if (earlier > first) add(earlier)
        if (later > earlier) add(later)
        if (next - 1 > later) add(next - 1)
        first = next
    }
}

// One listener can auto-reconnect on the same GATT. Only objects from the latest
// discovery belong to this subscription. Heart serializes callbacks and requests.
internal class HeartGatt<C : Any, D : Any>(private val stream: HeartStream) {
    private enum class Phase { DISCONNECTED, DISCOVERING, WRITING, SUBSCRIBED, FAILED }
    private var phase = Phase.DISCONNECTED
    private var measurement: C? = null
    private var pendingWrite: D? = null
    private var pendingBattery: C? = null

    // Null means the callback was out of order and must not change monitor status.
    fun connected(discover: () -> Boolean): Boolean? {
        if (phase != Phase.DISCONNECTED) return null
        stream.interrupt()
        phase = Phase.FAILED
        if (!discover()) return false
        phase = Phase.DISCOVERING
        return true
    }

    fun disconnected() {
        phase = Phase.DISCONNECTED
        measurement = null
        pendingWrite = null
        pendingBattery = null
        stream.interrupt()
    }

    fun discovered(characteristic: C?, descriptor: D?, subscribe: (C, D) -> Boolean): Boolean? {
        if (phase != Phase.DISCOVERING) return null
        phase = Phase.FAILED
        if (characteristic == null || descriptor == null || !subscribe(characteristic, descriptor)) return false
        measurement = characteristic
        pendingWrite = descriptor
        phase = Phase.WRITING
        return true
    }

    fun written(descriptor: D, success: Boolean, readBattery: () -> C?): Boolean? {
        if (phase != Phase.WRITING || descriptor !== pendingWrite) return null
        pendingWrite = null
        phase = if (success) Phase.SUBSCRIBED else Phase.FAILED
        if (success) pendingBattery = readBattery()
        return success
    }

    fun battery(characteristic: C, success: Boolean, value: ByteArray?): Int? {
        if (characteristic !== pendingBattery) return null
        pendingBattery = null
        return if (success && value != null) monitorBattery(value) else null
    }

    fun changed(characteristic: C, value: ByteArray?, invalid: () -> Unit = {}): HeartMeasurement? {
        if (phase != Phase.SUBSCRIBED || characteristic !== measurement) return null
        val reading = value?.let(::heartMeasurement)
        if (reading == null) {
            stream.interrupt()
            invalid()
        }
        return reading
    }
}
