package xyz.waozi.sleep

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.sqrt

internal class ShakeCounter {
    private var last = -300L
    private var armed = false
    var count = 0
        private set
    fun sample(ms: Long, magnitude: Float) {
        if (magnitude in 7f..13f) armed = true
        if (armed && magnitude >= 18f && ms - last >= 300) {
            count++
            last = ms
            armed = false
        }
    }
}

internal fun sensorKind(mode: String) = when (mode) {
    "Light" -> Sensor.TYPE_LIGHT
    "Shake" -> Sensor.TYPE_ACCELEROMETER
    else -> null
}

@Composable
internal fun SensorChallenge(mode: String, token: String, done: (String) -> Unit) = androidx.compose.foundation.layout.Column {
    val manager = LocalContext.current.getSystemService(SensorManager::class.java)!!
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state by lifecycle.currentStateFlow.collectAsStateWithLifecycle(minActiveState = Lifecycle.State.CREATED)
    var reading by remember(token) { mutableIntStateOf(0) }
    var unavailable by remember(token) { mutableStateOf(false) }
    val light = mode == "Light"
    val goal = if (light) 80 else 10
    Text(if (light) "Find a bright spot · $reading / $goal lux" else "Shake the phone · $reading of $goal")
    LinearProgressIndicator(progress = { (reading.toFloat() / goal).coerceIn(0f, 1f) })
    if (unavailable) Text("Sensor unavailable. Check sensor access and reopen this alarm.")
    if (state != Lifecycle.State.RESUMED) return@Column
    DisposableEffect(mode, token) {
        val counter = ShakeCounter()
        val sensor = manager.getDefaultSensor(requireNotNull(sensorKind(mode)))
        val listener = object : SensorEventListener {
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            override fun onSensorChanged(event: SensorEvent) {
                val v = event.values
                if (light) reading = v[0].toInt()
                else {
                    counter.sample(event.timestamp / 1000000L, sqrt(v[0]*v[0] + v[1]*v[1] + v[2]*v[2]))
                    reading = counter.count
                }
                if (reading >= goal) done(token)
            }
        }
        unavailable = sensor == null || !manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { manager.unregisterListener(listener) }
    }
}
