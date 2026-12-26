package xyz.waozi.sleep

import android.app.*
import android.content.*
import android.hardware.*
import android.media.*
import android.os.*
import android.widget.Toast
import kotlin.math.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
private const val FIRE = "xyz.waozi.sleep.FIRE"
private val alarmLock = Mutex()
private val Context.scheduler
    get() = getSystemService(AlarmManager::class.java)!!

fun Context.allowed() = Build.VERSION.SDK_INT < 31 || scheduler.canScheduleExactAlarms()

private fun Context.home() =
    PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), FLAGS)

private fun Context.trigger(w: Wake) =
    PendingIntent.getBroadcast(
        this,
        w.id,
        Intent(this, AlarmReceiver::class.java).setAction(FIRE).putExtra("id", w.id),
        FLAGS,
    )

private fun Context.schedule(w: Wake, after: Long = now()) {
    if (!w.enabled) scheduler.cancel(trigger(w))
    else scheduler.setAlarmClock(AlarmManager.AlarmClockInfo(w.next(after), home()), trigger(w))
}

suspend fun Context.change(w: Wake, delete: Boolean = false) =
    alarmLock.withLock {
        val next = if (delete) w.copy(enabled = false) else w
        schedule(next)
        if (delete) app.store.remove(w) else app.store.save(next)
    }

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.app.scope.launch {
            try {
                alarmLock.withLock {
                    if (intent.action == FIRE) {
                        val wake =
                            context.app.store.alarm(intent.getIntExtra("id", -1)) ?: return@withLock
                        if (wake.enabled) context.ring(wake)
                    } else if (context.allowed()) {
                        context.app.store.enabled().forEach { context.schedule(it) }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }
}

private suspend fun Context.ring(w: Wake, after: Long = now()) {
    startForegroundService(
        Intent(this, Ringer::class.java).putExtra("id", w.id).putExtra("label", w.label)
    )
    val next = w.copy(enabled = w.days != 0, snooze = 0, skipUntil = after)
    app.store.save(next)
    schedule(next, after)
}

private fun Service.notice(alarm: Boolean): Notification.Builder {
    val id = if (alarm) "wake" else "tracking"
    val channel =
        NotificationChannel(
            id,
            if (alarm) "Alarms" else "Sleep tracking",
            if (alarm) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_LOW,
        )
    channel.setSound(null, null)
    getSystemService(NotificationManager::class.java)!!.createNotificationChannel(channel)
    return Notification.Builder(this, id)
        .setSmallIcon(R.drawable.moon)
        .setOngoing(true)
        .setVisibility(Notification.VISIBILITY_PUBLIC)
        .setOnlyAlertOnce(true)
}

private fun Service.action(title: String): Notification.Action =
    Notification.Action.Builder(
            null as android.graphics.drawable.Icon?,
            title,
            PendingIntent.getService(this, 0, Intent(this, javaClass).setAction(title), FLAGS),
        )
        .build()

class Ringer : Service() {
    companion object {
        val ringing = MutableStateFlow<String?>(null)
        const val SNOOZE = "Snooze 10 min"
        const val DISMISS = "Dismiss"
    }

    private var player: MediaPlayer? = null
    private var current = -1
    private val vibrator by lazy { getSystemService(Vibrator::class.java)!! }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        if (intent.action == DISMISS || intent.action == SNOOZE) {
            val id = current
            if (intent.action == SNOOZE)
                app.scope.launch {
                    val alarm = app.store.alarm(id) ?: return@launch
                    try {
                        change(alarm.copy(enabled = true, snooze = now() + 600000))
                    } catch (_: SecurityException) {
                        Toast.makeText(
                                applicationContext,
                                "Allow exact alarms to snooze",
                                Toast.LENGTH_LONG,
                            )
                            .show()
                    }
                }
            stopSelf()
            return START_NOT_STICKY
        }
        current = intent.getIntExtra("id", -1)
        val label = intent.getStringExtra("label") ?: "Wake up"
        val open =
            PendingIntent.getActivity(this, 1, Intent(this, RingingActivity::class.java), FLAGS)
        startForeground(
            2,
            notice(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentTitle(label)
                .setContentText("Time to wake up")
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .addAction(action(SNOOZE))
                .addAction(action(DISMISS))
                .build(),
        )
        ringing.value = label
        vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 650, 800), 0))
        player?.release()
        player =
            MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                )
                isLooping = true
                setOnPreparedListener { it.start() }
                setOnErrorListener { _, _, _ ->
                    audioError()
                    true
                }
                try {
                    setDataSource(
                        applicationContext,
                        android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI,
                    )
                    prepareAsync()
                } catch (_: Exception) {
                    audioError()
                }
            }
        return START_NOT_STICKY
    }

    private fun audioError() {
        Toast.makeText(this, "Cannot play the system alarm sound", Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        player?.release()
        vibrator.cancel()
        ringing.value = null
        super.onDestroy()
    }
}

class Tracker : Service(), SensorEventListener {
    companion object {
        const val STOP = "Finish sleep"
        val running = MutableStateFlow(false)
    }

    private val sensors by lazy { getSystemService(SensorManager::class.java)!! }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var lock: PowerManager.WakeLock? = null
    private var previous: FloatArray? = null
    private var peak = 0f
    private var session: Night? = null
    private var ticker: Job? = null
    private var lastCheck = 0L

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(
            1,
            notice(false)
                .setContentTitle("Tracking sleep")
                .setContentText("Recording phone movement")
                .setContentIntent(home())
                .addAction(action(STOP))
                .build(),
        )
        if (intent?.action == STOP) {
            ticker?.cancel()
            scope.launch {
                val night = session ?: app.store.active()
                if (night != null) app.store.save(night.copy(end = now(), movement = append(night)))
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (ticker != null) return START_STICKY
        if (
            !sensors.registerListener(
                this,
                sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER),
                200000,
            )
        ) {
            Toast.makeText(this, "The accelerometer is unavailable", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        lock =
            getSystemService(PowerManager::class.java)!!
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleep:tracking")
                .apply {
                    setReferenceCounted(false)
                    acquire(300000L)
                }
        ticker =
            scope.launch {
                var night = app.store.active() ?: Night(now()).also { app.store.save(it) }
                session = night
                running.value = true
                while (true) {
                    delay(60000)
                    lock?.acquire(300000L)
                    night = night.copy(movement = append(night))
                    session = night
                    peak = 0f
                    app.store.save(night)
                }
            }
        return START_STICKY
    }

    private fun append(night: Night) =
        night.movement + ('A' + (peak * 6).roundToInt().coerceIn(0, 25))

    override fun onSensorChanged(event: SensorEvent) {
        val old = previous
        previous = event.values.clone()
        if (old == null) return
        val delta = sqrt((0..2).sumOf { (event.values[it] - old[it]).toDouble().pow(2) }).toFloat()
        peak = max(peak, delta)
        val stamp = now()
        if (delta < 2f || stamp - lastCheck < 15000 || !allowed()) return
        lastCheck = stamp
        scope.launch {
            alarmLock.withLock {
                app.store
                    .enabled()
                    .firstOrNull {
                        it.smart && it.snooze == 0L && it.next(stamp) - stamp in 1..1200000
                    }
                    ?.let { ring(it, it.next(stamp)) }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        scope.cancel()
        running.value = false
        sensors.unregisterListener(this)
        lock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}
