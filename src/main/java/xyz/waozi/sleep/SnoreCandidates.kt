package xyz.waozi.sleep

import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder.LITTLE_ENDIAN
import kotlin.math.sqrt

internal data class SnoreCandidate(val at: Long, val durationMs: Int)

/** Read only the fixed mono PCM16 format written by NoiseLog. No audio leaves the night folder. */
@Throws(IOException::class)
internal fun File.snoreCandidates(): List<SnoreCandidate> {
    val start = nameWithoutExtension.toLongOrNull() ?: throw IOException("Missing clip timestamp")
    val results = mutableListOf<SnoreCandidate>()
    DataInputStream(inputStream().buffered()).use { input ->
        val header = ByteArray(44)
        input.readFully(header)
        val h = ByteBuffer.wrap(header).order(LITTLE_ENDIAN)
        val bytes = h.getInt(40)
        if (String(header, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(header, 8, 8, Charsets.US_ASCII) != "WAVEfmt " ||
            String(header, 36, 4, Charsets.US_ASCII) != "data" ||
            h.getInt(16) != 16 || h.getShort(20).toInt() != 1 || h.getShort(22).toInt() != 1 ||
            h.getInt(24) != sampleRate || h.getShort(34).toInt() != 16 ||
            bytes !in 1..(sampleRate * 2 * 15) || bytes % (2 * frameSamples) != 0 ||
            length() != 44L + bytes || h.getInt(4) != bytes + 36) throw IOException("Invalid noise clip")

        val buffer = ByteBuffer.allocate(frameSamples * 2).order(LITTLE_ENDIAN)
        val reduced = DoubleArray(frameSamples / 8)
        val frames = bytes / buffer.capacity()
        var first = -1
        var last = -1
        var matches = 0
        // Allow one missing 100 ms frame inside a burst. Reject clicks and sustained drones.
        for (i in 0 until frames) {
            input.readFully(buffer.array())
            if (vibratingFrame(buffer, reduced)) {
                if (first == -1) first = i
                last = i
                matches++
            } else if (first >= 0 && i - last >= 2) {
                val span = last - first + 1
                if (span in 3..25 && matches >= 3 && matches * 4 >= span * 3) {
                    results.add(SnoreCandidate(start + first * 100L, span * 100))
                }
                first = -1
                matches = 0
            }
        }
    }
    return results
}

/** Acoustic screening heuristic, not a trained classifier. Look for low-frequency, textured
 * periodic sound. Reject flat tones, DC, weak frames and predominantly high-frequency noise. */
private fun vibratingFrame(buffer: ByteBuffer, x: DoubleArray): Boolean {
    buffer.rewind()
    var raw = 0.0
    var mean = 0.0
    for (i in x.indices) {
        var sum = 0.0
        repeat(8) {
            val s = buffer.short.toDouble()
            sum += s
            raw += s * s
        }
        x[i] = sum / 8
        mean += x[i]
    }
    mean /= x.size
    var power = 0.0
    var adjacent = 0.0
    for (i in x.indices) {
        x[i] -= mean
        power += x[i] * x[i]
        if (i > 0) adjacent += x[i] * x[i - 1]
    }
    if (power < x.size * 32.0 * 32.0 || power * 8 < raw * .48 || adjacent < power * .52) return false

    // A single sinusoid obeys x[n-1]+x[n+1] = 2 cos(w) x[n]. Require richer audio.
    val coefficient = (2 * adjacent - x[0] * x[1] - x.last() * x[x.lastIndex - 1]) /
        (power - x[0] * x[0] - x.last() * x.last())
    var residual = 0.0
    for (i in 1 until x.lastIndex) {
        val error = x[i - 1] + x[i + 1] - coefficient * x[i]
        residual += error * error
    }
    if (residual < power * .006) return false

    // At 2 kHz, periods of 10–36 samples correspond to approximately 56–200 Hz.
    for (lag in 10..36) {
        var cross = 0.0
        var left = 0.0
        var right = 0.0
        for (i in lag until x.size) {
            cross += x[i] * x[i - lag]
            left += x[i] * x[i]
            right += x[i - lag] * x[i - lag]
        }
        if (cross > .48 * sqrt(left * right)) return true
    }
    return false
}
