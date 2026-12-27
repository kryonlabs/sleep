package xyz.waozi.sleep

import android.Manifest
import android.app.PendingIntent
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.SleepSegmentEvent
import com.google.android.gms.location.SleepSegmentRequest
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val SEGMENTS = "xyz.waozi.sleep.SEGMENTS"
private val autoLock = Mutex()
internal val Context.autoPrefs get() = getSharedPreferences("auto_sleep", Context.MODE_PRIVATE)
internal val Context.autoAllowed get() = Build.VERSION.SDK_INT < 29 ||
    checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

internal fun detectedNight(start: Long, end: Long, successful: Boolean, consent: Long, stamp: Long): Night? {
    if (!successful || consent <= 0 || start < consent || end <= start || end > stamp) return null
    return Night(start, end, tags = "#automatic")
}

private fun Context.delivery(): PendingIntent {
    val intent = Intent(this, AutoSleepReceiver::class.java).setAction(SEGMENTS)
    // Play services attaches segment extras when it sends this explicit broadcast.
    val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    return PendingIntent.getBroadcast(this, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
}

internal fun Context.configureAuto(enable: Boolean) {
    app.scope.launch(Dispatchers.IO) { autoLock.withLock { subscribe(enable) } }
}

private fun Context.subscribe(enable: Boolean) {
    val prefs = autoPrefs
    val token = delivery()
    val since = prefs.getLong("since", 0L).takeIf { it > 0 } ?: now()
    if (!enable) prefs.edit().remove("since").apply()
    try {
        val client = ActivityRecognition.getClient(this)
        val task = if (enable) {
            if (!autoAllowed) throw SecurityException()
            client.requestSleepSegmentUpdates(token, SleepSegmentRequest(SleepSegmentRequest.SEGMENT_EVENTS_ONLY))
        } else client.removeSleepSegmentUpdates(token)
        Tasks.await(task, 7, TimeUnit.SECONDS)
        prefs.edit().apply {
            if (enable) putLong("since", since)
            remove("error")
        }.apply()
    } catch (_: Exception) {
        prefs.edit().remove("since").putString("error", if (enable)
            "Detection is off. Check physical activity access and update Google Play services, then try again."
        else "Delivery stopped locally. Check Google Play services and revoke physical activity access in Android settings.").apply()
    } finally {
        if (!enable || !prefs.contains("since")) token.cancel()
    }
}

class AutoSleepReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.app
        val prefs = app.autoPrefs
        if (!prefs.contains("since")) return
        val pending = goAsync()
        app.scope.launch(Dispatchers.IO) {
            try {
                autoLock.withLock {
                    val consent = prefs.getLong("since", 0L)
                    if (consent <= 0) return@withLock
                    if (!app.autoAllowed) {
                        app.subscribe(false)
                        return@withLock
                    }
                    when (intent.action) {
                        Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> app.subscribe(true)
                        SEGMENTS -> if (SleepSegmentEvent.hasEvents(intent)) {
                            val stamp = now()
                            for (event in SleepSegmentEvent.extractEvents(intent)) {
                                val night = detectedNight(event.startTimeMillis, event.endTimeMillis,
                                    event.status == SleepSegmentEvent.STATUS_SUCCESSFUL, consent, stamp) ?: continue
                                // Recheck overlap inside Room for every event, including repeats in this batch.
                                app.store.importNights(listOf(night))
                            }
                            prefs.edit().remove("error").apply()
                        }
                    }
                }
            } catch (_: Exception) {
                prefs.edit().putString("error", "Could not save detected sleep. Check storage and review your sleep log.").apply()
            } finally {
                pending.finish()
            }
        }
    }
}
