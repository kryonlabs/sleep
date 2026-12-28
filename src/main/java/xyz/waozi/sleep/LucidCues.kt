package xyz.waozi.sleep

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.VibrationEffect
import android.os.Vibrator
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow

/** The cues of the latest night that had any. */
internal data class CueLog(val night: Long, val count: Int, val first: Long, val last: Long)

object LucidCues {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var sound: Job? = null
    @Volatile private var moved = 0L
    @Volatile private var shakingUntil = 0L
    internal val problem = MutableStateFlow<String?>(null)
    internal val log = MutableStateFlow<CueLog?>(null)

    private fun prefs(context: Context) = context.getSharedPreferences("lucid", Context.MODE_PRIVATE)

    internal fun load(context: Context): CuePlan {
        val p = prefs(context)
        val d = CuePlan()
        if (log.value == null && p.getInt("logCount", 0) > 0)
            log.value = CueLog(p.getLong("logNight", 0), p.getInt("logCount", 0), p.getLong("logFirst", 0), p.getLong("logLast", 0))
        return CuePlan(p.getBoolean("enabled", d.enabled), p.getString("sound", d.sound) ?: d.sound,
            p.getInt("volume", d.volume), p.getBoolean("vibrate", d.vibrate), p.getInt("first", d.firstMinutes),
            p.getInt("every", d.everyMinutes), p.getInt("count", d.count), p.getInt("gap", d.gapSeconds),
            p.getBoolean("louder", d.louder), p.getInt("still", d.stillMinutes))
    }

    internal fun save(context: Context, plan: CuePlan) {
        prefs(context).edit().putBoolean("enabled", plan.enabled).putString("sound", plan.sound)
            .putInt("volume", plan.volume).putBoolean("vibrate", plan.vibrate).putInt("first", plan.firstMinutes)
            .putInt("every", plan.everyMinutes).putInt("count", plan.count).putInt("gap", plan.gapSeconds)
            .putBoolean("louder", plan.louder).putInt("still", plan.stillMinutes).apply()
    }

    internal fun ownSound(context: Context) = prefs(context).getString("own", "") ?: ""
    internal fun setOwnSound(context: Context, uri: String) = prefs(context).edit().putString("own", uri).apply()

    /** The plan is read again for every check, so changes apply to the current night. */
    fun start(context: Context, night: Long) {
        if (job?.isActive == true) return
        val app = context.applicationContext
        val timer = CueTimer(night)
        moved = 0L
        job = scope.launch {
            while (isActive) {
                val plan = load(app)
                val stamp = now()
                val ringing = Ringer.ringing.value != null
                if (ringing) moved = stamp
                val cue = timer.due(plan, stamp, moved, ringing)
                if (cue != null) {
                    play(app, plan, plan.gain(cue))
                    record(app, night, now())
                }
                delay(if (timer.playing) 1000L else 10000L)
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        silence()
    }

    /** Strong movement, as used by the smart alarm. */
    fun noteMovement(stamp: Long) { moved = stamp }

    /** The phone's own vibration must not count as movement or wake anyone early. */
    fun shaking(stamp: Long) = stamp < shakingUntil

    fun silence() {
        sound?.cancel()
        sound = null
    }

    internal fun play(context: Context, plan: CuePlan, gain: Float) {
        silence()
        problem.value = null
        val app = context.applicationContext
        if (plan.vibrate) {
            shakingUntil = now() + 1500L
            app.getSystemService(Vibrator::class.java)!!.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 180, 220, 180), -1))
        }
        if (gain <= 0f) return
        sound = scope.launch {
            try {
                val own = ownSound(app)
                if (plan.sound == ownCue && own.isNotEmpty()) playOwn(app, own, gain) else playTone(plan.sound, gain)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem.value = "The cue sound could not play. Choose another sound."
            }
        }
    }

    // Media volume and routing apply, so cues stay in connected headphones.
    private fun attributes() = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()

    private suspend fun playTone(name: String, gain: Float) {
        val samples = withContext(Dispatchers.Default) { cueSound(name) }
        val track = AudioTrack.Builder().setAudioAttributes(attributes())
            .setAudioFormat(AudioFormat.Builder().setSampleRate(cueRate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size * 2).build()
        try {
            check(track.write(samples, 0, samples.size) == samples.size)
            track.setVolume(gain)
            track.play()
            delay(samples.size * 1000L / cueRate + 300L)
        } finally { track.release() }
    }

    // A long recording is cut off, so it can't run into the next cue.
    private suspend fun playOwn(context: Context, uri: String, gain: Float) {
        val player = MediaPlayer()
        try {
            player.setAudioAttributes(attributes())
            player.setDataSource(context, Uri.parse(uri))
            player.setVolume(gain, gain)
            player.setOnPreparedListener { it.start() }
            player.setOnErrorListener { _, _, _ ->
                problem.value = "The cue sound could not play. Choose another sound."
                true
            }
            player.prepareAsync()
            delay(8000L)
        } finally { player.release() }
    }

    private fun record(context: Context, night: Long, stamp: Long) {
        val old = log.value
        val next = if (old != null && old.night == night) CueLog(night, old.count + 1, old.first, stamp)
            else CueLog(night, 1, stamp, stamp)
        log.value = next
        prefs(context).edit().putLong("logNight", next.night).putInt("logCount", next.count)
            .putLong("logFirst", next.first).putLong("logLast", next.last).apply()
    }
}
