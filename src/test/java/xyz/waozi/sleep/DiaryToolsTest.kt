package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class DiaryToolsTest {
    @Test fun tagsAndSearch() {
        val tags = normalizeTags("#Coffee,   coffee #Travel")
        assertEquals(setOf("#coffee", "#travel"), tags)
        val entry = Night(1000, 2000, note = "Early flight", tags = tags.joinToString(" "))
        assertTrue(entry.matches("#travel FLIGHT"))
        assertFalse(entry.matches("flight #stress"))
    }
}
