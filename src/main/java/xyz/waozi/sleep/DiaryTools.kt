package xyz.waozi.sleep

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import java.io.InputStream
import java.io.OutputStream
import java.time.LocalDate
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun Night.matches(query: String) = query.trim().split(' ').all {
    "$note $tags ${day(end)}".contains(it, ignoreCase = true)
}

internal fun Night.tagSet() = tags.split(' ').filter { it.isNotBlank() }.toSet()

@Composable
fun Review(entry: Night, store: Store) {
    val scope = LocalContext.current.app.scope
    var editing by rememberSaveable { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        for (i in 1..5) {
            IconButton({ scope.launch { store.review(entry.start, if (entry.rating == i) 0 else i, entry.tags) } }, Modifier.weight(1f)) {
                Icon(if (entry.rating >= i) Icons.Rounded.Star else Icons.Rounded.StarOutline,
                    "Rate $i of 5", tint = if (entry.rating >= i) lilac else dim)
            }
        }
        IconButton({ editing = true }) { Icon(Icons.Rounded.Sell, "Edit tags", tint = mint) }
    }
    if (entry.tags.isNotBlank()) Text(entry.tags, color = mint)
    if (editing) {
        var value by rememberSaveable { mutableStateOf(entry.tags) }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text("Night tags") }, text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(value, { value = it }, label = { Text("Separate tags with spaces") })
                listOf("#coffee", "#exercise", "#stress", "#alcohol", "#travel", "#nap", "#dream", "#sick").chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (tag in pair) {
                            val tags = normalizeTags(value)
                            FilterChip(tag in tags, { value = (if (tag in tags) tags - tag else tags + tag).joinToString(" ") }, { Text(tag) })
                        }
                    }
                }
            }
        }, confirmButton = { TextButton({
            scope.launch { store.review(entry.start, entry.rating, normalizeTags(value).joinToString(" ")) }
            editing = false
        }) { Text("Save tags") } }, dismissButton = { TextButton({ editing = false }) { Text("Cancel") } })
    }
}

internal fun normalizeTags(text: String) = text.lowercase().split(Regex("[\\s,#]+"))
    .filter { it.isNotEmpty() }.map { "#$it" }.toSet()

// Verify exactly the fields in diary format 1. Imported health data stays on the phone.
internal fun verifyDiary(input: InputStream, entries: List<Night>): Int {
    val expected = entries.filter { it.end > it.start }.map { it.copy(importedStages = "", importedHeart = "") }
    val saved = readDiary(input)
    check(saved == expected) { "Backup contents differ from the exported sleep log" }
    return saved.size
}

internal fun writeDiary(output: OutputStream, entries: List<Night>) {
    output.bufferedWriter().use { writer ->
        writer.appendLine("Sleep diary 1")
        val completed = entries.filter { it.end > it.start }
        for (n in completed) {
            // Older format-1 readers ignore extra fields. Keep the count on every row
            // so losing either end of a renamed export is still detectable.
            writer.appendLine(JSONObject().put("entries", completed.size).put("start", n.start).put("end", n.end).put("movement", n.movement)
                .put("sonar", n.sonar).put("note", n.note).put("rating", n.rating).put("tags", n.tags).toString())
        }
    }
}

internal fun readDiary(input: InputStream): List<Night> = input.bufferedReader().use { reader ->
    require(reader.readLine() == "Sleep diary 1")
    val stamp = now()
    var size = 0L
    var expected: Int? = null
    val rows = reader.lineSequence().mapIndexed { index, line ->
        size += line.length
        require(size <= 16_000_000)
        val item = JSONObject(line)
        val count = if (item.has("entries")) {
            val value = item.get("entries")
            require(value is Int && value > 0)
            value
        } else null
        if (index == 0) expected = count
        require(count == expected)
        Night(item.getLong("start"), item.getLong("end"), item.getString("movement"),
            item.getString("note"), item.getInt("rating"), item.getString("tags"), item.optBoolean("sonar", false)).also { n ->
            require(n.start > 0 && n.end in (n.start + 1)..stamp && n.rating in 0..5 && n.movement.all { it in 'A'..'Z' })
        }
    }.toList()
    require(expected == null || expected == rows.size)
    rows
}

