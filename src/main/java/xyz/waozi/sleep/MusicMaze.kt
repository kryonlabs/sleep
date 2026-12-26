package xyz.waozi.sleep

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.*
import kotlin.random.Random
import kotlinx.coroutines.delay

internal fun maze(seed: Int): List<Set<Int>> {
    val random = Random(seed)
    val paths = List(25) { mutableSetOf<Int>() }
    fun visit(n: Int) {
        for (next in listOf(n - 1, n + 1, n - 5, n + 5).shuffled(random)) {
            if (next !in paths.indices || paths[next].isNotEmpty() || abs(next % 5 - n % 5) > 1) continue
            paths[n].add(next)
            paths[next].add(n)
            visit(next)
        }
    }
    visit(0)
    return paths
}

@Composable
internal fun MazeChallenge(token: String, done: () -> Unit) = Column {
    val paths = remember(token) { maze(token.toInt()) }
    var position by rememberSaveable(token) { mutableIntStateOf(0) }
    Text(if (position == 24) "You reached the exit" else "Move the dot to the gold exit")
    Canvas(Modifier.size(190.dp).semantics { contentDescription = "Row ${position / 5 + 1}, column ${position % 5 + 1}. Exit at row 5, column 5." }) {
        val unit = size.minDimension / 5
        fun corner(n: Int) = Offset(n % 5 * unit, n / 5 * unit)
        val right = Offset(unit, 0f)
        val down = Offset(0f, unit)
        for (n in paths.indices) {
            val p = corner(n)
            if (n < 5) drawLine(lilac, p, p + right, 4f)
            if (n % 5 == 0) drawLine(lilac, p, p + down, 4f)
            if (n + 1 !in paths[n]) drawLine(lilac, p + right, p + right + down, 4f)
            if (n + 5 !in paths[n]) drawLine(lilac, p + down, p + right + down, 4f)
        }
        drawCircle(Color(0xffffdfad), unit * .32f, corner(24) + (down + right) / 2f)
        drawCircle(mint, unit * .22f, corner(position) + (down + right) / 2f)
    }
    Row(Modifier.fillMaxWidth()) {
        for ((step, arrow) in listOf(-1 to "←", -5 to "↑", 5 to "↓", 1 to "→")) {
            OutlinedButton({
                position += step
                if (position == 24) done()
            }, enabled = position != 24 && position + step in paths[position], modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(0.dp)) { Text(arrow, style = MaterialTheme.typography.titleLarge) }
        }
    }
}

private const val rate = 22050
internal fun pianoNote(key: Int): ShortArray {
    val frequency = 261.6256 * 2.0.pow(listOf(0, 2, 4, 5, 7, 9, 11)[key] / 12.0)
    return ShortArray(rate / 4) { i ->
        val t = i.toDouble() / rate
        val phase = 2 * PI * frequency * t
        val envelope = min(1.0, t * 250) * exp(-12 * t) * min(1.0, (.25 - t) * 100)
        ((sin(phase) + .32 * sin(2 * phase) + .12 * sin(3 * phase)) * 14000 * envelope).toInt().toShort()
    }
}

@Composable
internal fun PianoChallenge(sequence: String, answer: String, change: (String) -> Unit) = Column {
    var replay by remember(sequence) { mutableIntStateOf(0) }
    var playing by remember(sequence) { mutableStateOf(true) }
    var highlight by remember(sequence) { mutableIntStateOf(-1) }
    val player = remember { AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(rate / 4 * 2).build() }
    DisposableEffect(player) { onDispose { player.release() } }
    fun play(key: Int) {
        val note = pianoNote(key)
        if (player.playState == AudioTrack.PLAYSTATE_PLAYING) player.stop()
        player.write(note, 0, note.size)
        player.reloadStaticData()
        player.play()
    }
    LaunchedEffect(sequence, replay) {
        playing = true
        for (digit in sequence) {
            highlight = digit.digitToInt()
            play(highlight)
            delay(470)
            highlight = -1
            delay(130)
        }
        playing = false
    }
    val keys = "CDEFGAB"
    Text(if (playing) "Listen and watch the keys" else "Repeat the melody · ${answer.length} of ${sequence.length}")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        keys.forEachIndexed { i, letter ->
            Button({
                play(i)
                change(if (sequence[answer.length].digitToInt() == i) answer + i else "")
            }, modifier = Modifier.weight(1f).height(84.dp), enabled = !playing && answer != sequence,
                colors = ButtonDefaults.buttonColors(disabledContainerColor = if (highlight == i) mint else dim.copy(alpha = .3f)),
                contentPadding = PaddingValues(0.dp)) { Text(letter.toString()) }
        }
    }
    TextButton({ change(""); replay++ }, enabled = !playing) { Text("Play again") }
}
