package xyz.waozi.sleep

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
private fun Choices(title: String, current: Int, options: List<Int>, label: (Int) -> String, choose: (Int) -> Unit) {
    Text(title, color = dim)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { n -> FilterChip(n == current, { choose(n) }, { Text(label(n)) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlarmOptions(w: Wake, update: (Wake) -> Unit) {
    val ctx = LocalContext.current
    val walking = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) update(w.copy(puzzle = "Walk"))
        else android.widget.Toast.makeText(ctx, "Allow physical activity to count steps.", android.widget.Toast.LENGTH_LONG).show()
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            if (uri != null) update(w.copy(tone = if (RingtoneManager.isDefault(uri)) "" else uri.toString()))
        }
    }
    if (w.smart) Choices("Movement window", w.windowMinutes, listOf(5,10,15,20,30,45), { "$it min" }) {
        update(w.copy(windowMinutes = it))
    }
    val tone = remember(w.tone) {
        if (w.tone.isEmpty()) "System alarm" else runCatching {
            RingtoneManager.getRingtone(ctx, Uri.parse(w.tone))?.getTitle(ctx)
        }.getOrNull() ?: "Unavailable · select another"
    }
    OutlinedButton({
        picker.launch(Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, if (w.tone.isEmpty())
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) else Uri.parse(w.tone))
        })
    }) { Text("Sound · $tone") }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Vibrate", Modifier.weight(1f)); Switch(w.vibrate, { update(w.copy(vibrate = it)) })
    }
    Choices("Gradual volume", w.fadeSeconds, listOf(0,15,30,60,120), { if (it == 0) "Off" else "${it}s" }) {
        update(w.copy(fadeSeconds = it))
    }
    Choices("Snooze limit", w.snoozeLimit, listOf(-1,0,1,2,3,5), { when(it) { -1 -> "Unlimited"; 0 -> "Off"; else -> "$it" } }) {
        update(w.copy(snoozeLimit = it))
    }
    if (w.snoozeLimit != 0) {
        Choices("Snooze length", w.snoozeMinutes, listOf(1, 3, 5, 10, 15, 20, 30), { "$it min" }) {
            update(w.copy(snoozeMinutes = it))
        }
        if (w.snoozeLimit != 1 && w.snoozeMinutes > 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Halve each snooze", Modifier.weight(1f))
                Switch(w.halveSnooze, { update(w.copy(halveSnooze = it)) },
                    Modifier.semantics { contentDescription = "Halve each snooze" })
            }
            if (w.halveSnooze) Text("After the first snooze, each one is half as long, rounded down to at least one minute.", color = dim)
        }
        Choices("Maximum total snooze time", w.snoozeBudgetMinutes, listOf(0, 15, 20, 30, 45, 60),
            { if (it == 0) "No cap" else "$it min total" }) { update(w.copy(snoozeBudgetMinutes = it)) }
        if (w.snoozeBudgetMinutes > 0) Text("The last snooze shortens to fit the time left. The limit resets at the next scheduled alarm.", color = dim)
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Wake-up challenge", Modifier.weight(1f))
        Switch(w.challenge, { update(w.copy(challenge = it)) })
    }
    Choices("Check after dismissal", w.checkMinutes, listOf(0, 2, 5, 10, 15), { if (it == 0) "Off" else "$it min" }) {
        update(w.copy(checkMinutes = it))
    }
    if (w.checkMinutes > 0) Text("Confirm you’re awake within one minute of the notification or the alarm will ring once more.", color = dim)
    if (w.challenge) {
        val kind = w.puzzle.substringBefore(':')
        for ((group, choices) in challengeGroups) {
            Text(group, style = MaterialTheme.typography.labelLarge, color = dim)
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (mode in choices) {
                    val available = remember(ctx, mode) {
                        ctx.canScan(mode) && sensorKind(mode)?.let {
                            ctx.getSystemService(android.hardware.SensorManager::class.java)?.getDefaultSensor(it) != null
                        } != false
                    }
                    FilterChip(selected = kind == mode, onClick = {
                        if (mode == "Walk" && android.os.Build.VERSION.SDK_INT >= 29 && !ctx.autoAllowed)
                            walking.launch(android.Manifest.permission.ACTIVITY_RECOGNITION)
                        else if (kind != mode) update(w.copy(puzzle = mode))
                    }, label = { Text(mode) }, enabled = available)
                }
            }
        }
        if (!needsPairing(w.puzzle)) {
            ChallengePractice(w.puzzle)
        }
        if (kind == "Smile") Text("Smile at the front camera to dismiss. Detection works offline. No photos are saved. Try it before setting the alarm.", color = dim)
        if (kind == "Typed math") Text("Solve both operations and type the final result.", color = dim)
        if (kind == "Emoji memory") Text("Study the grid, hide the emoji, then find three by position. A mistake restarts the round.", color = dim)
        if (kind == "Numbers") Text("Tap 1 through 9 in order on a shuffled grid. A wrong tap restarts the count.", color = dim)
        if (kind == "Dream diary") Text("Write at least 10 letters or digits to dismiss. The entry is saved in your local dream diary.", color = dim)
        if (kind in scanChallenges) {
            val item = when (kind) {
                "QR" -> "QR code"
                "Barcode" -> "barcode"
                else -> "NFC tag"
            }
            if (kind == "Barcode") Text("Use EAN-13, EAN-8, UPC-A, UPC-E, Code 128 or Code 39.", color = dim)
            Text("Keep the original $item available. You must scan it again to dismiss. Only a fingerprint is saved.", color = dim)
            if (needsPairing(w.puzzle)) ScanChallenge(kind, "") { update(w.copy(puzzle = "$kind:$it")) }
            else TextButton({ update(w.copy(puzzle = kind)) }) { Text("Paired · scan a different one") }
        }
    }
}

