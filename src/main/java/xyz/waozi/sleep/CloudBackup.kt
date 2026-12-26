package xyz.waozi.sleep

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val JOB_ID = 724631
private const val ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
private val writes = Mutex()
internal val Context.backupPrefs get() = getSharedPreferences("diary_backups", Context.MODE_PRIVATE)
internal val Context.backupTree get() = backupPrefs.getString("tree", null)?.let(Uri::parse)
private val Context.jobs get() = getSystemService(JobScheduler::class.java)!!

internal fun snapshotName(stamp: Long, count: Int): String {
    val time = DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss").withZone(ZoneOffset.UTC).format(Instant.ofEpochMilli(stamp))
    return "Sleep-v1-${time}Z-$count-${UUID.randomUUID()}.sleep"
}

internal fun validateSnapshot(name: String, rows: List<Night>) {
    val match = Regex("Sleep-v1-[0-9]{8}-[0-9]{6}Z-([0-9]+)-.*").matchEntire(name)
    if (match != null) require(match.groupValues[1].toInt() == rows.size)
    require(rows.isNotEmpty())
    require(rows.sortedBy { it.start }.zipWithNext().none { (a, b) -> a.end > b.start })
}

internal fun Context.backupDisplayName(uri: Uri): String {
    val column = OpenableColumns.DISPLAY_NAME
    return contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
        if (it.moveToFirst()) it.getString(0) else null
    } ?: throw IOException()
}

internal fun Uri.folderDocument(): Uri = DocumentsContract.buildDocumentUriUsingTree(this, DocumentsContract.getTreeDocumentId(this))

private fun Context.hasAccess(tree: Uri) = contentResolver.persistedUriPermissions.any {
    it.uri == tree && it.isReadPermission && it.isWritePermission
}

internal fun Context.enableBackups(tree: Uri) {
    check(backupTree == null)
    contentResolver.takePersistableUriPermission(tree, ACCESS)
    try {
        if (!hasAccess(tree)) throw SecurityException()
        val folder = tree.folderDocument()
        val flags = DocumentsContract.Document.COLUMN_FLAGS
        val writable = contentResolver.query(folder, arrayOf(flags), null, null, null)?.use {
            it.moveToFirst() && it.getInt(0) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE != 0
        }
        if (writable != true) throw SecurityException()
        val label = backupDisplayName(folder)
        val job = JobInfo.Builder(JOB_ID, ComponentName(this, CloudBackupJob::class.java))
            .setPeriodic(TimeUnit.DAYS.toMillis(1)).setPersisted(true).build()
        check(jobs.schedule(job) == JobScheduler.RESULT_SUCCESS)
        check(backupPrefs.edit().putString("tree", tree.toString()).putString("label", label).commit())
    } catch (failure: Exception) {
        disableBackups(tree)
        throw failure
    }
}

internal fun Context.disableBackups(tree: Uri) {
    // Explicit removals notify preference listeners on Android 8–10 as well.
    val saved = backupPrefs.edit().remove("tree").remove("label").remove("result").commit()
    jobs.cancel(JOB_ID)
    if (contentResolver.persistedUriPermissions.any { it.uri == tree }) {
        contentResolver.releasePersistableUriPermission(tree, ACCESS)
    }
    check(saved)
}

internal suspend fun Context.saveSnapshot(tree: Uri) = writes.withLock {
    if (backupTree != tree) return@withLock
    val result = try {
        if (!hasAccess(tree)) throw SecurityException()
        val rows = app.store.records().filter { it.end > it.start }
        if (rows.isEmpty()) "No completed nights to back up yet."
        else {
            val name = snapshotName(now(), rows.size)
            validateSnapshot(name, rows)
            currentCoroutineContext().ensureActive()
            if (backupTree != tree) return@withLock
            // Only write the new document returned by the provider. Never open a prior snapshot for output.
            val document = DocumentsContract.createDocument(contentResolver, tree.folderDocument(),
                "application/octet-stream", name) ?: throw IOException()
            currentCoroutineContext().ensureActive()
            if (backupTree != tree) return@withLock
            writeDiary(contentResolver.openOutputStream(document, "w") ?: throw IOException(), rows)
            val verified = readDiary(contentResolver.openInputStream(document) ?: throw IOException())
            if (verified != rows) throw IOException()
            "Verified ${rows.size} nights · ${day(now())} ${clock(now()).format(timeFormat)}"
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: SecurityException) {
        "Folder access lost. Turn off backups and choose a writable folder again."
    } catch (_: IllegalArgumentException) {
        "Cannot verify this diary. Check for overlapping nights or an oversized backup. Keep prior copies."
    } catch (_: Exception) {
        "Backup unverified. Check provider sign-in, storage and connection, then retry. A partial file may remain."
    }
    if (backupTree == tree) backupPrefs.edit().putString("result", result).apply()
}

class CloudBackupJob : JobService() {
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val tree = backupTree ?: return false
        running = app.scope.launch {
            withContext(Dispatchers.IO) { saveSnapshot(tree) }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        return backupTree != null
    }
}
