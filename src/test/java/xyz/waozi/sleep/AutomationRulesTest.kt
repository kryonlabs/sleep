package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

/** Pure policy and serialization tests. Never instantiate a network or Android transport. */
class AutomationRulesTest {
    private val webhook = AutomationChannel.WEBHOOK
    private val broadcast = AutomationChannel.BROADCAST
    private val url = "https://example.org:8443/sleep?token=a%2Fb"
    private val target = "org.example.receiver_2"
    private val start = AutomationEvent.SLEEP_TRACKING_STARTED
    private val stop = AutomationEvent.SLEEP_TRACKING_STOPPED

    @Test fun onlyValidHttpsEndpoints() {
        assertTrue(webhook.accepts(url))
        assertTrue(webhook.accepts("https://[::1]/events"))
        for (invalid in listOf("", "http://example.org", "https:example.org", "https:///x",
            "https://name:secret@example.org", "https://example.org#private", "https://example.org:0",
            "https://example.org:65536", "https://example.org:", "https://bad host", "https://example.org\nheader",
            "https://example.org\\@elsewhere.org", "file:///data", "content://xyz")) {
            assertFalse(invalid, webhook.accepts(invalid))
        }
    }

    @Test fun broadcastRequiresExactlyOnePackage() {
        assertTrue(broadcast.accepts(target))
        for (invalid in listOf("", "*", "org.*", "org.example/.Activity", "app", "org..example", "org.2bad",
            "org.example ", "org.example,org.second", url)) assertFalse(invalid, broadcast.accepts(invalid))
    }

    @Test fun allEventsAreOffUntilBothSelectionsAreExplicit() {
        for (channel in AutomationChannel.entries) {
            val blank = AutomationRule(channel)
            val saved = blank.replaceTarget(if (channel == webhook) url else target)
            for (event in AutomationEvent.entries) {
                assertFalse(blank.allows(event))
                assertFalse(saved.allows(event))
                val selected = saved.select(event, true)
                assertFalse(selected.allows(event))
                val active = selected.copy(enabled = true)
                assertEquals(listOf(event), AutomationEvent.entries.filter(active::allows))
                assertFalse(active.select(event, false).enabled)
            }
        }
    }

    @Test fun replacingForgettingAndInvalidTargetsCannotInheritConsent() {
        val active = AutomationRule(webhook, url, setOf(start, stop), true)
        assertTrue(active.replaceTarget(url).allows(start))
        assertFalse(active.replaceTarget("https://example.org/other").allows(start))
        assertTrue(active.replaceTarget("https://example.org/other").events.isEmpty())
        assertEquals(AutomationRule(webhook), active.replaceTarget(""))
        assertFalse(active.copy(target = "http://example.org").allows(stop))
        assertFalse(active.copy(channel = broadcast).allows(start))
        assertFalse(active.select(start, false).allows(start))
        assertTrue(active.select(start, false).allows(stop))
    }

    @Test fun onlyEventNameAndEpochAreSerialized() {
        assertEquals("{\"event\":\"TEST\",\"timestamp\":9876543210000}", AutomationMessage(null, 9876543210000L).json())
        assertEquals("{\"event\":\"SLEEP_TRACKING_STARTED\",\"timestamp\":1}", AutomationMessage(start, 1).json())
        assertTrue(AutomationEvent.entries.none { it.name == "TEST" })
    }
}
