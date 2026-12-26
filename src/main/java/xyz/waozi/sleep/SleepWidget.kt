package xyz.waozi.sleep

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import android.widget.RemoteViews
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.launch

class SleepWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        context.app.scope.launch {
            try { context.refreshWidget() } finally { pending?.finish() }
        }
    }
}

internal suspend fun Context.refreshWidget() {
    val manager = AppWidgetManager.getInstance(this)
    val ids = manager.getAppWidgetIds(ComponentName(this, SleepWidget::class.java))
    if (ids.isEmpty()) return
    val stamp = now()
    val wake = app.store.enabled().minOfOrNull { it.next(stamp) }
    val recent = app.store.latest()
    val alarm = if (wake == null) "Set an alarm" else
        "${day(wake).format(DateTimeFormatter.ofPattern("EEE"))} · ${clock(wake).format(timeFormat)}"
    val status = when {
        recent == null -> "Open Sleep"
        recent.end == 0L -> "Started ${clock(recent.start).format(timeFormat)}"
        else -> "Last sleep · ${duration(recent.minutes())}"
    }
    val views = RemoteViews(packageName, R.layout.sleep_widget)
    views.setTextViewText(R.id.widget_alarm, alarm)
    views.setTextViewText(R.id.widget_night, status)
    for ((id, action) in listOf(R.id.widget_alarm to AlarmClock.ACTION_SHOW_ALARMS,
            R.id.widget_night to Intent.ACTION_MAIN)) {
        val intent = Intent(this, MainActivity::class.java).setAction(action)
        views.setOnClickPendingIntent(id, PendingIntent.getActivity(this, id, intent, PendingIntent.FLAG_IMMUTABLE))
    }
    manager.updateAppWidget(ids, views)
}

internal fun alarmDraftFrom(intent: Intent): Wake {
    val hour = intent.getIntExtra(AlarmClock.EXTRA_HOUR, 7).takeIf { it in 0..23 } ?: 7
    val minute = intent.getIntExtra(AlarmClock.EXTRA_MINUTES, 0).takeIf { it in 0..59 } ?: 0
    val days = intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS).orEmpty().filter { it in 1..7 }
        .fold(0) { mask, d -> mask or (1 shl ((d + 5) % 7)) }
    return Wake(0, hour * 60 + minute, days, label = intent.getStringExtra(AlarmClock.EXTRA_MESSAGE).orEmpty()
        .take(120).ifBlank { "Wake up" }, vibrate = intent.getBooleanExtra(AlarmClock.EXTRA_VIBRATE, true))
}
