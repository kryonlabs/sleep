package xyz.waozi.sleep

import kotlin.math.*

internal val cueSounds = listOf("Chime", "Bell", "Rising", "Hum")
internal const val ownCue = "My sound"

/** When and how lucid dreaming cues play. Times count from the start of tracking. */
internal data class CuePlan(
    val enabled: Boolean = false,
    val sound: String = "Chime",
    val volume: Int = 30,
    val vibrate: Boolean = false,
    val firstMinutes: Int = 300,
    val everyMinutes: Int = 60,
    val count: Int = 3,
    val gapSeconds: Int = 20,
    val louder: Boolean = true,
    val stillMinutes: Int = 5,
) {
    /** Loudness follows the square of the slider, which sounds even to the ear. */
    fun gain(cue: Int): Float {
        val share = if (louder) (cue + 1f) / count else 1f
        val level = volume / 100f * share
        return level * level
    }

    val summary: String get() {
        val hours = firstMinutes / 60
        val rest = firstMinutes % 60
        val first = if (hours == 0) "$rest min" else if (rest == 0) "$hours h" else "$hours h $rest min"
        val cues = if (count == 1) "one cue" else "$count cues, $gapSeconds s apart"
        return "After $first: $cues" + if (everyMinutes == 0) ". Once a night." else ". Again every $everyMinutes min."
    }
}

/** Decides when a cue is due. A round waits up to half an hour for you to lie still, and
 * moving during a round ends it, so cues don't keep playing to someone awake. */
internal class CueTimer(private val start: Long) {
    private var round = -1L
    private var played = 0
    private var lastCue = 0L
    private var over = true
    val playing get() = !over

    /** The number of the cue to play now within its round, or null. */
    fun due(plan: CuePlan, stamp: Long, moved: Long, ringing: Boolean = false): Int? {
        val elapsed = stamp - start - plan.firstMinutes * 60000L
        if (!plan.enabled || ringing || elapsed < 0) {
            over = true
            return null
        }
        val every = plan.everyMinutes * 60000L
        val current = if (every == 0L) 0L else elapsed / every
        // A suspended phone may skip one or more rounds. Never replay an old
        // cue, or use its index with a newly shortened volume ramp.
        val gap = plan.gapSeconds * 1000L
        val sinceCue = stamp - lastCue
        if (current != round || played >= plan.count || sinceCue >= 2 * gap) over = true
        if (over) {
            if (current <= round || elapsed - current * every > 30 * 60000L) return null
            if (plan.stillMinutes > 0 && stamp - moved < plan.stillMinutes * 60000L) return null
            round = current
            played = 0
            over = false
        } else {
            if (plan.stillMinutes > 0 && moved > lastCue) over = true
            if (over || sinceCue < gap) return null
        }
        val cue = played++
        lastCue = stamp
        if (played >= plan.count) over = true
        return cue
    }
}

internal const val cueRate = 22050

/** One soft cue. It fades in and out, so it never starts with a click. */
internal fun cueSound(name: String): ShortArray {
    val seconds = if (name == "Bell") 2.4 else if (name == "Hum") 2.0 else 1.6
    val notes = when (name) {
        "Chime" -> listOf(0.0 to 659.26, .45 to 987.77)
        "Bell" -> listOf(0.0 to 440.0)
        "Rising" -> listOf(0.0 to 523.25, .3 to 659.26, .6 to 783.99)
        else -> listOf(0.0 to 196.0)
    }
    val length = (cueRate * seconds).toInt()
    return ShortArray(length) { i ->
        val now = i.toDouble() / cueRate
        var sum = 0.0
        for ((begin, frequency) in notes) {
            val t = now - begin
            if (t < 0) continue
            val phase = 2 * PI * frequency * t
            val shape = if (name == "Hum") sin(PI * t / seconds) else min(1.0, t * 60) * exp(-3.2 * t)
            sum += (sin(phase) + .25 * sin(2 * phase)) * shape
        }
        (sum / notes.size.coerceAtMost(2) * 20000 * min(1.0, (seconds - now) * 8)).toInt().toShort()
    }
}
