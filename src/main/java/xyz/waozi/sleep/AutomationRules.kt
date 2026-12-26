package xyz.waozi.sleep

import java.net.URI
import java.net.URISyntaxException

enum class AutomationEvent(val label: String) {
    SLEEP_TRACKING_STARTED("Tracking started"),
    SLEEP_TRACKING_STOPPED("Tracking stopped"),
    TIME_TO_BED_ALARM_ALERT("Bedtime reminder"),
    ALARM_ALERT_START("Alarm ringing"),
    ALARM_ALERT_DISMISS("Alarm dismissed"),
    ALARM_SNOOZE_CLICKED("Alarm snoozed"),
    ALARM_SNOOZE_CANCELED("Snooze canceled"),
    ALARM_SKIP_NEXT("Next alarm skipped"),
    ALARM_RESCHEDULED("Alarm rescheduled"),
    ALARM_WAKE_UP_CHECK("Wake-up check"),
    LULLABY_START("Sleep sounds started"),
    LULLABY_VOLUME_DOWN("Sleep sounds fading"),
    LULLABY_STOP("Sleep sounds stopped"),
}

internal enum class AutomationChannel(val label: String) {
    WEBHOOK("HTTPS webhook"), BROADCAST("Android broadcast");

    fun accepts(target: String): Boolean = when (this) {
        BROADCAST -> target.length <= 255 && packageName.matches(target)
        WEBHOOK -> validHttps(target)
    }

    companion object {
        private val packageName = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+")

        private fun validHttps(target: String): Boolean {
            if (target.isEmpty() || target.any { it.isWhitespace() || it.isISOControl() }) return false
            return try {
                val uri = URI(target).parseServerAuthority()
                uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank() &&
                    uri.rawUserInfo == null && uri.rawFragment == null && !uri.rawAuthority.endsWith(':') &&
                    (uri.port == -1 || uri.port in 1..65535)
            } catch (_: URISyntaxException) { false }
        }
    }
}

internal data class AutomationRule(
    val channel: AutomationChannel,
    val target: String = "",
    val events: Set<AutomationEvent> = emptySet(),
    val enabled: Boolean = false,
) {
    fun allows(event: AutomationEvent) = enabled && event in events && channel.accepts(target)

    fun replaceTarget(newTarget: String): AutomationRule {
        require(newTarget.isEmpty() || channel.accepts(newTarget))
        // Never carry a recipient's consent over to a different URL or app.
        return if (target == newTarget) this else AutomationRule(channel, newTarget)
    }

    fun select(event: AutomationEvent, selected: Boolean): AutomationRule {
        val updated = if (selected) events + event else events - event
        return copy(events = updated, enabled = enabled && updated.isNotEmpty())
    }
}

/** Names are restricted to enum identifiers or the explicit test marker. */
internal class AutomationMessage(event: AutomationEvent?, val timestamp: Long) {
    val name = event?.name ?: "TEST"
    fun json() = "{\"event\":\"$name\",\"timestamp\":$timestamp}"
}
