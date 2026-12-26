package xyz.waozi.sleep

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.SleepSessionRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.health.connect.client.time.TimeRangeFilter
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class HealthPlan(val imports: List<Night>, val exports: List<Night>)

// Keep boundary-crossing sessions for conflict checks, even if they cannot be transferred.
internal fun healthPlan(local: List<Night>, remote: List<Night>, since: Long, until: Long, importOnly: Boolean = false): HealthPlan {
    fun Night.complete() = start >= since && end > start && end <= until
    fun Night.overlaps(other: Night) = start < other.end && (end == 0L || end > other.start)
    fun missing(source: List<Night>, target: List<Night>): List<Night> {
        val accepted = mutableListOf<Night>()
        for (session in source.filter { it.complete() }.sortedWith(compareBy<Night> { it.start }.thenByDescending { it.end })) {
            if (accepted.lastOrNull()?.overlaps(session) == true || target.any { it.overlaps(session) }) continue
            accepted += Night(session.start, session.end)
        }
        return accepted
    }
    return HealthPlan(missing(remote, local), if (importOnly) emptyList() else missing(local, remote))
}

private val healthLock = Mutex()

internal suspend fun syncHealth(client: HealthConnectClient, store: Store, importOnly: Boolean): String = healthLock.withLock {
    val until = Instant.ofEpochMilli(now())
    val since = until.minusSeconds(29 * 86400L)
    val remote = mutableListOf<Night>()
    visitHealthSessions(client, since.minusSeconds(86400), until) {
        remote += Night(it.startTime.toEpochMilli(), it.endTime.toEpochMilli())
    }
    val plan = healthPlan(store.records(), remote, since.toEpochMilli(), until.toEpochMilli(), importOnly)
    val zone = ZoneId.systemDefault()
    for (batch in plan.exports.chunked(100)) {
        client.insertRecords(batch.map { session ->
            val start = Instant.ofEpochMilli(session.start)
            val end = Instant.ofEpochMilli(session.end)
            SleepSessionRecord(
                startTime = start, startZoneOffset = zone.rules.getOffset(start),
                endTime = end, endZoneOffset = zone.rules.getOffset(end),
                metadata = Metadata.unknownRecordingMethod(clientRecordId = "sleep-${session.start}"),
            )
        })
    }
    val imported = store.importNights(plan.imports)
    if (importOnly) "Imported $imported · Nothing shared" else "Imported $imported · Exported ${plan.exports.size}"
}

internal suspend fun visitHealthSessions(
    client: HealthConnectClient, since: Instant, until: Instant, visit: (SleepSessionRecord) -> Unit,
) {
    var page: String? = null
    do {
        val response = client.readRecords(ReadRecordsRequest(
            recordType = SleepSessionRecord::class,
            timeRangeFilter = TimeRangeFilter.between(since, until),
            pageToken = page,
        ))
        response.records.forEach(visit)
        page = response.pageToken
    } while (page != null)
}
