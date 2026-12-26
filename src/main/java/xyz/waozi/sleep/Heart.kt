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

// Bluetooth SIG Heart Rate Measurement flags specify width and optional skin contact detection.
internal fun heartRate(bytes: ByteArray): Int? {
    if (bytes.size < 2) return null
    val flags = bytes[0].toInt()
    if (flags and 6 == 4) return null
    val wide = flags and 1 != 0
    if (wide && bytes.size < 3) return null
    val value = (bytes[1].toInt() and 255) + if (wide) (bytes[2].toInt() and 255) * 256 else 0
    return value.takeIf { it in 1..300 }
}

internal data class HeartPoint(val offset: Long, val bpm: Int)
internal fun heartPoints(lines: Sequence<String>, duration: Long): List<HeartPoint> {
    var last = -1L
    return lines.mapNotNull { line ->
        val offset = line.substringBefore(',').toLongOrNull() ?: return@mapNotNull null
        val bpm = line.substringAfter(',', "").toIntOrNull() ?: return@mapNotNull null
        if (offset <= last || offset > duration || bpm !in 1..300) return@mapNotNull null
        last = offset
        HeartPoint(offset, bpm)
    }.toList()
}

@SuppressLint("MissingPermission")
internal object Heart {
    val status = MutableStateFlow<String?>(null)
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
        val address = prefs.getString("address", null) ?: return
        if (!allowed(c)) { status.value = "Allow Nearby devices to record heart rate."; return }
        active = start
        last = -10000L
        status.value = "Waiting for monitor signal"
        connection = runCatching {
            val adapter = c.getSystemService(BluetoothManager::class.java)?.adapter
            if (adapter?.isEnabled == true) adapter.getRemoteDevice(address)
                .connectGatt(c.applicationContext, true, Listener(c.applicationContext), BluetoothDevice.TRANSPORT_LE) else null
        }.getOrNull()
        if (connection == null) status.value = "Check Bluetooth and reconnect your monitor."
    }

    @Synchronized fun stop() {
        val gatt = connection
        active = null
        connection = null
        status.value = null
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
    fun read(c: Context, night: Night): List<HeartPoint> {
        val end = night.end.takeIf { it > 0 } ?: now()
        val file = file(c, night.start)
        return if (file.exists()) file.useLines { heartPoints(it, end - night.start) } else emptyList()
    }

    private class Listener(val context: Context) : BluetoothGattCallback() {
        private fun current(gatt: BluetoothGatt, block: () -> Unit) = synchronized(Heart) {
            if (gatt === connection) try { block() } catch (_: SecurityException) {
                Heart.status.value = "Allow Nearby devices to reconnect."
            }
        }
        override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = current(gatt) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!gatt.discoverServices()) Heart.status.value = "Couldn’t read monitor services."
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) Heart.status.value = "Monitor disconnected"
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
            if (!subscribed) Heart.status.value = "Monitor couldn’t share heart rate."
        }
        override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) = current(gatt) {
            Heart.status.value = if (status == BluetoothGatt.GATT_SUCCESS) "Connected · waiting for a reading" else "Check monitor pairing."
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
            characteristic.value?.let { onCharacteristicChanged(gatt, characteristic, it) }
        }
        override fun onCharacteristicChanged(gatt: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray) = current(gatt) {
            if (characteristic.uuid != measurement) return@current
            val start = active ?: return@current
            val bpm = heartRate(value) ?: return@current
            val elapsed = now() - start
            if (elapsed - last < 10000) return@current
            try {
                directory(context).mkdirs()
                file(context, start).appendText("$elapsed,$bpm\n")
                last = elapsed
                status.value = "$bpm bpm · recording"
            } catch (_: java.io.IOException) { status.value = "Couldn’t save readings. Check available storage." }
        }
    }
}
