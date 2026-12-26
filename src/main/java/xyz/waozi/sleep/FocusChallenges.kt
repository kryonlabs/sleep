package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.random.Random

internal data class Equation(val expression: String, val result: Int)

internal fun equation(seed: Int): Equation {
    val random = Random(seed)
    val a = random.nextInt(12, 50)
    val b = random.nextInt(3, 10)
    val c = random.nextInt(2, 8)
    return when (random.nextInt(4)) {
        0 -> Equation("($a + $b) × $c", (a + b) * c)
        1 -> Equation("($a − $b) × $c", (a - b) * c)
        2 -> Equation("$a + ($b × $c)", a + b * c)
        else -> Equation("(${a * c} ÷ $c) − $b", a - b)
    }
}

@Composable
internal fun TypedMathChallenge(seed: Int, answer: String, change: (String) -> Unit) {
    val problem = remember(seed) { equation(seed) }
    Text("${problem.expression} = ?", color = mint, style = MaterialTheme.typography.headlineSmall)
    OutlinedTextField(answer, { input ->
        if (input.length <= 3 && input.all(Char::isDigit)) {
            change(input.map(Char::digitToInt).joinToString(""))
        }
    },
        label = { Text("Enter the result") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

internal data class EmojiBoard(val symbols: List<String>, val targets: List<Int>)

internal fun emojiBoard(seed: Int): EmojiBoard {
    val random = Random(seed)
    val symbols = listOf("🍎", "🐱", "🚗", "🌙", "🎈", "🐟", "⚽", "🌻", "🎁")
    return EmojiBoard(symbols.shuffled(random), symbols.indices.shuffled(random).take(3))
}

internal fun emojiSolution(seed: Int) = "$seed:" + emojiBoard(seed).targets.joinToString("")

@Composable
internal fun EmojiMemoryChallenge(seed: Int, answer: String, change: (String) -> Unit) {
    val board = remember(seed) { emojiBoard(seed) }
    val path = answer.substringAfter(':', "")
    var studying by rememberSaveable(seed) { mutableStateOf(path.isEmpty()) }
    var missed by rememberSaveable(seed) { mutableStateOf(false) }
    val target = board.targets.getOrNull(path.length)
    Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(when {
            target == null -> "All three found"
            missed -> "Try again · Remember the positions"
            studying -> "Remember the positions"
            else -> "Find ${board.symbols[target]} · ${path.length + 1} of 3"
        }, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = mint)
        for (row in 0..2) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (cell in row * 3 until row * 3 + 3) {
                val visible = studying || cell.digitToChar() in path
                FilledTonalButton(onClick = {
                    if (cell == target) change("$seed:$path$cell") else {
                        change("")
                        studying = true
                        missed = true
                    }
                }, enabled = !visible && target != null,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp), contentPadding = PaddingValues(4.dp)) {
                    Text(if (visible) board.symbols[cell] else "${cell + 1}", style = MaterialTheme.typography.titleLarge)
                }
            }
        }
        if (target != null) TextButton({
            change("")
            studying = !studying
            missed = false
        }) { Text(if (studying) "Hide emoji" else "Show again") }
    }
}