@Composable
fun RingControls() {
    val ctx = LocalContext.current
    val wake by Ringer.controls.collectAsStateWithLifecycle()
    val w = wake ?: return
    val problem by Ringer.problem.collectAsStateWithLifecycle()
    val sequence by Ringer.sequence.collectAsStateWithLifecycle()
    var answer by rememberSaveable(problem, sequence) { mutableStateOf("") }
    val smile by Ringer.smile.collectAsStateWithLifecycle()
    val response = if (w.puzzle == "Smile") smile else answer
    fun send(action: String) {
        ctx.startService(Intent(ctx, Ringer::class.java).setAction(action).putExtra("answer", response.toIntOrNull() ?: -1)
            .putExtra("sequence", response))
    }
    if (w.canSnooze) {
        Button({ send(Ringer.SNOOZE) }, Modifier.fillMaxWidth().height(56.dp)) { Text("Snooze ${w.nextSnoozeMinutes} min") }
        Spacer(Modifier.height(12.dp))
    }
    if (w.challenge) {
        ChallengeContent(w.puzzle, problem, sequence, response) {
            if (w.puzzle == "Smile") Ringer.confirmSmile(it) else answer = it
        }
        Spacer(Modifier.height(12.dp))
    }
    Button({ send(Ringer.DISMISS) }, Modifier.fillMaxWidth().height(56.dp),
        enabled = !w.challenge || challengeSolved(w.puzzle, problem, sequence, response)) { Text("Dismiss") }
}

@Composable
internal fun ChallengePractice(puzzle: String) {
    var open by remember(puzzle) { mutableStateOf(false) }
    OutlinedButton({ open = true }) { Text("Try ${puzzle.substringBefore(':')} challenge") }
    if (!open) return
    var round by remember { mutableIntStateOf(0) }
    key(puzzle, round) {
        val problem = remember { challengeSum() }
        val sequence = remember { challengeSequence(puzzle) }
        var answer by remember { mutableStateOf("") }
        val solved = challengeSolved(puzzle, problem, sequence, answer)
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(if (solved) "Challenge complete" else "Practice · ${puzzle.substringBefore(':')}") },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (solved) Text("You can dismiss the alarm with this challenge.")
                    else {
                        Text("Practice only. No alarm or entry will be saved.", style = MaterialTheme.typography.bodySmall)
                        ChallengeContent(puzzle, problem, sequence, answer, practice = true) { answer = it }
                    }
                }
            },
            confirmButton = { TextButton({ open = false }) { Text("Close") } },
            dismissButton = { TextButton({ round++ }) { Text("Try again") } }
        )
    }
}

