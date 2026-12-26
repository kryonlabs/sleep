package xyz.waozi.sleep

import android.Manifest.permission.RECORD_AUDIO
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object SleepAudio {
    internal val microphone = Mutex()
    internal fun prefs(context: Context) = context.getSharedPreferences("monitor", Context.MODE_PRIVATE)
    fun enabled(context: Context) = !Sonar.selected(context) && prefs(context).getBoolean("enabled", false) &&
        context.checkSelfPermission(RECORD_AUDIO) == PERMISSION_GRANTED

    internal fun directory(context: Context, start: Long) = context.noBackupFilesDir.resolve("sounds/$start")
    internal val problem = MutableStateFlow<String?>(null)
    @OptIn(ExperimentalCoroutinesApi::class)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    @Volatile
    private var job: Job? = null
    internal suspend fun awaitFlush() { job?.takeIf { it.isCancelled }?.join() }
    private var active: Long? = null
    private val files = Any()

    @Synchronized fun start(context: Context, start: Long) {
        if (!enabled(context) || (active == start && job?.isActive == true)) return
        stop()
        active = start
        val app = context.applicationContext
        problem.value = null
        job = scope.launch {
            try {
                microphone.withLock { capture(app, start) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                problem.value = "Sound monitoring stopped. Check microphone access and free storage."
            }
        }
    }

    @Synchronized fun stop() {
        job?.cancel()
        active = null
    }

    @Synchronized fun delete(context: Context, start: Long): Boolean {
        if (active == start) stop()
        return synchronized(files) { directory(context, start).deleteRecursively() }
    }

    @SuppressLint("MissingPermission") // Checked on the worker immediately before opening the mic.
    private fun CoroutineScope.capture(context: Context, start: Long) {
        check(enabled(context))
        val channel = AudioFormat.CHANNEL_IN_MONO
        val format = AudioFormat.ENCODING_PCM_16BIT
        val minimum = AudioRecord.getMinBufferSize(sampleRate, channel, format)
        check(minimum > 0)
        val recorder = AudioRecord(MediaRecorder.AudioSource.MIC, sampleRate, channel, format,
            maxOf(minimum, frameSamples * 8))
        try {
            ensureActive()
            recorder.startRecording()
            check(recorder.recordingState == AudioRecord.RECORDSTATE_RECORDING)
            val samples = ShortArray(frameSamples)
            val log = synchronized(files) {
                ensureActive()
                NoiseLog(directory(context, start), prefs(context).getInt("threshold", -35))
            }
            try {
                while (isActive) {
                    var offset = 0
                    while (offset < samples.size && isActive) {
                        val read = recorder.read(samples, offset, samples.size - offset)
                        check(read > 0)
                        offset += read
                    }
                    synchronized(files) { if (isActive) log.add(now() - 100, samples) }
                }
            } finally {
                synchronized(files) { if (directory(context, start).exists()) log.close() }
            }
        } finally {
            recorder.release()
        }
    }
}
