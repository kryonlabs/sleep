package xyz.waozi.sleep

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import java.util.UUID

private const val DIGITS = "123456789"

internal fun newNumberGrid(): String {
    var board: String
    do {
        board = DIGITS.toList().shuffled().joinToString("")
    } while (board == DIGITS)
    return "${UUID.randomUUID()}:$board"
}

// Answers carry the ring ID and zero-based cell positions, never just the displayed numbers.
private fun numberPath(grid: String, answer: String): String? {
    val id = grid.substringBefore(':')
    val board = grid.substringAfter(':', "")
    if (id.isBlank() || board.length != 9 || !DIGITS.all { it in board }) return null
    if (!answer.startsWith("$id:")) return null
    val path = answer.substringAfter(':')
    if (path.length > 9) return null
    return path.takeIf {
        path.indices.all { i -> path[i] in '0'..'8' && board[path[i] - '0'] == DIGITS[i] }
    }
}

internal fun solvedNumbers(grid: String, answer: String) = numberPath(grid, answer)?.length == 9

internal fun tapNumber(grid: String, answer: String, cell: Int): String {
    if (cell !in 0..8) return ""
    val path = numberPath(grid, answer).orEmpty()
    val next = "${grid.substringBefore(':')}:$path$cell"
    return if (numberPath(grid, next) != null) next else ""
}

@Composable
internal fun NumberChallenge(grid: String, answer: String, change: (String) -> Unit) {
    val board = grid.substringAfter(':', "")
    if (board.length != 9) return
    val count = numberPath(grid, answer).orEmpty().length
    var missed by rememberSaveable(grid) { mutableStateOf(false) }
    Column(
        Modifier.widthIn(max = 360.dp).fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            when {
                count == 9 -> "All 9 complete"
                missed -> "Try again · Start with 1"
                else -> "Tap ${count + 1} of 9"
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = if (missed) MaterialTheme.colorScheme.error else mint,
            style = MaterialTheme.typography.titleMedium,
        )
        LinearProgressIndicator(progress = { count / 9f }, modifier = Modifier.fillMaxWidth(), color = mint)
        for (row in 0..2) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (cell in row * 3 until row * 3 + 3) {
                    val digit = board[cell]
                    val done = digit.digitToInt() <= count
                    FilledTonalButton(
                        onClick = {
                            val next = tapNumber(grid, answer, cell)
                            missed = next.isEmpty()
                            change(next)
                        },
                        enabled = !done,
                        modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics {
                            if (done) stateDescription = "Completed"
                        },
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(4.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            disabledContainerColor = mint.copy(alpha = .12f),
                            disabledContentColor = mint,
                        ),
                    ) {
                        Text(if (done) "✓ $digit" else "$digit", style = MaterialTheme.typography.titleLarge)
                    }
                }
            }
        }
    }
}
