package xyz.waozi.sleep

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class NatureMixTest {
    @Test fun eachSoundProducesDistinctContinuousAudio() {
        val silent = NatureMix(0f, 0f, 0f)
        val sounds = listOf(silent.copy(rain = 1f), silent.copy(surf = 1f), silent.copy(wind = 1f))
        val outputs = sounds.map { mix ->
            val synth = NatureSynth(Random(42))
            val out = ShortArray(2048)
            synth.render(out, mix, 1f)
            assertTrue(out.any { it > 100 })
            val next = ShortArray(out.size)
            synth.render(next, mix, 1f)
            assertFalse(out.contentEquals(next))
            out.toList()
        }
        assertEquals(3, outputs.distinct().size)
        val muted = ShortArray(1024)
        NatureSynth().render(muted, silent, 1f)
        assertTrue(muted.all { it.toInt() == 0 })
    }

    @Test fun fadeIsLimitedToTimerTail() {
        assertEquals(1f, fadeGain(60000, 30))
        assertEquals(.5f, fadeGain(15000, 30))
        assertEquals(0f, fadeGain(-1, 30))
    }

    @Test fun fourInSixOut() {
        assertEquals(Breath(true, 4, 0f), breathAt(0))
        assertEquals(Breath(false, 6, 1f), breathAt(4000))
        assertEquals(Breath(false, 3, .5f), breathAt(7000))
        assertEquals(breathAt(0), breathAt(10000))
    }
}
