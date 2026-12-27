package xyz.waozi.sleep

internal val scanChallenges = listOf("QR", "Barcode", "NFC")

internal fun needsPairing(puzzle: String) =
    puzzle.substringBefore(':') in scanChallenges && puzzle.substringAfter(':', "").isEmpty()

internal val challengeGroups = linkedMapOf(
    "Focus" to listOf("Math", "Typed math", "Memory", "Emoji memory", "Numbers", "Odd one out", "Typing"),
    "Games" to listOf("Sheep", "Maze", "Piano", "Flags", "Pairs", "Tiles"),
    "Get moving" to (listOf("Walk", "Shake", "Light", "Smile") + scanChallenges),
    "Reflection" to listOf("Dream diary")
)

internal fun challengeSum() = (12..69).random() to (11..29).random()

internal fun challengeSequence(puzzle: String) = when (puzzle.substringBefore(':')) {
    "Typed math", "Emoji memory", "Shake", "Light", "Maze", "Flags", "Pairs", "Walk", "Tiles" -> kotlin.random.Random.nextInt().toString()
    "Smile" -> java.util.UUID.randomUUID().toString()
    "Odd one out" -> oddGrid()
    "Numbers" -> newNumberGrid()
    "Piano" -> List(5) { (0..6).random() }.joinToString("")
    in scanChallenges -> puzzle.substringAfter(':', "")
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
    "Typed math" -> sequence.toIntOrNull()?.let { equation(it).result.toString() == answer } == true
    "Emoji memory" -> sequence.toIntOrNull()?.let { emojiSolution(it) == answer } == true
    "Odd one out" -> oddAnswer(sequence, answer)
    "Numbers" -> solvedNumbers(sequence, answer)
    "Dream diary" -> validDream(answer)
    else -> sequence.isNotEmpty() && sequence == answer
}
