package xyz.waozi.sleep

import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

internal const val mixRate = 22050
internal data class NatureMix(val rain: Float, val surf: Float, val wind: Float) {
    val audible get() = rain + surf + wind > 0f
}

internal fun fadeGain(remainingMs: Long, fadeSeconds: Int) =
    (remainingMs / (1000f * fadeSeconds)).coerceIn(0f, 1f)

internal data class Breath(val inhale: Boolean, val seconds: Int, val expansion: Float)
internal fun breathAt(ms: Long): Breath {
    val phase = ms % 10000
    val inhale = phase < 4000
    val left = (if (inhale) 4000 else 10000) - phase
    return Breath(inhale, ((left + 999) / 1000).toInt(), if (inhale) phase / 4000f else left / 6000f)
}

/** Continuous filtered noise. The swell and gust envelopes run independently of block size. */
internal class NatureSynth(private val random: Random = Random.Default) {
    private var sea = 0f
    private var air = 0f
    private var hiss = 0f
    private var frame = 0L
    private var rainGain = 0f
    private var surfGain = 0f
    private var windGain = 0f

    fun render(out: ShortArray, mix: NatureMix, gain: Float) {
        for (i in out.indices) {
            val t = frame++.toDouble() / mixRate
            val swell = .6 + .32 * sin(t * 2 * PI / 8) + .08 * sin(t * 1.31)
            val gust = .63 + .23 * sin(t * .43) + .14 * sin(t * 1.12)
            val drop = random.nextFloat() * 2 - 1
            hiss += .23f * (drop - hiss)
            sea += .09f * (random.nextFloat() * 2 - 1 - sea)
            air += .018f * (random.nextFloat() * 2 - 1 - air)
            rainGain += .002f * (mix.rain * gain - rainGain)
            surfGain += .002f * (mix.surf * gain - surfGain)
            windGain += .002f * (mix.wind * gain - windGain)
            val signal = rainGain * (drop - hiss) * .22 + surfGain * sea * swell + windGain * air * gust * 2
            out[i] = (signal.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
        }
    }
}
