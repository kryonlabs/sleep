package xyz.waozi.sleep

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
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
private const val CHECK = "xyz.waozi.sleep.CHECK"
private const val AWAKE = "xyz.waozi.sleep.AWAKE"
private const val FIRE = "xyz.waozi.sleep.FIRE"
private val alarmLock = Mutex()
private val Context.scheduler
    get() = getSystemService(AlarmManager::class.java)!!

fun Context.allowed() = Build.VERSION.SDK_INT < 31 || scheduler.canScheduleExactAlarms()

private fun Context.home() =
    PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), FLAGS)

private fun Context.trigger(w: Wake, due: Long = 0) =
    PendingIntent.getBroadcast(
        this,
        w.id,
        Intent(this, AlarmReceiver::class.java)
            .setAction(FIRE)
            .putExtra("id", w.id)
            .putExtra("due", due),
        FLAGS,
    )

private fun Context.schedule(w: Wake, after: Long = now()) {
    if (!w.enabled) scheduler.cancel(trigger(w))
    else {
        // A clock change can race a pending snooze delivery. Keep its exact identity.
        val due = if (w.snooze != 0L) w.snooze else w.next(after)
        scheduler.setAlarmClock(AlarmManager.AlarmClockInfo(due, home()), trigger(w, due))
    }
    Hue.schedule(this, w, after)
}

suspend fun Context.change(w: Wake, delete: Boolean = false) =
    alarmLock.withLock {
        val old = app.store.alarm(w.id)
        val next = w.copy(enabled = !delete && w.enabled, checkAt = 0)
        schedule(next)
        if (delete) app.store.remove(w) else app.store.save(next)
        clearCheck(w.id)
        if (old != null) {
            if (old.snooze > 0 && (delete || next.snooze == 0L))
                Automation.emit(this, AutomationEvent.ALARM_SNOOZE_CANCELED)
            if (next.enabled && next.skipUntil > now() && next.skipUntil != old.skipUntil)
                Automation.emit(this, AutomationEvent.ALARM_SKIP_NEXT)
            else if (next.enabled && next.next(now()) != old.next(now()))
                Automation.emit(this, AutomationEvent.ALARM_RESCHEDULED)
        }
    }

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        context.app.scope.launch {
            try {
                alarmLock.withLock {
                    if (intent.action == CHECK || intent.action == AWAKE) {
                        val wake = context.app.store.alarm(intent.getIntExtra("id", -1)) ?: return@withLock
                        if (wake.checkAt > 0 && wake.checkAt == intent.getLongExtra("at", 0)) {
                            context.updateCheck(wake, intent.action == AWAKE)
                        }
                    } else if (intent.action == FIRE) {
                        val wake =
                            context.app.store.alarm(intent.getIntExtra("id", -1)) ?: return@withLock
                        val due = intent.getLongExtra("due", 0)
                        if (wake.accepts(due, now())) context.ring(wake, due)
                    } else if (context.allowed()) {
                        context.app.store.enabled().forEach {
                            if (it.fixedAt in 1..now() && it.snooze == 0L) {
                                val expired = it.copy(enabled = false)
                                context.schedule(expired)
                                context.app.store.save(expired)
                            } else context.schedule(it)
                        }
                        context.app.store.pendingChecks().forEach { context.updateCheck(it) }
                    }
                }
            } finally {
                try { context.refreshWidget() } finally { pending.finish() }
            }
        }
    }
}

