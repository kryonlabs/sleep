package xyz.waozi.sleep

import android.app.*
import android.content.Intent
import android.media.*
import android.os.PowerManager
import android.os.SystemClock.elapsedRealtime
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

class WindDownService : Service() {
    companion object {
        internal val until = MutableStateFlow(0L)
        internal val problem = MutableStateFlow<String?>(null)
        internal val difference = MutableStateFlow(0)
        internal val mix = MutableStateFlow(NatureMix(0f, 0f, 0f))
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attributes).setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { if (it < 0) stopSelf() }.build()
    private val manager by lazy { getSystemService(AudioManager::class.java)!! }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") {
            stopSelf()
            return START_NOT_STICKY
        }
        if (until.value != 0L) return START_NOT_STICKY
        if (Sonar.running) {
            problem.value = "Finish sonar tracking before playing sleep sounds."
            stopSelf()
            return START_NOT_STICKY
        }
        val prefs = getSharedPreferences("windDown", MODE_PRIVATE)
        val minutes = prefs.getInt("minutes", 30)
        val fade = prefs.getInt("fade", 30)
        mix.value = prefs.readMix()
        difference.value = prefs.getInt("difference", 0)
        val station = if (prefs.getBoolean("radio", false)) prefs.getString("station", "").orEmpty() else null
        val channel = "windDown"
        getSystemService(NotificationManager::class.java)!!.createNotificationChannel(
            NotificationChannel(channel, "Sleep sounds", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0, Intent(this, WindDownService::class.java)
            .setAction("stop"), PendingIntent.FLAG_IMMUTABLE)
        val home = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val duration = minutes * 60000L
        startForeground(73, Notification.Builder(this, channel)
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Sleep sounds")
            .setContentIntent(home).setOngoing(true).setWhen(System.currentTimeMillis() + duration)
            .setUsesChronometer(true).setChronometerCountDown(true)
            .addAction(Notification.Action.Builder(null, "Stop", stop).build()).build())
        problem.value = null
        if (manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            problem.value = "Audio is in use. Try again when it’s free."
            stopSelf()
            return START_NOT_STICKY
        }
        val end = elapsedRealtime() + duration
        until.value = end
        scope.launch {
            try {
                if (station == null) withContext(Dispatchers.IO) { play(end, fade) }
                else radio(station, end, fade)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { problem.value = if (station != null) "Radio stopped. Check the HTTPS audio stream and connection." else "Playback stopped. Check your audio output." }
            finally { stopSelf() }
        }
        return START_NOT_STICKY
    }

    private suspend fun radio(url: String, end: Long, fade: Int) {
        require(radioAddress(url))
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(attributes)
            player.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            val ready = CompletableDeferred<Boolean>()
            val ended = CompletableDeferred<Boolean>()
            player.setOnPreparedListener { ready.complete(true) }
            player.setOnErrorListener { _, _, _ -> ready.complete(false); ended.complete(false); true }
            player.setOnCompletionListener { ended.complete(true) }
            player.setDataSource(applicationContext, android.net.Uri.parse(url), mapOf("android-allow-cross-domain-redirect" to "0"))
            player.prepareAsync()
            check(withTimeoutOrNull(20000) { ready.await() } == true)
            player.start()
            Automation.emit(this, AutomationEvent.LULLABY_START)
            var fading = false
            while (elapsedRealtime() < end && !ended.isCompleted) {
                val volume = fadeGain(end - elapsedRealtime(), fade)
                if (volume < 1f && !fading) {
                    Automation.emit(this, AutomationEvent.LULLABY_VOLUME_DOWN)
                    fading = true
                }
                player.setVolume(volume, volume)
                delay(200)
            }
            if (ended.isCompleted) check(ended.await())
        } finally { player.release() }
    }

    private fun CoroutineScope.play(end: Long, fade: Int) {
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val channel = AudioFormat.CHANNEL_OUT_STEREO
        val minimum = AudioTrack.getMinBufferSize(mixRate, channel, encoding)
        check(minimum > 0)
        val lock = getSystemService(PowerManager::class.java)!!
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sleep:windDown")
        val track = AudioTrack.Builder().setAudioAttributes(attributes).setAudioFormat(
            AudioFormat.Builder().setEncoding(encoding).setSampleRate(mixRate).setChannelMask(channel).build())
            .setBufferSizeInBytes(maxOf(minimum, 4096)).build()
        try {
            lock.acquire((end - elapsedRealtime()).coerceAtLeast(1) + 5000)
            val synth = NatureSynth()
            val tones = StereoTones()
            val mono = ShortArray(512)
            val block = ShortArray(1024)
            track.play()
            Automation.emit(this@WindDownService, AutomationEvent.LULLABY_START)
            var fading = false
            while (isActive) {
                val left = end - elapsedRealtime()
                if (left <= 0) break
                if (!fading && left <= fade * 1000L) {
                    fading = true
                    Automation.emit(this@WindDownService, AutomationEvent.LULLABY_VOLUME_DOWN)
                }
                val gain = fadeGain(left, fade)
                synth.render(mono, mix.value, gain)
                tones.mix(mono, block, difference.value, gain)
                var offset = 0
                while (offset < block.size && isActive) {
                    val n = track.write(block, offset, block.size - offset)
                    check(n > 0)
                    offset += n
                }
            }
        } finally {
            track.release()
            if (lock.isHeld) lock.release()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        manager.abandonAudioFocusRequest(focus)
        if (until.value != 0L) Automation.emit(this, AutomationEvent.LULLABY_STOP)
        until.value = 0L
        super.onDestroy()
    }
}
