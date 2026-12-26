package xyz.waozi.sleep

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AutoSleepStoreTest {
    @Test fun repeatedDetectionsRespectManualAndActiveSessions() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, SleepDb::class.java).build()
        try {
            val store = db.store()
            val manual = Night(100, 200, note = "preserve")
            val active = Night(300)
            store.save(manual)
            store.save(active)
            suspend fun detect(start: Long, end: Long) = store.importNights(
                listOf(requireNotNull(detectedNight(start, end, true, 1, 500)))
            )
            assertEquals(0, detect(90, 110))
            assertEquals(0, detect(250, 310))
            assertEquals(1, detect(200, 300))
            assertEquals(0, detect(200, 300))
            assertEquals(listOf(active, Night(200, 300, tags = "#automatic"), manual), store.records())
        } finally {
            db.close()
        }
    }
}