private suspend fun Context.ring(w: Wake, due: Long) = withContext(NonCancellable) {
    if (w.checkAt > 0) clearCheck(w.id)
    val next = w.consumed(due, now())
    startForegroundService(
        Intent(this@ring, Ringer::class.java)
            .putExtra("id", w.id)
            .putExtra("label", w.label)
            .putExtra("occurrence", next.skipUntil)
            .putExtra("wake", next)
    )
    Hue.wake(this@ring)
    app.store.save(next)
    schedule(next)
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
        const val SNOOZE = "Snooze"
        val controls = MutableStateFlow<Wake?>(null)
        val problem = MutableStateFlow(0 to 0)
        val sequence = MutableStateFlow("")
        private val detectedSmile = MutableStateFlow("")
        internal val smile: kotlinx.coroutines.flow.StateFlow<String> = detectedSmile
        internal fun confirmSmile(round: String) {
            if (controls.value?.puzzle == "Smile" && sequence.value == round) detectedSmile.value = round
        }
        const val DISMISS = "Dismiss"
    }

    private var fade: Job? = null
    private var player: MediaPlayer? = null
    private var current = -1
    private var occurrence = 0L
    private val vibrator by lazy { getSystemService(Vibrator::class.java)!! }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent, flags: Int, startId: Int): Int {
        if (intent.action == DISMISS || intent.action == SNOOZE) {
            val wake = controls.value ?: run { stopSelf(); return START_NOT_STICKY }
            val (a, b) = problem.value
            if (intent.action == DISMISS && wake.challenge) {
                val response = intent.getStringExtra("sequence").orEmpty()
                val correct = challengeSolved(wake.puzzle, a to b, sequence.value, response,
                    intent.getIntExtra("answer", -1))
                if (!correct || (wake.puzzle == "Smile" && response != detectedSmile.value)) return START_NOT_STICKY
                if (wake.puzzle == "Dream diary") {
                    val dream = Dream(now(), response.trim())
                    app.scope.launch { app.store.save(dream) }
                }
            }
            if (intent.action == SNOOZE && (!wake.canSnooze || !allowed())) {
                Toast.makeText(this, "Snooze unavailable", Toast.LENGTH_LONG).show()
                return START_NOT_STICKY
            }
            val id = current
            val token = occurrence
            val stamp = now()
            current = -1
            if (intent.action == DISMISS) Automation.emit(this, AutomationEvent.ALARM_ALERT_DISMISS)
            if (intent.action == DISMISS && wake.checkMinutes > 0 && token != 0L) {
                app.scope.launch {
                    alarmLock.withLock {
                        val pending = app.store.alarm(id)?.afterDismiss(token, stamp) ?: return@withLock
                        try {
                            updateCheck(pending)
                            app.store.save(pending)
                        } catch (_: SecurityException) {
                            Toast.makeText(applicationContext, "Allow exact alarms for wake-up checks", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            if (intent.action == SNOOZE && token != 0L)
                app.scope.launch {
                    try {
                        alarmLock.withLock {
                            val updated = app.store.alarm(id)?.snoozed(token, stamp) ?: return@withLock
                            schedule(updated)
                            app.store.save(updated)
                            Automation.emit(this@Ringer, AutomationEvent.ALARM_SNOOZE_CLICKED)
                            applicationContext.refreshWidget()
                        }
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
        occurrence = intent.getLongExtra("occurrence", 0)
        current = intent.getIntExtra("id", -1)
        @Suppress("DEPRECATION")
        val wake = intent.getSerializableExtra("wake") as Wake
        stopService(Intent(this, WindDownService::class.java))
        detectedSmile.value = ""
        controls.value = wake
        problem.value = challengeSum()
        sequence.value = challengeSequence(wake.puzzle)
        val label = wake.label
        val open =
            PendingIntent.getActivity(this, 1, Intent(this, RingingActivity::class.java), FLAGS)
        startForeground(
            2,
            notice(true)
                .setCategory(Notification.CATEGORY_ALARM)
                .setContentTitle(label)
                .setContentText(if (wake.challenge) "Open to solve the wake-up puzzle" else "Time to wake up")
                .setContentIntent(open)
                .setFullScreenIntent(open, true)
                .apply {
                    if (wake.canSnooze) addAction(action(SNOOZE))
                    if (!wake.challenge) addAction(action(DISMISS))
                }
                .build(),
        )
        ringing.value = label
        Automation.emit(this, AutomationEvent.ALARM_ALERT_START)
        fade?.cancel()
        vibrator.cancel()
        if (wake.vibrate) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 650, 800), 0))
        player?.release()
        player =
            MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
                )
                isLooping = true
                setOnPreparedListener { media ->
                    if (wake.fadeSeconds > 0) {
                        fade = app.scope.launch {
                            for (step in 1..100) {
                                val gain = step / 100f
                                media.setVolume(gain, gain)
                                delay(wake.fadeSeconds * 10L)
                            }
                        }
                    }
                    media.start()
                }
                setOnErrorListener { _, _, _ ->
                    audioError()
                    true
                }
                try {
                    setDataSource(
                        applicationContext,
                        if (wake.tone.isEmpty()) android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI else android.net.Uri.parse(wake.tone),
                    )
                    prepareAsync()
                } catch (_: Exception) {
                    audioError()
                }
            }
        return START_NOT_STICKY
    }

    private fun audioError() {
        Toast.makeText(this, "Cannot play this alarm tone. Select another tone.", Toast.LENGTH_LONG).show()
    }

    override fun onDestroy() {
        fade?.cancel()
        detectedSmile.value = ""
        controls.value = null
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
        @Volatile internal var lastMotionSampleMs = 0L
            private set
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
        val sonar = intent?.action != STOP && Sonar.selected(this)
        if (sonar && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow microphone access before using sonar.", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }
        val audio = intent?.action != STOP && SleepAudio.enabled(this)
        val notification = notice(false)
            .setContentTitle("Tracking sleep")
            .setContentText(if (sonar) "Sensing movement with sonar" else if (audio) "Recording movement and sleep noises" else "Recording phone movement")
            .setContentIntent(home())
            .addAction(action(STOP))
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            val base = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            val mic = if (Build.VERSION.SDK_INT >= 30 && (audio || sonar)) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            startForeground(1, notification, base or mic or Heart.serviceType(this))
        } else startForeground(1, notification)
        if (intent?.action == STOP) {
            finishNight()
            return START_NOT_STICKY
        }
        if (ticker != null || Sonar.running) return START_STICKY
        lastMotionSampleMs = 0L
        if (sonar) {
            Sonar.start(this, onReady = { beginNight(audio = false, sonar = true) },
                onMovement = ::movement, onFailure = { message ->
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    finishNight()
                })
            return START_STICKY
        }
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
        beginNight(audio, sonar = false)
        return START_STICKY
    }

    private var finishing = false

    private fun finishNight() {
        if (finishing) return
        finishing = true
        ticker?.cancel()
        Sonar.stop()
        Heart.stop()
        SleepAudio.stop()
        LucidCues.stop()
        sensors.unregisterListener(this)
        scope.launch {
            ticker?.join()
            val night = session ?: app.store.active()
            if (night != null) {
                app.store.save(night.copy(end = now(), movement = append(night)))
                Automation.emit(this@Tracker, AutomationEvent.SLEEP_TRACKING_STOPPED)
            }
            applicationContext.refreshWidget()
            stopSelf()
        }
    }

    private fun beginNight(audio: Boolean, sonar: Boolean) {
        if (finishing) return
        lock =
            getSystemService(PowerManager::class.java)!!
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleep:tracking")
                .apply {
                    setReferenceCounted(false)
                    acquire(300000L)
                }
        ticker =
            scope.launch {
                var night = app.store.active() ?: Night(now(), sonar = sonar).also { app.store.save(it) }
                session = night
                Heart.start(applicationContext, night.start)
                if (audio) SleepAudio.start(applicationContext, night.start)
                // Cues would disturb the tone that sonar listens to.
                if (!sonar) LucidCues.start(applicationContext, night.start)
                running.value = true
                Automation.emit(this@Tracker, AutomationEvent.SLEEP_TRACKING_STARTED)
                applicationContext.refreshWidget()
                while (true) {
                    delay(60000)
                    lock?.acquire(300000L)
                    night = night.copy(movement = append(night))
                    session = night
                    peak = 0f
                    app.store.save(night)
                }
            }
    }

    private fun append(night: Night) =
        night.movement + ('A' + (peak * 6).roundToInt().coerceIn(0, 25))

    override fun onSensorChanged(event: SensorEvent) {
        val old = previous
        previous = event.values.clone()
        if (old == null) return
        if (session != null) lastMotionSampleMs = event.timestamp / 1_000_000L
        val delta = sqrt((0..2).sumOf { (event.values[it] - old[it]).toDouble().pow(2) }).toFloat()
        movement(delta)
    }

    private fun movement(delta: Float) {
        val stamp = now()
        if (finishing || session == null || LucidCues.shaking(stamp)) return
        peak = max(peak, delta)
        if (delta >= 2f) LucidCues.noteMovement(stamp)
        if (delta < 2f || stamp - lastCheck < 15000 || !allowed()) return
        lastCheck = stamp
        scope.launch {
            alarmLock.withLock {
                app.store
                    .enabled()
                    .firstOrNull {
                        it.smart && it.snooze == 0L && it.next(stamp) - stamp in 1..(it.windowMinutes * 60000L)
                    }
                    ?.let {
                        val due = it.next(stamp)
                        if (due > now()) ring(it, due)
                    }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onDestroy() {
        Sonar.stop()
        Heart.stop()
        SleepAudio.stop()
        LucidCues.stop()
        scope.cancel()
        running.value = false
        sensors.unregisterListener(this)
        lock?.takeIf { it.isHeld }?.release()
        super.onDestroy()
    }
}

internal fun Context.confirmAwake(w: Wake): Intent = Intent(this, AlarmReceiver::class.java)
    .setAction(AWAKE).putExtra("id", w.id).putExtra("at", w.checkAt)
    .setData(android.net.Uri.parse("sleep://awake/${w.id}/${w.checkAt}"))

private fun Context.checkIntent(id: Int, at: Long) = PendingIntent.getBroadcast(this, id,
    Intent(this, AlarmReceiver::class.java).setAction(CHECK).putExtra("id", id).putExtra("at", at), FLAGS)

private fun Context.clearCheck(id: Int) {
    scheduler.cancel(checkIntent(id, 0))
    getSystemService(NotificationManager::class.java)!!.cancel("awake", id)
}

// The check has its own alarm identity so confirming it never cancels a weekly alarm.
private suspend fun Context.updateCheck(w: Wake, confirmed: Boolean = false) {
    val stamp = now()
    val deadline = w.checkAt + 60000L
    if (confirmed && stamp < w.checkAt) return
    if (stamp >= deadline || confirmed) {
        clearCheck(w.id)
        app.store.save(w.copy(checkAt = 0))
        // Don't start a stale alarm after a later reboot or a large clock change.
        if (stamp in deadline until deadline + 60000L) {
            val repeat = w.copy(checkAt = 0, checkMinutes = 0, snoozeLimit = 0)
            startForegroundService(Intent(this, Ringer::class.java).putExtra("id", w.id).putExtra("wake", repeat))
        }
        return
    }
    val due = if (stamp < w.checkAt) w.checkAt else deadline
    scheduler.setAlarmClock(AlarmManager.AlarmClockInfo(due, home()), checkIntent(w.id, w.checkAt))
    if (stamp < w.checkAt) return
    if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
        android.content.pm.PackageManager.PERMISSION_GRANTED) return
    val manager = getSystemService(NotificationManager::class.java)!!
    manager.createNotificationChannel(NotificationChannel("awake", "Wake-up checks", NotificationManager.IMPORTANCE_HIGH))
    val reply = PendingIntent.getBroadcast(this, w.id, confirmAwake(w), FLAGS)
    val notice = Notification.Builder(this, "awake").setSmallIcon(R.drawable.moon)
        .setContentTitle("${w.label} · Are you awake?")
        .setContentText("Confirm within one minute to stop the alarm ringing again.")
        .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .setAction(android.provider.AlarmClock.ACTION_SHOW_ALARMS), FLAGS))
        .setOngoing(true).setTimeoutAfter(deadline - stamp)
        .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "I’m awake", reply).build())
        .build()
    manager.notify("awake", w.id, notice)
    Automation.emit(this, AutomationEvent.ALARM_WAKE_UP_CHECK)
}
