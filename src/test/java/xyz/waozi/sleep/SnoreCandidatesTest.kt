package xyz.waozi.sleep

import java.io.IOException
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SnoreCandidatesTest {
    @get:Rule val folder = TemporaryFolder()
    private val start = 1700000000123L
    private val silent = ShortArray(frameSamples)
    private val random = Random(47)
    private fun tone(hz: Int, textured: Boolean = false) = ShortArray(frameSamples) { i ->
        val angle = i * 2 * PI * hz / sampleRate
        val detail = if (textured) 3800 * sin(angle * 2) + 2600 * sin(angle * 3) + random.nextInt(-1200, 1201) else 0.0
        (8000 * sin(angle) + detail).toInt().toShort()
    }

    private fun clip(vararg segments: Pair<Int, ShortArray>): java.io.File {
        var at = start
        NoiseLog(folder.root, -35).use { log ->
            for ((count, samples) in segments) repeat(count) {
                log.add(at, samples)
                at += 100
            }
        }
        return folder.root.clips().single()
    }

    @Test fun findsMultipleTexturedBurstsInRecordedWavWithOffsets() {
        val file = clip(2 to tone(1500), 6 to tone(100, true), 8 to silent,
            3 to tone(130, true), 1 to silent, 4 to tone(130, true), 20 to silent)
        assertEquals(listOf(SnoreCandidate(start + 200, 600), SnoreCandidate(start + 1600, 800)), file.snoreCandidates())
    }

    @Test fun ignoresClicksTonesAndSustainedDrones() {
        val file = clip(1 to tone(120, true), 4 to silent, 8 to tone(100), 4 to silent,
            30 to tone(110, true), 20 to silent)
        assertTrue(file.snoreCandidates().isEmpty())
    }

    @Test fun ignoresBroadbandNoiseDcAndHighFrequencySounds() {
        val noise = ShortArray(frameSamples) { random.nextInt(-8000, 8000).toShort() }
        val file = clip(8 to noise, 3 to silent, 7 to ShortArray(frameSamples) { 5000 },
            3 to silent, 6 to tone(2500, true), 20 to silent)
        assertTrue(file.snoreCandidates().isEmpty())
    }

    @Test fun incompleteBurstAtStopDoesNotInventAnEnd() {
        val file = clip(8 to tone(115, true))
        assertTrue(file.snoreCandidates().isEmpty())
    }

    @Test fun analysisCreatesNoSidecarAndFollowsClipDeletion() {
        val file = clip(10 to tone(110, true), 20 to silent)
        assertEquals(1, file.snoreCandidates().size)
        assertEquals(listOf(file), folder.root.clips())
        assertTrue(file.delete())
        assertEquals(listOf("levels"), folder.root.list().orEmpty().toList())
        assertThrows(IOException::class.java) { file.snoreCandidates() }
    }

    @Test fun rejectsDamagedClipsInsteadOfReportingNoMatches() {
        val file = clip(5 to tone(100, true), 20 to silent)
        java.io.RandomAccessFile(file, "rw").use { it.setLength(it.length() - 2) }
        assertThrows(IOException::class.java) { file.snoreCandidates() }
    }
}
