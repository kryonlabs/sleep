package xyz.waozi.sleep

internal val challengeGroups = linkedMapOf(
    "Focus" to listOf("Math", "Memory", "Numbers", "Odd one out", "Typing"),
    "Games" to listOf("Sheep", "Maze", "Piano", "Flags", "Pairs", "Tiles"),
    "Get moving" to listOf("Walk", "Shake", "Light", "QR", "NFC"),
    "Reflection" to listOf("Dream diary")
)

internal fun challengeSum() = (12..69).random() to (11..29).random()

internal fun challengeSequence(puzzle: String) = when (puzzle.substringBefore(':')) {
    "Shake", "Light", "Maze", "Flags", "Pairs", "Walk", "Tiles" -> kotlin.random.Random.nextInt().toString()
    "Odd one out" -> oddGrid()
    "Numbers" -> newNumberGrid()
    "Piano" -> List(5) { (0..6).random() }.joinToString("")
    "QR", "NFC" -> puzzle.substringAfter(':', "")
    "Sheep" -> (0..8).shuffled().take(3).joinToString("")
    "Memory" -> (1..9).shuffled().take(5).joinToString("")
    "Typing" -> listOf("rise", "sun", "light", "awake", "dawn", "sky", "morning").shuffled().take(3).joinToString(" ")
    else -> ""
}

internal fun challengeSolved(
    puzzle: String, problem: Pair<Int, Int>, sequence: String, answer: String,
    numericAnswer: Int? = answer.toIntOrNull()
): Boolean = when (puzzle) {
    "Math" -> numericAnswer == problem.first + problem.second
    "Odd one out" -> oddAnswer(sequence, answer)
    "Numbers" -> solvedNumbers(sequence, answer)
    "Dream diary" -> validDream(answer)
    else -> sequence.isNotEmpty() && sequence == answer
}
