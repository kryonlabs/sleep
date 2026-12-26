package xyz.waozi.sleep

import org.junit.Assert.*
import org.junit.Test

class MusicMazeTest {
    @Test fun everyMazeHasOneConnectedPathToEachCell() {
        repeat(200) { seed ->
            val graph = maze(seed)
            assertEquals(graph, maze(seed))
            val visited = mutableSetOf<Int>()
            fun visit(cell: Int) {
                if (!visited.add(cell)) return
                for (next in graph[cell]) {
                    assertTrue(cell in graph[next])
                    assertEquals(1, kotlin.math.abs(cell / 5 - next / 5) + kotlin.math.abs(cell % 5 - next % 5))
                    visit(next)
                }
            }
            visit(0)
            assertEquals(25, visited.size)
            assertEquals(48, graph.sumOf { it.size })
        }
    }

    @Test fun keysIncreaseInPitch() {
        val counts = (0..6).map { key ->
            val samples = pianoNote(key)
            (1 until samples.size).count { samples[it] > 0 && samples[it-1] <= 0 }
        }
        assertTrue(counts.zipWithNext().all { (a, b) -> b > a })
    }
}
