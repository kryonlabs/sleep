package xyz.waozi.sleep

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudBackupRestoreTest {
    @Test fun trackedMinutesSurviveUtf8ExportAndRestore() {
        var movement = ""
        for (level in 0..25) movement += 'A' + level
        val night = Night(1700000000123L, 1700001560123L, movement, "L’été\n🌙", 5, "#quiet")
        val output = ByteArrayOutputStream()
        writeDiary(output, listOf(night, Night(1700002000000L)))
        val expected = "Sleep diary 1\n" +
            """{"entries":1,"start":1700000000123,"end":1700001560123,"movement":"ABCDEFGHIJKLMNOPQRSTUVWXYZ","sonar":false,"note":"L’été\n🌙","rating":5,"tags":"#quiet"}""" + "\n"
        assertEquals(expected, output.toString("UTF-8"))
        assertEquals(listOf(night), readSleepBackup("renamed.sleep", output.toByteArray().inputStream()))
        assertThrows(IllegalArgumentException::class.java) {
            readSleepBackup("renamed.sleep", expected.replace("AB", "A0A1").byteInputStream())
        }
    }

    @Test fun restoreValidatesRenamedExportsAndLegacySnapshotsBeforeImport() {
        val rows = listOf(Night(100, 200), Night(300, 400))
        val output = ByteArrayOutputStream()
        writeDiary(output, rows)
        val lines = output.toString("UTF-8").trimEnd().lines()
        val renamed = "renamed.sleep"
        assertEquals(rows, readSleepBackup(renamed, output.toByteArray().inputStream()))
        for (line in lines.drop(1)) {
            assertThrows(IllegalArgumentException::class.java) {
                readSleepBackup(renamed, "Sleep diary 1\n$line\n".byteInputStream())
            }
        }
        val oldRow = org.json.JSONObject(lines[1]).apply { remove("entries") }
        val legacy = "Sleep diary 1\n$oldRow\n"
        for (count in listOf(0, -1, 1, 2.5, "2")) {
            val altered = org.json.JSONObject(lines[2]).put("entries", count)
            assertThrows(IllegalArgumentException::class.java) {
                readSleepBackup(renamed, "Sleep diary 1\n${lines[1]}\n$altered\n".byteInputStream())
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            readSleepBackup(renamed, "$legacy${lines[2]}\n".byteInputStream())
        }
        assertEquals(rows.take(1), readSleepBackup(renamed, legacy.byteInputStream()))
        assertThrows(IllegalArgumentException::class.java) {
            readSleepBackup(snapshotName(1, 2), legacy.byteInputStream())
        }
        assertThrows(IllegalArgumentException::class.java) {
            readSleepBackup(renamed, "Sleep diary 1\n".byteInputStream())
        }
    }

    @Test fun verifyExportIgnoresOnlyPrivateHealthFieldsAndActiveNights() {
        val night = Night(100, 200, "AZ", "Rain 🌧", 4, "#travel", true,
            importedStages = "100,150,4", importedHeart = "10,75")
        val entries = listOf(night, Night(300))
        val output = ByteArrayOutputStream()
        writeDiary(output, entries)
        val text = output.toString("UTF-8")
        assertFalse(text.contains(night.importedHeart))
        assertFalse(text.contains(night.importedStages))
        assertEquals(1, verifyDiary(text.byteInputStream(), entries))
        assertThrows(IllegalStateException::class.java) {
            verifyDiary(text.replace("Rain", "Sun").byteInputStream(), entries)
        }
        assertThrows(IllegalStateException::class.java) {
            verifyDiary("Sleep diary 1\n".byteInputStream(), entries)
        }
    }

    @Test fun versionedDiaryRoundTripPreservesPrivateFieldsAndSkipsExistingNights() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext,
            SleepDb::class.java).build()
        try {
            val existing = Night(100, 200, note = "Keep this")
            val saved = Night(300, 400, "BA", "Moon\n🌙", 4, "#quiet", sonar = true)
            val store = db.store()
            store.save(existing)
            val bytes = ByteArrayOutputStream()
            writeDiary(bytes, listOf(saved, Night(110, 210), Night(500)))
            val restored = readDiary(bytes.toByteArray().inputStream())
            validateSnapshot(snapshotName(now(), 2), restored)
            assertEquals(1, store.importNights(restored))
            assertEquals(0, store.importNights(restored))
            assertEquals(listOf(saved, existing), store.records())
        } finally {
            db.close()
        }
    }
}
