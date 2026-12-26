package xyz.waozi.sleep

import android.Manifest
import android.app.DatePickerDialog
import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract.Instances
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.time.*
import kotlinx.coroutines.*

internal data class Appointment(val begin: Long, val title: String) {
    fun draft(lead: Int, stamp: Long, zone: ZoneId = ZoneId.systemDefault()): Wake? {
        val at = begin - lead * 60000L
        if (at <= stamp) return null
        val local = Instant.ofEpochMilli(at).atZone(zone)
        return Wake(0, local.hour * 60 + local.minute, label = title.take(120).ifBlank { "Calendar alarm" }, fixedAt = at)
    }
}

private fun appointments(ctx: Context): List<Appointment> {
    val start = now()
    val uri = Instances.CONTENT_URI.buildUpon()
    ContentUris.appendId(uri, start)
    ContentUris.appendId(uri, start + 14 * 86400000L)
    return buildList {
        requireNotNull(ctx.contentResolver.query(uri.build(), arrayOf(Instances.BEGIN, Instances.TITLE),
            "${Instances.BEGIN} > ? AND ${Instances.ALL_DAY}=0 AND ${Instances.VISIBLE}=1 AND (${Instances.STATUS} IS NULL OR ${Instances.STATUS}!=?)",
            arrayOf(start.toString(), Instances.STATUS_CANCELED.toString()), "${Instances.BEGIN} ASC")).use { rows ->
            while (rows.moveToNext()) add(Appointment(rows.getLong(0), rows.getString(1).orEmpty()))
        }
    }
}

@Composable
internal fun CalendarAlarms(open: (Wake) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Appointment>?>(null) }
    var message by remember { mutableStateOf("") }
    var lead by remember { mutableIntStateOf(60) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (!allowed) message = "Allow calendar access in Settings to choose an event."
        else scope.launch {
            try {
                val events = withContext(Dispatchers.IO) { appointments(ctx) }
                if (events.isEmpty()) message = "No timed events in the next 14 days."
                else list = events
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { message = "Unable to read events. Check calendar access and try again." }
        }
    }
    OutlinedButton({ message = ""; request.launch(Manifest.permission.READ_CALENDAR) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(Icons.Rounded.CalendarMonth, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text("Wake before a calendar event")
    }
    if (message.isNotEmpty()) Text(message, color = dim)
    list?.let { events ->
        AlertDialog(onDismissRequest = { list = null }, title = { Text("Next 14 days") }, text = {
            Column {
                Text("Choose how early to wake. Saving copies the title and time. Later calendar changes won’t change the alarm.")
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (m in listOf(0, 15, 30, 45, 60, 90, 120)) FilterChip(lead == m, { lead = m }, { Text("$m min") })
                }
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (event in events) {
                        val alarm = event.draft(lead, now())
                        TextButton(onClick = { list = null; if (alarm != null) open(alarm) }, enabled = alarm != null) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(event.title.ifBlank { "Calendar event" })
                                Text("${day(event.begin)} · ${clock(event.begin).format(timeFormat)}", color = dim)
                            }
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({ list = null }) { Text("Cancel") } })
    }
}

@Composable
internal fun AlarmDate(w: Wake, update: (Wake) -> Unit) {
    val ctx = LocalContext.current
    Row {
        TextButton({
            val date = if (w.fixedAt > 0) day(w.fixedAt) else day(w.next(now()))
            DatePickerDialog(ctx, { _, y, m, d ->
                val at = LocalDate.of(y, m + 1, d).atTime(w.time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                update(w.copy(days = 0, fixedAt = at))
            }, date.year, date.monthValue - 1, date.dayOfMonth).show()
        }) { Text(if (w.fixedAt == 0L) "Choose a date" else day(w.fixedAt).toString()) }
        if (w.fixedAt != 0L) TextButton({ update(w.copy(fixedAt = 0)) }) { Text("Clear date") }
    }
    if (w.fixedAt != 0L && w.fixedAt <= now()) Text("Choose a future date and time.", color = MaterialTheme.colorScheme.error)
}
