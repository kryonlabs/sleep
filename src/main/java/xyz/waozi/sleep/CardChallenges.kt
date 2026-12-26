package xyz.waozi.sleep

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.random.Random
import kotlinx.coroutines.delay

internal data class Flag(val country: String, val stripes: String, val vertical: Boolean = false)
private val flags = listOf(Flag("Italy", "GWR", true), Flag("France", "BWR", true),
    Flag("Ireland", "GWO", true), Flag("Belgium", "KYR", true), Flag("Germany", "KRY"),
    Flag("Netherlands", "RWB"), Flag("Austria", "RWR"), Flag("Hungary", "RWG"),
    Flag("Bulgaria", "WGR"), Flag("Estonia", "BKW"), Flag("Romania", "BYR", true), Flag("Lithuania", "YGR"))
private val inks = mapOf('G' to Color(0xff00834b), 'W' to Color.White, 'R' to Color(0xffd71e32),
    'O' to Color(0xffff883e), 'B' to Color(0xff1449a2), 'K' to Color.Black, 'Y' to Color(0xffffce24))

internal fun flagRounds(seed: Int): List<Pair<Flag, List<String>>> {
    val random = Random(seed)
    return flags.shuffled(random).take(3).map { flag ->
        val others = flags.filter { it != flag }.shuffled(random).take(3)
        flag to (others + flag).map { it.country }.shuffled(random)
    }
}

@Composable
internal fun FlagsChallenge(sequence: String, solved: () -> Unit) {
    val seed = sequence.toIntOrNull() ?: return
    val rounds = remember(seed) { flagRounds(seed) }
    var round by rememberSaveable(seed) { mutableIntStateOf(0) }
    var wrong by rememberSaveable(seed) { mutableStateOf(false) }
    if (round == rounds.size) { Text("Three flags identified", color = mint); return }
    val (flag, choices) = rounds[round]
    Text(if (wrong) "Try again" else "Which country? · ${round + 1} of 3")
    val description = flag.stripes.map { when (it) {
        'G' -> "green"; 'W' -> "white"; 'R' -> "red"; 'O' -> "orange"; 'B' -> "blue"; 'K' -> "black"; else -> "yellow"
    } }.joinToString()
    val size = Modifier.size(144.dp, 96.dp).semantics {
        contentDescription = (if (flag.vertical) "Vertical" else "Horizontal") + " stripes: $description"
    }
    if (flag.vertical) Row(size) {
        for (ink in flag.stripes) Box(Modifier.weight(1f).fillMaxHeight().background(inks.getValue(ink)))
    } else Column(size) {
        for (ink in flag.stripes) Box(Modifier.weight(1f).fillMaxWidth().background(inks.getValue(ink)))
    }
    for (name in choices) OutlinedButton({
        wrong = name != flag.country
        if (!wrong && ++round == rounds.size) solved()
    }, Modifier.fillMaxWidth()) { Text(name) }
}

internal fun pairDeck(seed: Int) = "★☀♥♫★☀♥♫".toList().shuffled(Random(seed))

@Composable
internal fun PairsChallenge(sequence: String, solved: () -> Unit) {
    val seed = sequence.toIntOrNull() ?: return
    val deck = remember(seed) { pairDeck(seed) }
    var found by rememberSaveable(seed) { mutableIntStateOf(0) }
    var first by rememberSaveable(seed) { mutableIntStateOf(-1) }
    var missed by rememberSaveable(seed) { mutableIntStateOf(-1) }
    LaunchedEffect(seed, missed) {
        if (missed >= 0) { delay(900); first = -1; missed = -1 }
    }
    Text("Find the pairs · ${found.countOneBits() / 2} of 4")
    for (row in 0..1) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for (i in row * 4 until row * 4 + 4) {
            val visible = found and (1 shl i) != 0 || i == first || i == missed
            OutlinedButton({
                when {
                    first == -1 -> first = i
                    deck[first] != deck[i] -> missed = i
                    else -> {
                        found = found or (1 shl first) or (1 shl i)
                        first = -1
                        if (found == 255) solved()
                    }
                }
            }, modifier = Modifier.weight(1f).height(58.dp), contentPadding = PaddingValues(0.dp),
                enabled = !visible && missed == -1) {
                Text(if (visible) deck[i].toString() else (i + 1).toString(), style = MaterialTheme.typography.titleLarge,
                    color = if (visible) mint else MaterialTheme.colorScheme.primary)
            }
        }
    }
}

internal const val orderedTiles = "12345678 "

internal fun slide(board: String, cell: Int): String {
    val gap = board.indexOf(' ')
    if (cell !in board.indices || kotlin.math.abs(cell % 3 - gap % 3) + kotlin.math.abs(cell / 3 - gap / 3) != 1) return board
    return board.toCharArray().apply { this[gap] = this[cell]; this[cell] = ' ' }.concatToString()
}

internal fun shuffledTiles(seed: Int): String {
    val random = Random(seed)
    var current = orderedTiles
    var previous = ""
    repeat(9) {
        val options = current.indices.map { slide(current, it) }.filter { it != current && it != previous }
        previous = current
        current = options.random(random)
    }
    return current
}

@Composable
internal fun TileChallenge(sequence: String, solved: () -> Unit) {
    val seed = sequence.toIntOrNull() ?: return
    var board by rememberSaveable(seed) { mutableStateOf(shuffledTiles(seed)) }
    Text(if (board == orderedTiles) "Puzzle complete" else "Slide the tiles into order from 1 to 8")
    for (row in 0..2) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (cell in row * 3 until row * 3 + 3) {
            if (board[cell] == ' ') Spacer(Modifier.weight(1f))
            else OutlinedButton({
                board = slide(board, cell)
                if (board == orderedTiles) solved()
            }, Modifier.weight(1f).height(56.dp), enabled = board != orderedTiles && slide(board, cell) != board) {
                Text(board[cell].toString(), color = mint, style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    if (board != orderedTiles) TextButton({ board = shuffledTiles(seed) }) { Text("Start over") }
}
