package xyz.waozi.sleep

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

@Composable
internal fun SheepChallenge(sequence: String, answer: String, change: (String) -> Unit) = Column {
    var missed by rememberSaveable(sequence) { mutableStateOf(false) }
    if (sequence.isEmpty()) return@Column
    if (answer == sequence) {
        Text("All three sheep are awake", color = mint)
        return@Column
    }
    val target = sequence[answer.length].digitToInt()
    val face = MaterialTheme.colorScheme.background
    Text("Tap the sleeping sheep · ${answer.length + 1} of 3", color = mint)
    Text(if (missed) "That one’s awake. Try again." else "Look for closed eyes.", color = dim)
    repeat(3) { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { col ->
                val cell = row * 3 + col
                val sleeping = cell == target
                OutlinedButton(onClick = {
                    missed = !sleeping
                    change(if (sleeping) answer + cell else "")
                }, modifier = Modifier.weight(1f).height(64.dp).semantics {
                    contentDescription = if (sleeping) "Sleeping sheep" else "Awake sheep"
                }, contentPadding = PaddingValues(4.dp)) {
                    Canvas(Modifier.size(50.dp)) {
                        val u = size.minDimension / 50f
                        fun at(x: Int, y: Int) = Offset(x * u, y * u)
                        for (x in listOf(17, 33)) drawLine(lilac, at(x, 35), at(x, 43), 4*u, StrokeCap.Round)
                        for (x in listOf(13, 25, 37)) {
                            drawCircle(Color.White, 10*u, at(x, 22))
                            drawCircle(Color.White, 9*u, at(x, 30))
                        }
                        drawCircle(face, 13*u, at(25, 24))
                        for (x in listOf(10, 40)) drawCircle(lilac, 4*u, at(x, 20))
                        for (x in listOf(20, 30)) {
                            if (sleeping) drawLine(Color.White, at(x-3, 24), at(x+3, 24), 2*u, StrokeCap.Round)
                            else drawCircle(Color.White, 3*u, at(x, 23))
                        }
                        drawCircle(lilac, 2*u, at(25, 30))
                        for (x in listOf(19, 25, 31)) drawCircle(Color.White, 5*u, at(x, 12))
                    }
                }
            }
        }
    }
}
