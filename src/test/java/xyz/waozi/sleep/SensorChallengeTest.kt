package xyz.waozi.sleep

import org.junit.Assert.assertEquals
import org.junit.Test

class SensorChallengeTest {
    @Test fun sustainedAccelerationAndRapidSamplesCannotCountAsMultipleShakes() {
        val shakes = ShakeCounter()
        repeat(50) { shakes.sample(it * 20L, 9.8f) }
        assertEquals(0, shakes.count)
        repeat(50) { shakes.sample(1000 + it * 20L, 22f) }
        assertEquals(1, shakes.count)
        repeat(9) {
            val time = 2000L + it * 500
            shakes.sample(time, 10f)
            shakes.sample(time + 50, 21f)
            shakes.sample(time + 100, 10f)
            shakes.sample(time + 150, 19f)
        }
        assertEquals(10, shakes.count)
    }
}
