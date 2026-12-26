package xyz.waozi.sleep

import android.Manifest.permission.RECORD_AUDIO
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.*
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicBoolean

object Sonar {
    fun selected(context: Context) = SleepAudio.prefs(context).getBoolean("sonar", false)
    internal val busy = MutableStateFlow(false)
    internal val ready = MutableStateFlow(false)
    internal val problem = MutableStateFlow<String?>(null)
    val running get() = busy.value
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    // Tracker owns the session. No movement callbacks are made until calibration succeeds.
    fun start(context: Context, onReady: () -> Unit, onMovement: (Float) -> Unit, onFailure: (String) -> Unit) {
        if (running) return
        val app = context.applicationContext
        busy.value = true
        problem.value = null
        job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    SleepAudio.microphone.withLock {
                        sense(app, { withContext(Dispatchers.Main) { ready.value = true; onReady() } },
                            { value -> withContext(Dispatchers.Main) { onMovement(value) } })
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                val message = (e as? SonarFailure)?.message ?: "Sonar stopped. Check microphone access and 48 kHz audio support."
                problem.value = message
                onFailure(message)
            } finally {
                if (job == coroutineContext[Job]) stop()
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        ready.value = false
        busy.value = false
    }

    private fun requireRoute(condition: Boolean) {
        if (!condition) throw SonarFailure("Sonar requires the built-in speaker and microphone. Disconnect headphones and external audio devices.")
    }

    @SuppressLint("MissingPermission")
    private suspend fun sense(context: Context, calibrated: suspend () -> Unit, movement: suspend (Float) -> Unit) {
        if (!selected(context) || context.checkSelfPermission(RECORD_AUDIO) != PERMISSION_GRANTED)
            throw SonarFailure("Enable sonar and allow microphone access before tracking.")
        if (SleepAudio.prefs(context).getBoolean("enabled", false))
            throw SonarFailure("Turn off noise recording before using sonar.")
        val manager = context.getSystemService(AudioManager::class.java)!!
        if (manager.mode != AudioManager.MODE_NORMAL || manager.isMusicActive || WindDownService.until.value != 0L)
            throw SonarFailure("End calls and stop audio playback before using sonar.")
        if (manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0 || manager.isMicrophoneMute)
            throw SonarFailure("Unmute media and the microphone to use sonar.")
        val outputs = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val speaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
        val mic = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        requireRoute(speaker != null && mic != null && outputs.all {
            it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER || it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE ||
                it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE
        })
        val encoding = AudioFormat.ENCODING_PCM_16BIT
        val input = AudioFormat.CHANNEL_IN_MONO
        val output = AudioFormat.CHANNEL_OUT_MONO
        val minRead = AudioRecord.getMinBufferSize(sonarRate, input, encoding)
        val minWrite = AudioTrack.getMinBufferSize(sonarRate, output, encoding)
        if (minRead <= 0 || minWrite <= 0) throw SonarFailure("This device cannot run sonar at 48 kHz.")
        val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, sonarRate, input, encoding,
            maxOf(minRead, sonarFrame * 16))
        try {
            check(recorder.state == AudioRecord.STATE_INITIALIZED)
            requireRoute(recorder.setPreferredDevice(mic))
            val probe = SonarSignal.probe()
            val track = AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(encoding).setSampleRate(sonarRate).setChannelMask(output).build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(probe.size * 2).build()
            try {
                requireRoute(track.setPreferredDevice(speaker))
                check(track.write(probe, 0, probe.size) == probe.size)
                check(track.setLoopPoints(0, probe.size, -1) == AudioTrack.SUCCESS)
                check(track.setVolume(0f) == AudioTrack.SUCCESS)
                val rerouted = AtomicBoolean(false)
                val routeListener = AudioRouting.OnRoutingChangedListener {
                    if (it.routedDevice?.id != speaker!!.id) {
                        rerouted.set(true)
                        track.setVolume(0f)
                    }
                }
                track.addOnRoutingChangedListener(routeListener, Handler(Looper.getMainLooper()))
                try {
                    currentCoroutineContext().ensureActive()
                    recorder.startRecording()
                    check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
                    track.play()
                    val frame = ShortArray(sonarFrame)
                    suspend fun read(): Echo {
                        var offset = 0
                        while (offset < frame.size) {
                            currentCoroutineContext().ensureActive()
                            val count = recorder.read(frame, offset, frame.size - offset)
                            check(count > 0)
                            offset += count
                        }
                        requireRoute(!rerouted.get() && track.routedDevice?.id == speaker!!.id && recorder.routedDevice?.id == mic!!.id)
                        return SonarSignal.measure(frame)
                    }
                    // Measure ambient ultrasound with the routed output muted, then ramp up.
                    repeat(10) { read() }
                    val background = List(25) { read() }
                    repeat(10) { check(track.setVolume((it + 1) / 10f) == AudioTrack.SUCCESS); read() }
                    repeat(15) { read() }
                    val calibration = SonarCalibration(background, List(sonarBaseline) { read() })
                    calibrated()
                    while (true) {
                        var peak: Float? = null
                        repeat(5) {
                            calibration.movement(read())?.let { peak = maxOf(peak ?: it, it) }
                        }
                        peak?.let { movement(it) }
                    }
                } finally {
                    track.removeOnRoutingChangedListener(routeListener)
                    track.setVolume(0f)
                }
            } finally { track.release() }
        } finally { recorder.release() }
    }
}
