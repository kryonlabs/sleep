package xyz.waozi.sleep

import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SonarSignalTest {
    private val random = Random(16)
    private val silence = SonarSignal.measure(ShortArray(sonarFrame))
    private val background = List(25) { silence }

    private fun echo(phase: Double = 0.0, reflection: Double = 0.0, frequency: Int = sonarFrequency,
                     noise: Int = 3, amplitude: Int = 240): Echo {
        val samples = ShortArray(sonarFrame) {
            val angle = 2 * PI * frequency * it / sonarRate + phase
            val signal = amplitude * (sin(angle) + .15 * sin(angle + reflection))
            (signal + random.nextInt(-noise, noise + 1)).roundToInt().toShort()
        }
        return SonarSignal.measure(samples)
    }

    @Test fun probeIsQuietAndLoopsExactlyAtCarrier() {
        val samples = SonarSignal.probe()
        assertTrue(samples.maxOf { abs(it.toInt()) } <= 480)
        for (frame in samples.toList().chunked(sonarFrame)) {
            val measurement = SonarSignal.measure(frame.toShortArray())
            assertEquals(480.0, measurement.magnitude, .5)
            assertTrue(measurement.guard < .1)
        }
    }

    @Test fun rejectsMissingBlockedAndAmbientCarriers() {
        for (signal in listOf(silence, echo(frequency = 18000), echo(amplitude = 2))) {
            assertThrows(SonarFailure::class.java) { SonarCalibration(background, List(sonarBaseline) { signal }) }
        }
        assertThrows(SonarFailure::class.java) {
            SonarCalibration(List(25) { echo() }, List(sonarBaseline) { echo() })
        }
    }

    @Test fun adjacentInterferenceAndUnstableCalibrationFail() {
        val guard = echo(frequency = sonarFrequency + 250)
        assertTrue(guard.guard > 200)
        assertThrows(SonarFailure::class.java) {
            SonarCalibration(background, List(sonarBaseline) { echo().copy(guard = guard.guard) })
        }
        assertThrows(SonarFailure::class.java) {
            SonarCalibration(background, List(sonarBaseline) { echo(phase = (it % 2).toDouble()) })
        }
    }

    @Test fun steadyClockDriftIsRemovedButMovingReflectionRegisters() {
        val calibration = SonarCalibration(background, List(sonarBaseline) { echo(it * .035) })
        for (i in sonarBaseline until 200) assertEquals(0f, calibration.movement(echo(i * .035))!!, .01f)
        val peak = calibration.movement(echo(200 * .035, reflection = PI / 2))!!
        assertTrue(peak in 2f..(25f / 6))
        assertEquals(0f, calibration.movement(echo(201 * .035, reflection = PI / 2))!!, .01f)
    }

    @Test fun dropoutIsNeverMotionAndPersistentLossFails() {
        val calibration = SonarCalibration(background, List(sonarBaseline) { echo() })
        assertNull(calibration.movement(silence))
        assertNull(calibration.movement(echo(phase = PI)))
        repeat(49) { assertNull(calibration.movement(silence)) }
        assertThrows(SonarFailure::class.java) { calibration.movement(silence) }
    }
}