internal fun readSleepBackup(name: String, input: InputStream): List<Night> =
    readDiary(input).also { validateSnapshot(name, it) }

internal fun Context.readSleepBackup(uri: Uri): List<Night> =
    readSleepBackup(backupDisplayName(uri), requireNotNull(contentResolver.openInputStream(uri)))

private enum class DiaryTransfer { Save, Restore, SleepAndroid, Plees }

@Composable
fun DiaryFiles(history: List<Night>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by rememberSaveable { mutableStateOf("") }
    var failed by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    fun transfer(uri: Uri?, action: DiaryTransfer) {
        if (uri == null || busy) return
        busy = true
        result = ""
        failed = false
        scope.launch {
            result = try {
                withContext(Dispatchers.IO) {
                    if (action == DiaryTransfer.Save) {
                        writeDiary(requireNotNull(ctx.contentResolver.openOutputStream(uri, "wt")), history)
                        val count = verifyDiary(requireNotNull(ctx.contentResolver.openInputStream(uri)), history)
                        "Verified $count entries"
                    } else {
                        fun input() = requireNotNull(ctx.contentResolver.openInputStream(uri))
                        val rows = when (action) {
                            DiaryTransfer.SleepAndroid -> readSleepExport(input())
                            DiaryTransfer.Plees -> readPleesCsv(input())
                            DiaryTransfer.Restore -> ctx.readSleepBackup(uri)
                            DiaryTransfer.Save -> error("Unexpected save")
                        }
                        val count = ctx.app.store.importNights(rows)
                        "Restored $count entries · ${rows.size - count} overlaps skipped"
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                failed = true
                when (action) {
                    DiaryTransfer.Save -> "Could not verify the exported file. Keep your previous backup and check folder access and storage."
                    DiaryTransfer.SleepAndroid -> "Check the dates, time zones and format of the Sleep as Android export."
                    DiaryTransfer.Plees -> "Choose a Plees CSV with Pretty backup off. Check for unfinished or overlapping nights."
                    DiaryTransfer.Restore -> "Cannot restore. Choose a valid sleep log backup."
                }
            } finally {
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { transfer(it, DiaryTransfer.Save) }
    val load = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it, DiaryTransfer.Restore) }
    val csv = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it, DiaryTransfer.SleepAndroid) }
    val plees = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { transfer(it, DiaryTransfer.Plees) }
    var details by rememberSaveable { mutableStateOf(false) }
    var importing by rememberSaveable { mutableStateOf(false) }
    CardBox {
        Text("Sleep log backup", style = MaterialTheme.typography.titleMedium)
        Text("Backups include private notes and aren’t encrypted.", color = dim)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton({ save.launch("Sleep-${LocalDate.now()}.sleep") }, enabled = !busy && history.any { it.end > it.start }) { Text("Export") }
            OutlinedButton({ load.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Restore") }
        }
        TextButton({ importing = !importing }) { Text(if (importing) "Hide import options" else "Import from another app") }
        if (importing) {
            TextButton({ csv.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Sleep as Android · CSV or ZIP") }
            Text("Includes times, notes, tags, ratings, stages and heart rate. Audio stays out.", color = dim)
            TextButton({ plees.launch(arrayOf("*/*")) }, enabled = !busy) { Text("Plees Tracker · CSV") }
            Text("Turn off Pretty backup in Plees. Times, ratings and comments transfer. Wake counts appear in notes.", color = dim)
        }
        TextButton({ details = !details }) { Text(if (details) "Hide backup details" else "What’s included?") }
        if (details) Text("Dates, movement, sonar setting, notes, ratings and tags. Backups exclude dreams, audio, heart rate and sleep stages. Restore skips overlapping nights.", color = dim)
        if (result.isNotEmpty()) Text(result, color = if (failed) MaterialTheme.colorScheme.error else mint)
    }
}
