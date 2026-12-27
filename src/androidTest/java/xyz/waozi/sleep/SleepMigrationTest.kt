package xyz.waozi.sleep

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val start = 1_725_678_901_234L
    private val end = start + 28_800_123L
    private val dream = Dream(end, "Luna's café 🌙")

    private fun schema(version: Int): JSONObject {
        val path = "${SleepDb::class.java.name}/$version.json"
        val text = instrumentation.context.assets.open(path).bufferedReader().use { it.readText() }
        return JSONObject(text).getJSONObject("database").also {
            assertEquals(version, it.getInt("version"))
        }
    }

    private fun seed(db: SQLiteDatabase, version: Int) {
        val export = schema(version)
        val entities = export.getJSONArray("entities")
        for (i in 0 until entities.length()) {
            val entity = entities.getJSONObject(i)
            val table = entity.getString("tableName")
            db.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices")
            if (indices != null) for (j in 0 until indices.length()) {
                db.execSQL(indices.getJSONObject(j).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
        val setup = export.getJSONArray("setupQueries")
        for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
        db.version = version

        db.execSQL("INSERT INTO Night (`start`, `end`, movement, note) VALUES (?, ?, '3,7', 'Siesta')",
            arrayOf(start, end))
        db.execSQL("""INSERT INTO Wake (id, minute, days, enabled, snooze, label, smart, skipUntil)
            VALUES (41, 397, 85, 0, ?, 'Dawn', 1, ?)""", arrayOf(end + 1, end + 2))
        if (version >= 2) {
            db.execSQL("UPDATE Night SET rating=4, tags='walk,tea'")
            db.execSQL("""UPDATE Wake SET snoozeMinutes=7, snoozeLimit=5, snoozeCount=2,
                windowMinutes=15, vibrate=0, fadeSeconds=30, challenge=1, tone='bell'""")
        }
        if (version >= 3) db.execSQL("UPDATE Wake SET puzzle='Shake'")
        if (version >= 4) db.execSQL("UPDATE Wake SET checkMinutes=3, checkAt=?", arrayOf(end + 3))
        if (version >= 5) db.execSQL("UPDATE Night SET sonar=1")
        if (version >= 6) db.execSQL("UPDATE Wake SET fixedAt=?", arrayOf(end + 4))
        if (version >= 7) db.execSQL("INSERT INTO Dream VALUES (?, ?)", arrayOf<Any>(dream.stamp, dream.text))
        if (version >= 8) db.execSQL("UPDATE Night SET importedStages='0:2,60:3'")
        if (version >= 9) db.execSQL("UPDATE Night SET importedHeart='0:63,60:59'")
        if (version >= 10) db.execSQL("UPDATE Wake SET halveSnooze=1, snoozeBudgetMinutes=25")
    }

    private suspend fun verify(store: Store, version: Int, reopened: Boolean) {
        val night = Night(start, end, "3,7", "Siesta",
            rating = if (version >= 2) 4 else 0,
            tags = if (version >= 2) "walk,tea" else "",
            sonar = version >= 5,
            importedStages = if (version >= 8) "0:2,60:3" else "",
            importedHeart = if (version >= 9) "0:63,60:59" else "")
        val alarm = Wake(41, 397, 85, false, end + 1, "Dawn", true, end + 2,
            snoozeMinutes = if (version >= 2) 7 else 10,
            snoozeLimit = if (version >= 2) 5 else -1,
            snoozeCount = if (version >= 2) 2 else 0,
            windowMinutes = if (version >= 2) 15 else 20,
            vibrate = version < 2,
            fadeSeconds = if (version >= 2) 30 else 0,
            challenge = version >= 2,
            tone = if (version >= 2) "bell" else "",
            puzzle = if (version >= 3) "Shake" else "Math",
            checkMinutes = if (version >= 4) 3 else 0,
            checkAt = if (version >= 4) end + 3 else 0L,
            fixedAt = if (version >= 6) end + 4 else 0L,
            halveSnooze = version >= 10,
            snoozeBudgetMinutes = if (version >= 10) 25 else 0)
        val newNight = Night(end + 5, note = "Recording")
        val newDream = Dream(end + 6, "Sunrise")
        val label = "from v$version, reopened=$reopened"
        assertEquals(label, if (reopened) listOf(newNight, night) else listOf(night), store.nights().first())
        assertEquals(label, listOf(alarm), store.alarms().first())
        val dreams = buildList {
            if (reopened) add(newDream)
            if (version >= 7) add(dream)
        }
        assertEquals(label, dreams, store.dreams().first())
        if (!reopened) coroutineScope {
            val saveNight = async { store.save(newNight) }
            store.save(newDream)
            saveNight.await()
        }
    }

    @Test fun interruptedUpgradeRollsBackAndCanRetry() = runBlocking {
        val name = "sleep-migration-interrupted.db"
        context.deleteDatabase(name)
        try {
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                seed(db, 1)
                // Fail after Room has applied the DDL but before it commits the new identity.
                db.execSQL("""CREATE TRIGGER interrupt_upgrade BEFORE INSERT ON room_master_table
                    BEGIN SELECT RAISE(ABORT, 'interrupt upgrade'); END""")
            }
            val first = Room.databaseBuilder(context, SleepDb::class.java, name).build()
            try {
                val error = runCatching { first.store().records() }.exceptionOrNull()
                assertTrue(error.toString(), generateSequence(error) { it.cause }.any {
                    it.message?.contains("interrupt upgrade") == true
                })
            } finally {
                first.close()
            }
            context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { db ->
                assertEquals(1, db.version)
                db.rawQuery("SELECT * FROM Night", null).use {
                    assertEquals(listOf("start", "end", "movement", "note"), it.columnNames.toList())
                }
                db.execSQL("DROP TRIGGER interrupt_upgrade")
            }
            val retry = Room.databaseBuilder(context, SleepDb::class.java, name).build()
            try {
                verify(retry.store(), 1, reopened = false)
            } finally {
                retry.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun populatedExportsUpgradeAndReopen() = runBlocking {
        val identity = schema(10).getString("identityHash")
        for (version in 1..10) {
            val name = "sleep-migration-$version.db"
            context.deleteDatabase(name)
            try {
                context.openOrCreateDatabase(name, Context.MODE_PRIVATE, null).use { seed(it, version) }
                repeat(2) { pass ->
                    val room = Room.databaseBuilder(context, SleepDb::class.java, name).build()
                    try {
                        verify(room.store(), version, reopened = pass == 1)
                        val db = room.openHelper.readableDatabase
                        assertEquals(10, db.version)
                        db.query("SELECT identity_hash FROM room_master_table WHERE id=42").use {
                            assertTrue(it.moveToFirst())
                            assertEquals(identity, it.getString(0))
                        }
                    } finally {
                        room.close()
                    }
                }
            } finally {
                context.deleteDatabase(name)
            }
        }
    }
}
