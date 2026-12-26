package xyz.waozi.sleep

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.*
import java.time.*
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

val Context.settings by preferencesDataStore("preferences")
val goalKey = intPreferencesKey("minutes")
val timeFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

fun clock(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalTime()

fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()

fun duration(minutes: Long) = "${minutes / 60}h ${minutes % 60}m"

fun now() = System.currentTimeMillis()

@Entity
data class Night(
    @PrimaryKey val start: Long,
    val end: Long = 0,
    val movement: String = "",
    val note: String = "",
) {
    fun minutes(until: Long = now()) =
        ((end.takeIf { it > 0 } ?: until) - start).coerceAtLeast(0) / 60000
}

@Entity
data class Wake(
    @PrimaryKey val id: Int,
    val minute: Int,
    val days: Int = 0,
    val enabled: Boolean = true,
    val snooze: Long = 0,
    val label: String = "Wake up",
    val smart: Boolean = false,
    val skipUntil: Long = 0,
) {
    val time
        get() = LocalTime.of(minute / 60, minute % 60)

    fun includes(day: Int) = days and (1 shl day) != 0

    // A snooze may expire before the original smart wake time, even on the previous day.
    fun consumed(due: Long, fired: Long) =
        copy(enabled = days != 0, snooze = 0, skipUntil = maxOf(skipUntil, due, fired))

    fun accepts(due: Long, stamp: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!enabled || due <= 0 || due > stamp) return false
        if (snooze != 0L) return snooze == due
        return next(due - 1, zone) == due
    }

    fun snoozed(occurrence: Long, stamp: Long): Wake? {
        if (occurrence != skipUntil || snooze != 0L) return null
        return copy(enabled = true, snooze = stamp + 600000)
    }

    fun next(after: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (snooze > after) return snooze
        val today = Instant.ofEpochMilli(maxOf(after, skipUntil)).atZone(zone).toLocalDate()
        for (i in 0L..7L) {
            val date = today.plusDays(i)
            if (days != 0 && !includes(date.dayOfWeek.value - 1)) continue
            val stamp = date.atTime(time).atZone(zone).toInstant().toEpochMilli()
            if (stamp > maxOf(after, skipUntil)) return stamp
        }
        error("Invalid repeat days")
    }
}

@Dao
interface Store {
    @Query("SELECT * FROM Night ORDER BY start DESC") fun nights(): Flow<List<Night>>

    @Query("SELECT * FROM Night WHERE end=0 LIMIT 1") suspend fun active(): Night?

    @Upsert suspend fun save(night: Night)

    @Query("UPDATE Night SET note=:text WHERE start=:start")
    suspend fun note(start: Long, text: String)

    @Query("DELETE FROM Night WHERE start=:start AND end>0") suspend fun remove(start: Long)

    @Query("SELECT * FROM Wake ORDER BY minute") fun alarms(): Flow<List<Wake>>

    @Query("SELECT * FROM Wake WHERE id=:id") suspend fun alarm(id: Int): Wake?

    @Query("SELECT * FROM Wake WHERE enabled=1") suspend fun enabled(): List<Wake>

    @Upsert suspend fun save(alarm: Wake)

    @Delete suspend fun remove(alarm: Wake)
}

@Database(entities = [Night::class, Wake::class], version = 1)
abstract class SleepDb : RoomDatabase() {
    abstract fun store(): Store
}

class SleepApp : Application() {
    val store by lazy {
        Room.databaseBuilder(this, SleepDb::class.java, "sleep.db").build().store()
    }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

val Context.app
    get() = applicationContext as SleepApp
