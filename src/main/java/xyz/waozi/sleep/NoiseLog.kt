package xyz.waozi.sleep

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.log10
import kotlin.math.roundToInt

internal const val sampleRate = 16000
internal const val frameSamples = sampleRate / 10
internal const val clipLimit = 120
internal data class SoundLevel(val at: Long, val db: Int)

internal fun File.clips() = listFiles().orEmpty().filter { it.extension == "wav" }.sortedBy { it.name }

internal fun File.levels() = resolve("levels").takeIf { it.exists() }?.useLines { lines ->
    lines.mapNotNull {
        val at = it.substringBefore(',').toLongOrNull() ?: return@mapNotNull null
        val db = it.substringAfter(',').toIntOrNull() ?: return@mapNotNull null
        SoundLevel(at, db)
    }.toList()
}.orEmpty()

/** Each frame contains 100 ms of mono PCM16. Only triggered frames and their tail reach disk. */
internal class NoiseLog(private val dir: File, private val threshold: Int) : AutoCloseable {
    private val pcm = ByteArrayOutputStream()
    private var count = dir.clips().size
    private var start = 0L
    private var quiet = 0
    private var armed = true
    private var peak: SoundLevel? = null
    private var frames = 0

    init {
        check(dir.mkdirs() || dir.isDirectory)
        // A newline commits a peak. Never join an interrupted write to the next minute.
        val levels = dir.resolve("levels")
        if (levels.exists()) RandomAccessFile(levels, "rw").use { file ->
            var end = file.length()
            while (end > 0) {
                file.seek(end - 1)
                if (file.read() == '\n'.code) break
                end--
            }
            if (end < file.length()) file.setLength(end)
        }
    }

    fun add(at: Long, samples: ShortArray) {
        require(samples.size == frameSamples)
        var power = 0L
        for (s in samples) power += s.toLong() * s
        val db = (10 * log10(power.coerceAtLeast(1).toDouble() / samples.size / 32768 / 32768))
            .roundToInt().coerceAtLeast(-96)
        if (db > (peak?.db ?: -97)) peak = SoundLevel(at, db)
        if (++frames == 600) flushLevel()
        if (count >= clipLimit) return
        quiet = if (db >= threshold) 0 else quiet + 1
        if (quiet >= 20) armed = true
        if (pcm.size() == 0) {
            if (!armed || quiet != 0) return
            start = at
            armed = false
        }
        for (s in samples) {
            pcm.write(s.toInt())
            pcm.write(s.toInt() shr 8)
        }
        if (quiet >= 20 || pcm.size() >= sampleRate * 2 * 15) flushClip()
    }

    private fun flushLevel() {
        val level = peak ?: return
        peak = null
        frames = 0
        dir.resolve("levels").appendText("${level.at},${level.db}\n")
    }

    private fun flushClip() {
        val size = pcm.size()
        if (size == 0) return
        val header = ByteBuffer.allocate(44).order(LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(sampleRate).putInt(sampleRate * 2)
            .putShort(2).putShort(16).put("data".toByteArray()).putInt(size).array()
        val temp = dir.resolve("$start.part")
        try {
            temp.outputStream().use { it.write(header); pcm.writeTo(it) }
            check(temp.renameTo(dir.resolve("$start.wav")))
            count++
        } finally {
            pcm.reset()
            temp.delete()
        }
    }

    override fun close() {
        flushClip()
        flushLevel()
    }
}
