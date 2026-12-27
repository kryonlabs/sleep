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
    @ColumnInfo(defaultValue = "0") val rating: Int = 0,
    @ColumnInfo(defaultValue = "''") val tags: String = "",
    @ColumnInfo(defaultValue = "0") val sonar: Boolean = false,
    @ColumnInfo(defaultValue = "''") val importedStages: String = "",
    @ColumnInfo(defaultValue = "''") val importedHeart: String = "",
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
    @ColumnInfo(defaultValue = "10") val snoozeMinutes: Int = 10,
    @ColumnInfo(defaultValue = "-1") val snoozeLimit: Int = -1,
    @ColumnInfo(defaultValue = "0") val snoozeCount: Int = 0,
    @ColumnInfo(defaultValue = "20") val windowMinutes: Int = 20,
    @ColumnInfo(defaultValue = "1") val vibrate: Boolean = true,
    @ColumnInfo(defaultValue = "0") val fadeSeconds: Int = 0,
    @ColumnInfo(defaultValue = "0") val challenge: Boolean = false,
    @ColumnInfo(defaultValue = "''") val tone: String = "",
    @ColumnInfo(defaultValue = "'Math'") val puzzle: String = "Math",
    @ColumnInfo(defaultValue = "0") val checkMinutes: Int = 0,
    @ColumnInfo(defaultValue = "0") val checkAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val fixedAt: Long = 0,
    @ColumnInfo(defaultValue = "0") val halveSnooze: Boolean = false,
    @ColumnInfo(defaultValue = "0") val snoozeBudgetMinutes: Int = 0,
) : java.io.Serializable {
    fun afterDismiss(occurrence: Long, stamp: Long): Wake? {
        if (checkMinutes <= 0 || occurrence <= 0 || skipUntil != occurrence || snooze != 0L || checkAt != 0L) return null
        return copy(checkAt = stamp + checkMinutes * 60000L)
    }

    // Only scheduled snooze minutes consume the budget, never time spent ringing.
    val nextSnoozeMinutes: Int get() {
        if (snoozeLimit >= 0 && snoozeCount >= snoozeLimit) return 0
        var minutes = snoozeMinutes
        var count = snoozeCount
        var remaining = snoozeBudgetMinutes
        while (halveSnooze && count > 0 && minutes > 1) {
            if (snoozeBudgetMinutes > 0) remaining -= minutes
            minutes /= 2
            count--
        }
        if (snoozeBudgetMinutes <= 0) return minutes
        // Once the interval stops shrinking, each remaining snooze costs the same.
        return (remaining - count.toLong() * minutes).coerceIn(0L, minutes.toLong()).toInt()
    }

    val canSnooze get() = nextSnoozeMinutes > 0

    val time
        get() = if (fixedAt > 0) clock(fixedAt) else LocalTime.of(minute / 60, minute % 60)

    fun includes(day: Int) = days and (1 shl day) != 0

    // A snooze may expire before the original smart wake time, even on the previous day.
    fun consumed(due: Long, fired: Long) =
        copy(enabled = days != 0, snooze = 0, checkAt = 0, skipUntil = maxOf(skipUntil, due, fired),
            snoozeCount = if (snooze == 0L) 0 else snoozeCount)

    fun accepts(due: Long, stamp: Long, zone: ZoneId = ZoneId.systemDefault()): Boolean {
        if (!enabled || due <= 0 || due > stamp) return false
        if (snooze != 0L) return snooze == due
        return next(due - 1, zone) == due
    }

    fun snoozed(occurrence: Long, stamp: Long): Wake? {
        if (!canSnooze || occurrence != skipUntil || snooze != 0L) return null
        return copy(enabled = true, snooze = stamp + nextSnoozeMinutes * 60000L, snoozeCount = snoozeCount + 1)
    }

    fun next(after: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        if (snooze > after) return snooze
        if (fixedAt != 0L) return fixedAt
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
    @Query("SELECT * FROM Dream ORDER BY stamp DESC") fun dreams(): Flow<List<Dream>>
    @Upsert suspend fun save(dream: Dream)
    @Delete suspend fun remove(dream: Dream)

    @Query("SELECT * FROM Night ORDER BY start DESC") fun nights(): Flow<List<Night>>

    @Query("SELECT * FROM Night ORDER BY start DESC LIMIT 1") suspend fun latest(): Night?

    @Query("SELECT * FROM Night WHERE end=0 LIMIT 1") suspend fun active(): Night?

    @Upsert suspend fun save(night: Night)

    @Query("UPDATE Night SET note=:text WHERE start=:start")
    suspend fun note(start: Long, text: String)

    @Query("UPDATE Night SET rating=:rating, tags=:tags WHERE start=:start AND end>0")
    suspend fun review(start: Long, rating: Int, tags: String)

    @Query("SELECT * FROM Night ORDER BY start DESC") suspend fun records(): List<Night>

    @Transaction
    suspend fun importNights(entries: List<Night>): Int {
        val existing = records().sortedBy { it.start }
        val ordered = entries.sortedBy { it.start }
        require(ordered.zipWithNext().none { (a, b) -> a.end > b.start }) { "Overlapping backup entries" }
        var count = 0
        var i = 0
        for (entry in ordered) {
            while (i < existing.size && existing[i].end in 1..entry.start) i++
            if (i == existing.size || existing[i].start >= entry.end) {
                save(entry)
                count++
            }
        }
        return count
    }

    @Query("""UPDATE Night SET start=:start, end=:end, importedStages='', importedHeart='' WHERE start=:old AND end>0 AND movement=''
        AND :start < :end AND NOT EXISTS (SELECT 1 FROM Night WHERE start != :old
        AND start < :end AND (end=0 OR end > :start))""")
    suspend fun retime(old: Long, start: Long, end: Long): Int

    @Query("UPDATE Night SET importedStages='' WHERE start=:start AND end=:end")
    suspend fun clearImportedStages(start: Long, end: Long)

    @Query("UPDATE Night SET importedHeart='' WHERE start=:start AND end=:end")
    suspend fun clearImportedHeart(start: Long, end: Long)

    @Query("DELETE FROM Night WHERE start=:start AND end>0") suspend fun remove(start: Long)

    @Query("SELECT * FROM Wake ORDER BY minute") fun alarms(): Flow<List<Wake>>

    @Query("SELECT * FROM Wake WHERE id=:id") suspend fun alarm(id: Int): Wake?

    @Query("SELECT * FROM Wake WHERE enabled=1") suspend fun enabled(): List<Wake>

    @Query("SELECT * FROM Wake WHERE checkAt>0") suspend fun pendingChecks(): List<Wake>

    @Upsert suspend fun save(alarm: Wake)

    @Delete suspend fun remove(alarm: Wake)
}

@Database(entities = [Night::class, Wake::class, Dream::class], version = 10, autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5), AutoMigration(from = 5, to = 6), AutoMigration(from = 6, to = 7), AutoMigration(from = 7, to = 8), AutoMigration(from = 8, to = 9), AutoMigration(from = 9, to = 10)])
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
