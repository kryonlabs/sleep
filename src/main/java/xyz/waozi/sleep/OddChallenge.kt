package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.util.UUID

private val pairs = listOf("68", "MW", "EF", "PQ", "35", "HN")

internal fun oddGrid(): String {
    val positions = (0..8).shuffled().take(3).joinToString("")
    return "${UUID.randomUUID()}:$positions"
}

internal fun oddAnswer(grid: String, answer: String): Boolean {
    val id = grid.substringBefore(':')
    val positions = grid.substringAfter(':', "")
    return id.isNotBlank() && positions.length == 3 && positions.toSet().size == 3 &&
        positions.all { it in '0'..'8' } && answer == "$id/taps:$positions"
}

@Composable
internal fun OddChallenge(grid: String, answer: String, change: (String) -> Unit) {
    val positions = grid.substringAfter(':', "")
    if (positions.length != 3) return
    val path = answer.substringAfter("/taps:", "").takeIf { positions.startsWith(it) }.orEmpty()
    var missed by rememberSaveable(grid) { mutableStateOf(false) }
    if (oddAnswer(grid, answer)) {
        Text("All 3 complete", color = mint)
        return
    }
    val round = path.length.coerceAtMost(2)
    val pair = pairs[Math.floorMod(grid.hashCode() + round, pairs.size)]
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (missed) "Try again · Find the different symbol" else "Find the different symbol · ${round + 1} of 3",
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium)
        repeat(3) { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { column ->
                    val cell = (row * 3 + column).digitToChar()
                    val odd = positions[round] == cell
                    FilledTonalButton({
                        missed = !odd
                        change(if (odd) "${grid.substringBefore(':')}/taps:$path$cell" else "")
                    }, Modifier.weight(1f).heightIn(min = 56.dp), contentPadding = PaddingValues(4.dp)) {
                        Text(pair[if (odd) 1 else 0].toString(), style = MaterialTheme.typography.headlineSmall)
                    }
                }
            }
        }
    }
}
