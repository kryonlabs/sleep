package xyz.waozi.sleep

internal fun challengeSum() = (12..69).random() to (11..29).random()

internal fun challengeSequence(puzzle: String) = when (puzzle.substringBefore(':')) {
    "Shake", "Light", "Maze", "Flags", "Pairs", "Walk", "Tiles" -> kotlin.random.Random.nextInt().toString()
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
    "Numbers" -> solvedNumbers(sequence, answer)
    "Dream diary" -> validDream(answer)
    else -> sequence.isNotEmpty() && sequence == answer
}
