package xyz.waozi.sleep

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CloudBackupRestoreTest {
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
