package xyz.waozi.sleep

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import java.time.LocalTime

private const val REMIND = "xyz.waozi.sleep.BEDTIME"
private const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT

class Bedtime : BroadcastReceiver() {
    companion object {
        fun schedule(context: Context, minute: Int) {
            val alarm = context.getSystemService(AlarmManager::class.java)!!
            val event = PendingIntent.getBroadcast(context, 0,
                Intent(context, Bedtime::class.java).setAction(REMIND).putExtra("minute", minute), FLAGS)
            if (minute < 0) alarm.cancel(event)
            else alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, Wake(0, minute).next(now()), event)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val minute = context.getSharedPreferences("bedtime", Context.MODE_PRIVATE).getInt("minute", -1)
        if (minute < 0) return
        schedule(context, minute)
        if (intent.action != REMIND || intent.getIntExtra("minute", -1) != minute || Tracker.running.value) return
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java)!!
        manager.createNotificationChannel(NotificationChannel("bedtime", "Bedtime reminders", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(8, Notification.Builder(context, "bedtime").setSmallIcon(R.drawable.moon)
            .setContentTitle("Time to wind down").setContentText("Open Sleep to start tracking or play sleep sounds.")
            .setContentIntent(PendingIntent.getActivity(context, 8, Intent(context, MainActivity::class.java), FLAGS))
            .setAutoCancel(true).build())
        val pending = goAsync()
        Automation.emit(context, AutomationEvent.TIME_TO_BED_ALARM_ALERT).invokeOnCompletion { pending.finish() }
    }
}

@Composable
fun BedtimeOptions(request: (() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("bedtime", Context.MODE_PRIVATE) }
    var minute by remember { mutableIntStateOf(prefs.getInt("minute", -1)) }
    fun save(value: Int) {
        minute = value
        prefs.edit().putInt("minute", value).apply()
        Bedtime.schedule(ctx, value)
    }
    fun pick() {
        val time = if (minute < 0) 22 * 60 else minute
        TimePickerDialog(ctx, { _, h, m -> request { save(h * 60 + m) } }, time / 60, time % 60, true).show()
    }
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Bedtime reminder", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(minute >= 0, { if (it) pick() else save(-1) })
        }
        if (minute >= 0) TextButton({ pick() }) {
            Text("Every evening around ${LocalTime.ofSecondOfDay(minute * 60L).format(timeFormat)}")
        }
        Text("Skips nights when tracking is already running. Android may delay reminders to save power.", color = dim)
    }
}
