package xyz.waozi.sleep

import android.content.Context
import android.content.Intent
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object Automation {
    private const val action = "xyz.waozi.sleep.EVENT"
    private val locks = AutomationChannel.entries.associateWith { Mutex() }
    internal val results = MutableStateFlow<Map<AutomationChannel, String>>(emptyMap())

    private fun prefs(context: Context, channel: AutomationChannel) =
        context.getSharedPreferences("automation_${channel.name}", Context.MODE_PRIVATE)

    internal fun read(context: Context, channel: AutomationChannel): AutomationRule {
        val data = prefs(context, channel).all
        val events = data["events"] as? Set<*> ?: emptySet<String>()
        return AutomationRule(channel, data["target"] as? String ?: "",
            AutomationEvent.entries.filterTo(mutableSetOf()) { it.name in events }, data["enabled"] == true)
    }

    internal fun save(context: Context, rule: AutomationRule) {
        require(rule.target.isEmpty() || rule.channel.accepts(rule.target))
        require(!rule.enabled || (rule.events.isNotEmpty() && rule.target.isNotEmpty()))
        val edit = prefs(context, rule.channel).edit().clear()
        if (rule.target.isNotEmpty()) edit.putString("target", rule.target)
            .putBoolean("enabled", rule.enabled).putStringSet("events", rule.events.map { it.name }.toSet())
        edit.apply()
        results.update { it - rule.channel }
    }

    fun emit(context: Context, event: AutomationEvent): Job {
        val app = context.app
        val message = AutomationMessage(event, System.currentTimeMillis())
        // Snapshot consent before dispatch. Later opt-in cannot send an earlier event.
        val rules = AutomationChannel.entries.map { read(app, it) }.filter { it.allows(event) }
        return app.scope.launch {
            for (rule in rules) launch { dispatch(app, rule, message) }
        }
    }

    internal suspend fun test(context: Context, rule: AutomationRule) {
        require(rule.channel.accepts(rule.target))
        dispatch(context.applicationContext, rule, AutomationMessage(null, System.currentTimeMillis()))
    }

    private suspend fun dispatch(context: Context, rule: AutomationRule, message: AutomationMessage) {
        locks.getValue(rule.channel).withLock {
            val result = withContext(Dispatchers.IO) {
                // A queued send must still have the same destination and selections.
                if (read(context, rule.channel) != rule) return@withContext null
                try {
                    when (rule.channel) {
                        AutomationChannel.WEBHOOK -> post(rule.target, message)
                        AutomationChannel.BROADCAST -> {
                            context.sendBroadcast(Intent(action).setPackage(rule.target)
                                .putExtra("event", message.name).putExtra("timestamp", message.timestamp))
                            "Broadcast submitted. Receipt is not confirmed."
                        }
                    }
                } catch (_: SocketTimeoutException) { "Webhook timed out. Check the destination." }
                catch (_: SSLException) { "Secure connection failed. Check the server certificate." }
                catch (_: IOException) { "Webhook failed. Check the address and connection." }
                catch (_: SecurityException) { "Access denied. Check the destination’s permissions." }
                catch (_: IllegalArgumentException) { "Invalid destination. Check the saved address." }
            }
            if (result != null && read(context, rule.channel) == rule) {
                results.update { it + (rule.channel to "${message.name} · $result") }
            }
        }
    }

    private fun post(target: String, message: AutomationMessage): String {
        val connection = URI(target).toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            connection.setRequestProperty("User-Agent", "Sleep")
            val body = message.json().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            return when (code) {
                in 200..299 -> "Webhook accepted (HTTP $code)."
                in 300..399 -> "Redirect refused. Save the final HTTPS address."
                else -> "Webhook rejected (HTTP $code). Check the destination."
            }
        } finally { connection.disconnect() }
    }
}
