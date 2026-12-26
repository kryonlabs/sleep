package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class HueTest {
    @Test fun privateAddressesOnly() {
        listOf("10.0.0.1", "192.168.2.1", "172.16.0.1", "172.31.255.254").forEach { assertTrue(it, hueLocal(it)) }
        listOf("", "127.0.0.1", "172.32.0.1", "192.168.0.256", "192.168.1.1@host", "10.0.01.2", "10.2.3", "8.8.8.8").forEach { assertFalse(it, hueLocal(it)) }
    }
    @Test fun transitionUsesDeciseconds() {
        assertEquals(12000, hueTransition(20 * 60000L))
        assertEquals(0, hueTransition(-1))
        assertEquals(65534, hueTransition(Long.MAX_VALUE))
    }
    @Test fun brightnessStaysWithinBridgeRange() {
        assertEquals(127, hueBrightness(50))
        assertEquals(254, hueBrightness(110))
        assertTrue(hueBrightness(0) > 0)
    }
    @Test fun sunriseStartsDimAndRampsButRingingNeverDims() {
        assertEquals(listOf(
            """{"on":true,"bri":1,"transitiontime":0}""",
            """{"on":true,"bri":203,"transitiontime":9000}"""
        ), hueCommands(203, 900000))
        assertEquals(listOf("""{"on":true,"bri":203,"transitiontime":0}"""), hueCommands(203, 0))
    }
    @Test(expected = IllegalArgumentException::class) fun authenticatedCallsRequirePin() {
        HueBridge("10.0.0.2", user = "test")
    }
}