@Composable
private fun ChallengeContent(
    puzzle: String, problem: Pair<Int, Int>, sequence: String, answer: String,
    practice: Boolean = false, change: (String) -> Unit
) {
    when (val kind = puzzle.substringBefore(':')) {
        "Typed math" -> sequence.toIntOrNull()?.let { TypedMathChallenge(it, answer, change) }
        "Emoji memory" -> sequence.toIntOrNull()?.let { EmojiMemoryChallenge(it, answer, change) }
        "Odd one out" -> OddChallenge(sequence, answer, change)
        "Numbers" -> NumberChallenge(sequence, answer) { change(it) }
        "Smile" -> if (sequence.isNotEmpty() && answer == sequence) Text("Smile detected", color = mint)
            else key(sequence) {
                Text("Smile at the front camera. Detection stays on this device. No photos are saved.")
                SmileChallenge { change(sequence) }
            }
        "Tiles" -> TileChallenge(sequence) { change(sequence) }
        "Walk", "Light", "Shake" -> if (answer.isEmpty()) SensorChallenge(kind, sequence) { change(it) }
            else Text("Completed", color = mint)
        "Dream diary" -> OutlinedTextField(answer, { if (it.length <= 4000) change(it) },
            label = { Text("What do you remember?") }, maxLines = 4,
            supportingText = { Text((if (practice) "Practice" else "Save to dream diary") + " · ${answer.count(Char::isLetterOrDigit)} of 10 letters or digits") })
        "Flags" -> FlagsChallenge(sequence) { change(sequence) }
        "Pairs" -> PairsChallenge(sequence) { change(sequence) }
        "Maze" -> MazeChallenge(sequence) { change(sequence) }
        "Piano" -> PianoChallenge(sequence, answer) { change(it) }
        in scanChallenges -> if (answer.isEmpty()) ScanChallenge(kind, sequence) { change(it) }
            else Text("Matched", color = mint)
        "Sheep" -> SheepChallenge(sequence, answer) { change(it) }
        "Memory" -> MemoryChallenge(sequence, answer) { change(it) }
        "Typing" -> {
            Text("Type these words", color = dim)
            Text(sequence, color = mint, style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(answer, { change(it) }, label = { Text("Your answer") }, singleLine = true)
        }
        "Math" -> OutlinedTextField(answer, { change(it.filter(Char::isDigit).take(3)) },
            label = { Text("${problem.first} + ${problem.second} = ?") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
    }
}

@Composable
private fun MemoryChallenge(sequence: String, answer: String, change: (String) -> Unit) {
    var attempt by rememberSaveable(sequence) { mutableIntStateOf(0) }
    var showing by remember(sequence, attempt) { mutableStateOf(answer.isEmpty()) }
    LaunchedEffect(sequence, attempt) {
        kotlinx.coroutines.delay(4000)
        showing = false
    }
    Text(if (showing) "Remember the order" else "Enter the sequence", color = dim)
    Text(if (showing) sequence.toList().joinToString("  ") else answer.padEnd(sequence.length, '·').toList().joinToString("  "),
        color = mint, style = MaterialTheme.typography.headlineMedium)
    for (row in 0..2) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (n in 1..3) {
                val digit = row * 3 + n
                OutlinedButton({ change(answer + digit) }, modifier = Modifier.weight(1f),
                    enabled = !showing && answer.length < sequence.length) { Text("$digit") }
            }
        }
    }
    TextButton({ change(""); attempt++ }) { Text("Show again") }
}
