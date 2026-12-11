package app.xolo.skills

import kotlin.random.Random

/**
 * The games. The app keeps score and the secrets (so the AI can't cheat or forget);
 * the AI only says it in a fun way. Each move returns a note for the AI.
 */
class Games(private val random: Random = Random.Default) {
    var active: GameKind? = null
        private set
    private var lastMoveAt = 0L

    // rock-paper-scissors
    private var xoloScore = 0
    private var ownerScore = 0
    // guess the number
    private var secretNumber = 0
    private var guesses = 0
    // 20 questions
    private var secretThing = ""
    private var questions = 0

    private val stopRe = Regex("""\b(stop|quit|end|enough|no more|exit|finish|i give up|give up)\b""", RegexOption.IGNORE_CASE)

    /** Starts [game]; returns the note for the AI. */
    fun start(game: GameKind, owner: String, now: Long): String {
        active = game
        lastMoveAt = now
        return when (game) {
            GameKind.RPS -> {
                xoloScore = 0; ownerScore = 0
                "(Game started: rock-paper-scissors. Ask $owner to say rock, paper or scissors. " +
                    "You pick your move only after $owner says theirs, so it's fair.)"
            }
            GameKind.GUESS -> {
                secretNumber = random.nextInt(1, 101); guesses = 0
                "(Game started: guess the number. You secretly picked a number from 1 to 100. " +
                    "Never say it. Ask $owner for a first guess.)"
            }
            GameKind.TWENTY -> {
                secretThing = THINGS[random.nextInt(THINGS.size)]; questions = 0
                "(Game started: 20 questions. You secretly thought of: $secretThing. Never say it unless " +
                    "$owner guesses it. Tell $owner you have thought of something and they can ask up to 20 yes-or-no questions.)"
            }
        }
    }

    /** While a game is on: handles a move and returns the note for the AI, or null if the game ended long ago. */
    fun move(text: String, owner: String, now: Long): String? {
        val game = active ?: return null
        if (now - lastMoveAt > IDLE_END_MS) { active = null; return null }
        lastMoveAt = now
        val lower = text.lowercase()
        if (stopRe.containsMatchIn(lower)) {
            active = null
            return when (game) {
                GameKind.RPS -> "(The rock-paper-scissors game ended. Final score: you $xoloScore, $owner $ownerScore. Say goodbye to the game.)"
                GameKind.GUESS -> "(The guessing game ended. Your secret number was $secretNumber: tell $owner.)"
                GameKind.TWENTY -> "(The 20 questions game ended. Your secret thing was: $secretThing. Tell $owner.)"
            }
        }
        return when (game) {
            GameKind.RPS -> rps(lower, owner)
            GameKind.GUESS -> guess(text, owner)
            GameKind.TWENTY -> twenty(lower, owner)
        }
    }

    private fun rps(lower: String, owner: String): String {
        val theirs = MOVES.firstOrNull { Regex("""\b${it.removeSuffix("s")}""").containsMatchIn(lower) } // "scissor" too
            ?: return "(You are playing rock-paper-scissors, but $owner didn't say rock, paper or scissors. " +
                "Answer briefly, then ask for their move. Say 'stop' ends the game.)"
        val mine = MOVES[random.nextInt(3)]
        val result = when {
            theirs == mine -> "a draw"
            BEATS[theirs] == mine -> { ownerScore++; "$owner wins this round" }
            else -> { xoloScore++; "you win this round" }
        }
        return "(Rock-paper-scissors: $owner chose $theirs, you chose $mine: $result. " +
            "Score: you $xoloScore, $owner $ownerScore. Say both moves and the result, then ask for the next move.)"
    }

    private fun guess(text: String, owner: String): String {
        val n = TimeParse.firstNumber(text)
            ?: return "(You are playing guess the number, but $owner didn't say a number. Ask for a guess from 1 to 100.)"
        guesses++
        return when {
            n == secretNumber -> {
                active = null
                "($owner guessed your number $secretNumber in $guesses tries! Celebrate. The game is over.)"
            }
            n < secretNumber -> "($owner guessed $n. Your secret number is higher. Say 'higher' in a fun way. Guess number $guesses.)"
            else -> "($owner guessed $n. Your secret number is lower. Say 'lower' in a fun way. Guess number $guesses.)"
        }
    }

    private fun twenty(lower: String, owner: String): String {
        val word = secretThing.substringAfter(' ') // "a banana" → "banana"
        if (Regex("""\b${Regex.escape(word)}s?\b""").containsMatchIn(lower)) {
            active = null
            return "($owner guessed it: your secret thing was $secretThing! Celebrate. The game is over.)"
        }
        questions++
        if (questions > 20) {
            active = null
            return "(That was more than 20 questions. $owner didn't guess it. Reveal: it was $secretThing. The game is over.)"
        }
        return "(20 questions: your secret thing is $secretThing. This is question $questions of 20. " +
            "Answer $owner's question about it truthfully with yes, no or sometimes, in one short playful sentence. " +
            "Never say the secret word.)"
    }

    private companion object {
        const val IDLE_END_MS = 5 * 60_000L
        val MOVES = listOf("rock", "paper", "scissors")
        val BEATS = mapOf("rock" to "scissors", "paper" to "rock", "scissors" to "paper")
        val THINGS = listOf(
            "a banana", "a cat", "an elephant", "a bicycle", "a pizza", "a penguin", "a guitar", "an umbrella",
            "a rainbow", "a dinosaur", "a robot", "a pencil", "a butterfly", "a rocket", "a teapot", "an apple",
            "a dog", "a giraffe", "a clock", "a balloon", "a lion", "a mango", "a car", "a book",
        )
    }
}
