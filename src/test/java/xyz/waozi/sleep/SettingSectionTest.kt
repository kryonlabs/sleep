package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class SettingSectionTest {
    @Test fun searchAcrossHeadingsAndKeywords() {
        assertTrue(SettingSection.entries.all { it.matches("  ") })
        assertEquals(listOf(SettingSection.HUE), SettingSection.entries.filter { it.matches("light HUE") })
        for (query in listOf("diary restore", "Sleep log backup", "sleep log backups")) {
            assertEquals(query, setOf(SettingSection.FILES, SettingSection.BACKUPS),
                SettingSection.entries.filter { it.matches(query) }.toSet())
        }
        assertFalse(SettingSection.AUTO.matches("automatic lights"))
    }
    @Test fun mixesAreDistinctAndAudible() {
        assertEquals(3, soundPresets.map { it.second }.distinct().size)
        assertTrue(soundPresets.all { (_, mix) -> mix.audible && listOf(mix.rain, mix.surf, mix.wind).all { it in 0f..1f } })
    }
}
