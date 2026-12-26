package xyz.waozi.sleep

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WearableDiaryTest {
    @Test fun repeatImportKeepsManualEntries() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = Room.inMemoryDatabaseBuilder(context, SleepDb::class.java).build()
        try {
            val store = db.store()
            val manual = Night(100, 200, note = "preserve")
            store.save(manual)
            val csv = "sid,start,stop,rating,comment,wakes\n1,90,150,2,,0\n2,300,400,4,quiet,1"
            val rows = readPleesCsv(csv.byteInputStream())
            assertEquals(1, store.importNights(rows))
            assertEquals(0, store.importNights(rows))
            assertEquals(listOf(Night(300, 400, rating = 4, note = "quiet\nWake-ups: 1"), manual), store.records())
        } finally {
            db.close()
        }
    }

    @Test fun bluetoothMeasurementSurvivesDiaryEncoding() {
        val packet = byteArrayOf(31, 4, 1, 52, 18, 0, 4, -64, 3, 64, 4)
        val reading = requireNotNull(heartMeasurement(packet))
        val night = heartNight(sequenceOf(reading.row(1000, true)), 2000)
        assertEquals(260, night.points.single().bpm)
        assertEquals(98.8211769, requireNotNull(night.rmssdMs), 0.0001)
    }
}
