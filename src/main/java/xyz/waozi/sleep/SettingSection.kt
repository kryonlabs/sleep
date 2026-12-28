package xyz.waozi.sleep

internal enum class SettingSection(val group: String, private val keywords: String) {
    GOAL("Sleep schedule", "sleep duration goal notification settings"),
    BEDTIME("Sleep schedule", "bedtime reminder time"),
    FILES("Sleep log", "diary import export plees tracker sleep as android csv zip restore file backups"),
    BACKUPS("Sleep log", "daily diary backups cloud snapshot folder restore"),
    HEALTH("Health & tracking", "health connect read write stages sync"),
    AUTO("Health & tracking", "automatic sleep detection google play activity recognition"),
    LUCID("Health & tracking", "lucid dreaming cues dream sound volume vibration"),
    HEART("Connected devices", "overnight heart rate bluetooth monitor wearable sensor pulse"),
    HUE("Connected devices", "philips hue sunrise lighting bridge wake alarm"),
    EVENTS("Connected devices", "automation events webhook broadcast android https");

    fun matches(query: String) = query.trim().split(' ').all { "$group $keywords".contains(it, ignoreCase = true) }
}

internal val soundPresets = listOf("Drizzle" to NatureMix(.55f, 0f, .12f),
    "Coast" to NatureMix(0f, .8f, .22f), "Storm" to NatureMix(.85f, .2f, .65f))
