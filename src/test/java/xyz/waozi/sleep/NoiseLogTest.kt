package xyz.waozi.sleep

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class NoiseLogTest {
    @get:Rule val folder = TemporaryFolder()
    private val quiet = ShortArray(frameSamples)
    private val loud = ShortArray(frameSamples) { -16384 }

    @Test fun silenceAndPartialMinute() {
        NoiseLog(folder.root, -35).use { log -> repeat(601) { log.add(it * 100L, quiet) } }
        assertTrue(folder.root.clips().isEmpty())
        assertEquals(listOf(SoundLevel(0, -96), SoundLevel(60000, -96)), folder.root.levels())
    }

    @Test fun timestampTailAndFinalClip() {
        NoiseLog(folder.root, -35).use { log ->
            log.add(1000, quiet)
            log.add(1100, loud)
            repeat(20) { log.add(1200L + it * 100, quiet) }
            log.add(3200, loud)
        }
        val clips = folder.root.clips()
        assertEquals(listOf("1100.wav", "3200.wav"), clips.map { it.name })
        assertEquals(listOf(SoundLevel(1100, -6)), folder.root.levels())
        val wav = ByteBuffer.wrap(clips.first().readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(21 * frameSamples * 2, wav.getInt(40))
        assertEquals(wav.capacity() - 8, wav.getInt(4))
        assertEquals(-16384, wav.getShort(44).toInt())
        assertEquals(44L + frameSamples * 2, clips.last().length())
    }

    @Test fun continuousNoiseIsBounded() {
        NoiseLog(folder.root, -35).use { log -> repeat(310) { log.add(it * 100L, loud) } }
        assertEquals(44L + 15 * sampleRate * 2, folder.root.clips().single().length())
    }

    @Test fun interruptedPeakDoesNotConsumeNextRecording() {
        val levels = folder.root.resolve("levels")
        levels.writeText("1000,-40\n2000,-3")
        NoiseLog(folder.root, -35).use { it.add(3000, quiet) }
        assertEquals(listOf(SoundLevel(1000, -40), SoundLevel(3000, -96)), folder.root.levels())
        levels.writeText("4000,")
        NoiseLog(folder.root, -35).use { it.add(5000, quiet) }
        assertEquals(listOf(SoundLevel(5000, -96)), folder.root.levels())
    }

    @Test fun eightHoursKeepEveryPeakAfterClipLimitAndRestart() {
        val start = 1700000000000L
        repeat(2) { half ->
            NoiseLog(folder.root, -35).use { log ->
                repeat(240) { minute ->
                    val at = start + (half * 240 + minute) * 60000L
                    log.add(at, loud)
                    for (i in 1 until 600) log.add(at + i * 100L, quiet)
                }
            }
        }
        assertEquals(List(480) { SoundLevel(start + it * 60000L, -6) }, folder.root.levels())
        assertEquals(List(clipLimit) { "${start + it * 60000L}.wav" }, folder.root.clips().map { it.name })
    }
}
