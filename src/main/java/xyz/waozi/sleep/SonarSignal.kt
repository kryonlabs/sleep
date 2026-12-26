package xyz.waozi.sleep

import kotlin.math.*

internal const val sonarRate = 48000
internal const val sonarFrequency = 21000
internal const val sonarFrame = sonarRate / 50 // 20 ms, exactly 420 carrier cycles
internal const val sonarBaseline = 100

/** Matched quadrature detector. Keep only carrier and guard-band projections, never raw audio. */
internal object SonarSignal {
    private val cosine = DoubleArray(sonarFrame) { cos(2 * PI * sonarFrequency * it / sonarRate) }
    private val sine = DoubleArray(sonarFrame) { sin(2 * PI * sonarFrequency * it / sonarRate) }
    private val guardCos = DoubleArray(sonarFrame) { cos(2 * PI * 250 * it / sonarRate) }
    private val guardSin = DoubleArray(sonarFrame) { sin(2 * PI * 250 * it / sonarRate) }

    // Seamless integer-cycle loop. Peak is below -36 dBFS even at unity track gain.
    fun probe() = ShortArray(sonarFrame * 5) { (480 * sine[it % sonarFrame]).roundToInt().toShort() }

    fun measure(samples: ShortArray): Echo {
        require(samples.size == sonarFrame)
        var x = 0.0
        var y = 0.0
        var xc = 0.0
        var xs = 0.0
        var yc = 0.0
        var ys = 0.0
        for (i in samples.indices) {
            val a = samples[i] * cosine[i]
            val b = samples[i] * sine[i]
            x += a
            y += b
            xc += a * guardCos[i]
            xs += a * guardSin[i]
            yc += b * guardCos[i]
            ys += b * guardSin[i]
        }
        val scale = 2.0 / sonarFrame
        val guard = max(hypot(xc - ys, yc + xs), hypot(xc + ys, yc - xs))
        return Echo(x * scale, y * scale, guard * scale)
    }
}

internal data class Echo(val x: Double, val y: Double, val guard: Double) {
    val magnitude = hypot(x, y)
    fun rotationFrom(old: Echo) = atan2(y * old.x - x * old.y, x * old.x + y * old.y)
}

internal class SonarFailure(message: String) : Exception(message)

private fun List<Double>.median() = sorted()[size / 2]

/** Learn stationary phase drift and variation before accepting motion. Changes in the
 * complex sum of the direct path and reflections are relative movement, not distance. */
internal class SonarCalibration(background: List<Echo>, baseline: List<Echo>) {
    private val amplitude: Double
    private val drift: Double
    private val threshold: Double
    private var previous: Echo?
    private var missed = 0

    init {
        require(background.size >= 20 && baseline.size >= sonarBaseline)
        amplitude = baseline.map { it.magnitude }.median()
        val floor = maxOf(1.0, background.map { it.magnitude }.median(), baseline.map { it.guard }.median())
        if (amplitude < 6 * floor || baseline.count { valid(it) } < baseline.size * .9)
            throw SonarFailure("No clear 21 kHz signal. Check media volume and uncover the speaker and microphone.")
        drift = baseline.zipWithNext { a, b -> b.rotationFrom(a) }.median()
        val variation = baseline.zipWithNext { a, b -> change(a, b) }.sorted()
        if (abs(drift) > .5 || variation[variation.size * 9 / 10] > .12)
            throw SonarFailure("Unstable sonar signal. Keep the phone still and try again in a quiet room.")
        threshold = max(.008, variation.median() * 4)
        previous = baseline.last().takeIf { valid(it) }
    }

    private fun valid(e: Echo) = e.magnitude in amplitude * .25..amplitude * 4 && e.magnitude > 3 * e.guard

    private fun change(a: Echo, b: Echo): Double {
        val dx = b.x - (a.x * cos(drift) - a.y * sin(drift))
        val dy = b.y - (a.y * cos(drift) + a.x * sin(drift))
        return hypot(dx, dy) / amplitude
    }

    fun movement(echo: Echo): Float? {
        if (!valid(echo)) {
            previous = null
            if (++missed >= 50) throw SonarFailure("Sonar signal lost. Check the speaker and microphone before restarting.")
            return null
        }
        missed = 0
        val old = previous
        previous = echo
        if (old == null) return null
        return ((change(old, echo) - threshold) * 24).coerceIn(0.0, 25.0 / 6).toFloat()
    }
}
