package xyz.waozi.sleep

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*

private class PickSnapshot : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent =
        super.createIntent(context, input).apply {
            context.backupTree?.let { putExtra(DocumentsContract.EXTRA_INITIAL_URI, it.folderDocument()) }
        }
}

@Composable
fun CloudBackupSettings() {
    val app = LocalContext.current.app
    val prefs = remember { app.backupPrefs }
    var tree by remember { mutableStateOf(app.backupTree) }
    var result by remember { mutableStateOf(prefs.getString("result", null)) }
    var message by rememberSaveable { mutableStateOf("") }
    var restore by rememberSaveable { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            tree = app.backupTree
            result = prefs.getString("result", null)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    fun runTransfer(error: String, action: suspend () -> String) {
        busy = true
        message = ""
        scope.launch {
            try {
                message = withContext(Dispatchers.IO) { action() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { folder ->
        if (folder != null) runTransfer("Could not schedule backups. Choose a folder that allows lasting read and write access.") {
            app.enableBackups(folder)
            app.saveSnapshot(folder)
            ""
        }
    }
    val pick = rememberLauncherForActivityResult(PickSnapshot()) { restore = it }
    CardBox {
        Text("Daily backups", style = MaterialTheme.typography.titleMedium)
        Text("Choose a private folder. Cloud folders may sync unencrypted files.", color = dim)
        var details by rememberSaveable { mutableStateOf(false) }
        TextButton({ details = !details }) { Text(if (details) "Hide schedule details" else "How daily backups work") }
        if (details) Text("Sleep saves a copy now and about once a day. Android may delay it. Turning backups off releases folder access and keeps existing files.", color = dim)
        val folder = tree
        if (folder == null) {
            TextButton(enabled = !busy, onClick = {
                try { choose.launch(null) } catch (_: android.content.ActivityNotFoundException) {
                    message = "Enable Android’s document picker to select a folder."
                }
            }) { Text("Choose folder and enable backups") }
        } else {
            Text("Daily · ${prefs.getString("label", "")} · ${folder.authority}")
            result?.let { Text(it) }
            TextButton(enabled = !busy, onClick = {
                runTransfer("Could not save. Check your folder access.") { app.saveSnapshot(folder); "" }
            }) { Text("Back up now") }
            TextButton(enabled = !busy, onClick = {
                runTransfer("Check folder permissions in Android settings. Access could not be fully released.") {
                    app.disableBackups(folder)
                    "Daily backups off. Existing files were kept."
                }
            }) { Text("Turn off daily backups") }
        }
        TextButton(enabled = !busy, onClick = {
            try { pick.launch(arrayOf("*/*")) } catch (_: android.content.ActivityNotFoundException) {
                message = "Enable Android’s document picker to select a backup."
            }
        }) { Text("Restore a snapshot") }
        if (message.isNotEmpty()) Text(message)
    }
    restore?.let { uri ->
        AlertDialog(onDismissRequest = { restore = null }, title = { Text("Restore selected backup?") },
            text = { Text("Add missing nights to this sleep log. Existing and overlapping entries are kept unchanged. This does not enable backups.") },
            confirmButton = { TextButton(onClick = {
                restore = null
                runTransfer("Cannot restore. Check your connection and choose a complete sleep log backup.") {
                    val rows = readDiary(requireNotNull(app.contentResolver.openInputStream(uri)))
                    validateSnapshot(app.backupDisplayName(uri), rows)
                    val count = app.store.importNights(rows)
                    "Restored $count nights · ${rows.size - count} overlaps skipped"
                }
            }) { Text("Add missing nights") } },
            dismissButton = { TextButton(onClick = { restore = null }) { Text("Cancel") } })
    }
}
