package xyz.waozi.sleep

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.*

internal fun hueLocal(ip: String): Boolean {
    val parts = ip.split('.')
    if (parts.size != 4 || parts.any { it.toIntOrNull() !in 0..255 || it.toInt().toString() != it }) return false
    val (a,b) = parts.map(String::toInt)
    return a == 10 || a == 192 && b == 168 || a == 172 && b in 16..31
}

internal fun hueTransition(milliseconds: Long) = (milliseconds / 100).coerceIn(0, 65534).toInt()
internal fun hueBrightness(percent: Int) = (percent.coerceIn(1,100) * 254 + 50) / 100
internal fun hueCommands(brightness: Int, remaining: Long) = buildList {
    require(brightness in 1..254)
    if (remaining > 0) add("""{"on":true,"bri":1,"transitiontime":0}""")
    add("""{"on":true,"bri":$brightness,"transitiontime":${hueTransition(remaining)}}""")
}

internal data class HueLight(val id: String, val name: String)
internal class HueError(message: String) : Exception(message)

// Hue bridges use a local certificate. Trust the first physical pairing and pin its key thereafter.
internal class HueBridge(private val ip: String, var pin: String = "", var user: String = "") {
    init { require(hueLocal(ip) && (user.isEmpty() || pin.isNotEmpty())) }
    private val tls = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<X509Certificate>, auth: String) = throw CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, auth: String) {
                val key = MessageDigest.getInstance("SHA-256").digest(chain.first().publicKey.encoded).joinToString("") { "%02x".format(it) }
                if (pin.isEmpty()) pin = key
                if (key != pin) throw CertificateException("Bridge key changed")
            }
        }), null)
    }

    private fun request(path: String, body: String? = null): String {
        val connection = URL("https://$ip/api$path").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        try {
            connection.sslSocketFactory = tls.socketFactory
            connection.hostnameVerifier = HostnameVerifier { host, _ -> host == ip && pin.isNotEmpty() }
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 2000
            connection.readTimeout = 2500
            connection.useCaches = false
            if (body != null) {
                connection.requestMethod = if (path.isEmpty()) "POST" else "PUT"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toByteArray()) }
            }
            check(connection.responseCode == 200)
            val result = connection.inputStream.bufferedReader().use { it.readText() }.trim()
            if (result.startsWith("[")) {
                val entries = JSONArray(result)
                check(entries.length() > 0)
                for (i in 0 until entries.length()) {
                    val entry = entries.getJSONObject(i)
                    val error = entry.optJSONObject("error")
                    if (error != null) throw HueError(when (error.optInt("type")) {
                        101 -> "Press the round bridge button, then pair again within 30 seconds."
                        1 -> "Bridge access expired. Forget this bridge and pair again."
                        else -> "Check the selected lights and refresh the list."
                    })
                    check(entry.has("success"))
                }
            }
            return result
        } finally { connection.disconnect() }
    }

    fun pair() {
        val response = request("", """{"devicetype":"Sleep#Android"}""")
        user = JSONArray(response).getJSONObject(0).getJSONObject("success").getString("username")
        check(user.matches(Regex("[a-zA-Z0-9_-]+")))
    }

    fun lights(): List<HueLight> {
        val items = JSONObject(request("/$user/lights"))
        return items.keys().asSequence().filter { it.toIntOrNull() != null }.mapNotNull { id ->
            val item = items.getJSONObject(id)
            if (item.getJSONObject("state").has("bri")) HueLight(id, item.getString("name")) else null
        }.sortedBy { it.name }.toList()
    }

    fun illuminate(id: String, brightness: Int, remaining: Long) {
        require(id.toIntOrNull() != null)
        val path = "/$user/lights/$id/state"
        hueCommands(brightness, remaining).forEach { request(path, it) }
    }
}

internal object Hue {
    fun prefs(c: Context) = c.getSharedPreferences("hue", Context.MODE_PRIVATE)
    fun bridge(p: SharedPreferences) = HueBridge(p.getString("ip", "")!!, p.getString("pin", "")!!, p.getString("user", "")!!)

    fun schedule(c: Context, w: Wake, after: Long = now()) {
        val p = prefs(c)
        val manager = c.getSystemService(AlarmManager::class.java) ?: return
        val due = if (w.enabled && w.snooze == 0L) w.next(after) else 0L
        val intent = Intent(c, HueReceiver::class.java).putExtra("id", w.id).putExtra("due", due)
        val action = PendingIntent.getBroadcast(c, w.id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.cancel(action)
        if (due <= now() || !p.getBoolean("enabled", false) || !c.allowed()) return
        val at = due - p.getInt("minutes", 20) * 60000L
        try { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, maxOf(now(), at), action) }
        catch (_: SecurityException) { p.edit().putString("error", "Allow exact alarms for sunrise lighting.").apply() }
    }

    fun wake(c: Context) { c.app.scope.launch(Dispatchers.IO) { run(c.applicationContext, 0) } }

    suspend fun run(c: Context, due: Long) = coroutineScope {
        val p = prefs(c)
        if (!p.getBoolean("enabled", false)) return@coroutineScope
        val ids = p.getStringSet("lights", emptySet()).orEmpty()
        val brightness = hueBrightness(p.getInt("percent", 80))
        val failed = ids.map { id -> async(Dispatchers.IO) {
            runCatching { bridge(p).illuminate(id, brightness, (due - now()).coerceAtLeast(0)) }.isFailure
        } }.awaitAll().any { it }
        p.edit().putString("error", if (failed) "Some lights didn’t respond. Check Wi-Fi and refresh lights." else null).apply()
    }
}

class HueReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val result = goAsync()
        context.app.scope.launch(Dispatchers.IO) {
            try {
                val due = intent.getLongExtra("due", 0)
                val wake = context.app.store.alarm(intent.getIntExtra("id", -1)) ?: return@launch
                if (due > now() && wake.enabled && wake.snooze == 0L && wake.next(now()) == due) Hue.run(context, due)
            } finally { result.finish() }
        }
    }
}
