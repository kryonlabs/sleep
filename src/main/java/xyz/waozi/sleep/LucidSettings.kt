package xyz.waozi.sleep

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

private fun cueDelay(minutes: Int) = if (minutes < 120) "$minutes min" else if (minutes % 60 == 0) "${minutes / 60} h" else "${minutes / 60}½ h"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LucidSettings() = CardBox {
    val context = LocalContext.current
    var plan by remember { mutableStateOf(LucidCues.load(context)) }
    val problem by LucidCues.problem.collectAsState()
    val log by LucidCues.log.collectAsState()
    val sonar = monitorPreference("sonar")
    fun change(next: CuePlan) {
        plan = next
        LucidCues.save(context, next)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) {
                LucidCues.setOwnSound(context, uri.toString())
                change(plan.copy(sound = ownCue))
            }
        }
    }
    DisposableEffect(Unit) { onDispose { if (!Tracker.running.value) LucidCues.silence() } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Lucid dreaming cues", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Switch(plan.enabled, { change(plan.copy(enabled = it)) },
                Modifier.semantics { contentDescription = "Lucid dreaming cues" })
        }
        Text("Play a quiet cue while you sleep to remind you that you’re dreaming.", style = MaterialTheme.typography.bodySmall)
        if (!plan.enabled) return@Column
        if (sonar) Text("Cues don’t play with sonar tracking. Turn off sonar movement on Tonight to use them.",
            color = MaterialTheme.colorScheme.error)
        Text(plan.summary, color = mint)
        Text("Sound", color = dim)
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (name in cueSounds) FilterChip(plan.sound == name, { change(plan.copy(sound = name)) }, { Text(name) })
            FilterChip(plan.sound == ownCue, {
                val own = LucidCues.ownSound(context)
                picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
                    if (own.isNotEmpty()) putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(own))
                })
            }, { Text(ownCue) })
        }
        Text("Cue volume · ${plan.volume}%", color = dim)
        Slider(plan.volume.toFloat(), { change(plan.copy(volume = (it / 5).roundToInt() * 5)) },
            Modifier.semantics { contentDescription = "Cue volume ${plan.volume}%" }, valueRange = 0f..100f)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vibrate", Modifier.weight(1f))
            Switch(plan.vibrate, { change(plan.copy(vibrate = it)) }, Modifier.semantics { contentDescription = "Vibrate with cues" })
        }
        OutlinedButton({ LucidCues.play(context, plan, plan.copy(louder = false).gain(0)) }, enabled = plan.volume > 0 || plan.vibrate) {
            Text("Try cue")
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Text("Volume follows your media volume. Cues play through headphones when connected.", color = dim,
            style = MaterialTheme.typography.bodySmall)
        Choices("First cue after", plan.firstMinutes, listOf(20, 60, 90, 180, 240, 270, 300, 360, 420), ::cueDelay) {
            change(plan.copy(firstMinutes = it))
        }
        Choices("Cues in a round", plan.count, listOf(1, 2, 3, 5, 8), { "$it" }) { change(plan.copy(count = it)) }
        if (plan.count > 1) {
            Choices("Time between cues", plan.gapSeconds, listOf(10, 20, 30, 60), { "$it s" }) { change(plan.copy(gapSeconds = it)) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Start softly, then get louder", Modifier.weight(1f))
                Switch(plan.louder, { change(plan.copy(louder = it)) },
                    Modifier.semantics { contentDescription = "Start softly, then get louder" })
            }
        }
        Choices("Repeat rounds", plan.everyMinutes, listOf(0, 30, 45, 60, 90, 120), { if (it == 0) "Once" else "$it min" }) {
            change(plan.copy(everyMinutes = it))
        }
        Choices("Wait until you’ve been still for", plan.stillMinutes, listOf(0, 3, 5, 10, 20), { if (it == 0) "Don’t wait" else "$it min" }) {
            change(plan.copy(stillMinutes = it))
        }
        Text(if (plan.stillMinutes == 0) "Cues also play while you’re moving." else "Strong movement ends a round. The next round tries again.",
            color = dim, style = MaterialTheme.typography.bodySmall)
        log?.let {
            val first = clock(it.first).format(timeFormat)
            val last = clock(it.last).format(timeFormat)
            Text(if (it.count == 1) "Latest night with cues · 1 cue at $first" else "Latest night with cues · ${it.count} cues, $first to $last")
        }
        Text("Start tracking on Tonight to use cues. Sleep can’t detect dreams. Most dreaming comes late in the night, so later cues have a better chance. If cues wake you, lower the volume or start later.",
            color = dim, style = MaterialTheme.typography.bodySmall)
    }
}
