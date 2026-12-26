package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.coroutines.launch

@Entity data class Dream(@PrimaryKey val stamp: Long, val text: String)

internal fun validDream(text: String) = text.length <= 4000 && text.count(Char::isLetterOrDigit) >= 10

@Composable
internal fun DreamDiary(store: Store, close: () -> Unit) {
    val scope = LocalContext.current.app.scope
    val dreams by remember(store) { store.dreams() }.collectAsStateWithLifecycle(emptyList())
    var query by rememberSaveable { mutableStateOf("") }
    var editing by rememberSaveable { mutableStateOf<Long?>(null) }
    var text by rememberSaveable { mutableStateOf("") }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val stamp = editing
    if (stamp != null) {
        fun cancel() { editing = null; deleting = false; text = "" }
        AlertDialog(onDismissRequest = { if (deleting) deleting = false else cancel() },
            title = { Text(if (deleting) "Delete this dream?" else "Dream diary") },
            text = { if (!deleting) OutlinedTextField(text, { if (it.length <= 4000) text = it },
                label = { Text("What do you remember?") }, minLines = 3, maxLines = 8) },
            confirmButton = { TextButton({
                val dream = Dream(stamp, text.trim())
                val remove = deleting
                scope.launch { if (remove) store.remove(dream) else store.save(dream) }
                cancel()
            }, enabled = deleting || text.isNotBlank()) { Text(if (deleting) "Delete" else "Save dream") } },
            dismissButton = { TextButton({ if (deleting) deleting = false else cancel() }) { Text("Cancel") } })
        return
    }
    AlertDialog(onDismissRequest = close, title = { Text("Dream diary") }, text = {
        Column {
            Text("Dreams stay on this phone and are excluded from diary backups.", color = dim)
            OutlinedTextField(query, { query = it }, label = { Text("Search dreams") }, singleLine = true)
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(dreams.filter { it.text.contains(query.trim(), ignoreCase = true) }, key = { it.stamp }) { dream ->
                    Text("${day(dream.stamp)} · ${clock(dream.stamp).format(timeFormat)}", color = lilac)
                    Text(dream.text)
                    Row {
                        TextButton({ text = dream.text; editing = dream.stamp }) { Text("Edit") }
                        TextButton({ editing = dream.stamp; deleting = true }) { Text("Delete") }
                    }
                }
            }
        }
    }, confirmButton = { TextButton({ editing = now() }) { Text("Add dream") } },
        dismissButton = { TextButton(close) { Text("Close") } })
}
