package app.xolo.skills

import kotlin.random.Random

/**
 * The games. The app keeps score and the secrets (so the AI can't cheat or forget);
 * the AI only says it in a fun way. Each move returns a note for the AI.
 */
class Games(private val random: Random = Random.Default) {
    var active: GameKind? = null
        private set

    /** The game that's on at [now] (a game nobody played for 5 minutes is over). */
    fun activeAt(now: Long): GameKind? {
        if (active != null && now - lastMoveAt > IDLE_END_MS) active = null
        return active
    }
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

    // Only clear "let's stop" sentences end a game: "does it stop moving?" is a 20-questions question.
    private val stopRe = Regex(
        """\b(?:i give up|give up|no more|i'?m done|i am done|that'?s enough|enough of this|""" +
            """(?:stop|quit|end|exit|finish|cancel|leave)(?: (?:the|this))? game|""" +
            """(?:don'?t|do not) want to play|play anymore|something else|stop playing|""" +
            """i quit|i'?m quitting|can we stop|(?:i )?(?:wanna|want to|would like to|'d like to) stop|let'?s stop|""" +
            """tell me the (?:answer|number)|what(?:'s| is| was) (?:the|your) (?:answer|number|secret(?: thing)?)|just tell me|reveal it)\b""" +
            """|^\W*(?:(?:ok|okay|xolo|nova|um+|let'?s|please)[,\s]+)*(?:stop|quit|end|exit|enough|finish|done)""" +
            """(?:\s+(?:it|now|please|playing|xolo|nova))*\W*$""",
        RegexOption.IGNORE_CASE,
    )
    private val scoreRe = Regex("""\bscore\b|\bwho'?s winning\b""", RegexOption.IGNORE_CASE)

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
        // The first move said counts ("stone" = rock, "scissor" too).
        val theirs = Regex("""\b(rock|stone|paper|scissor)""").find(lower)?.groupValues?.get(1)?.let {
            when (it) { "stone" -> "rock"; "scissor" -> "scissors"; else -> it }
        } ?: return if (scoreRe.containsMatchIn(lower)) {
            "(Rock-paper-scissors score: you $xoloScore, $owner $ownerScore. Tell $owner, then ask for the next move.)"
        } else {
            "(You are playing rock-paper-scissors, but $owner didn't say rock, paper or scissors. " +
                "Answer briefly, then ask for their move. Saying 'stop' ends the game.)"
        }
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
        // "one more guess: 64" → 64
        val n = TimeParse.firstNumber(text.replace(Regex("""\b(?:one more|another|last|1 more)\b""", RegexOption.IGNORE_CASE), " "))
            ?: return "(You are playing guess the number, but $owner didn't say a number. Ask for a guess from 1 to 100.)"
        if (n !in 1..100) {
            return "($owner said $n, but your number is from 1 to 100. Say so playfully and ask for a guess from 1 to 100. That one doesn't count.)"
        }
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
        val names = (ALIASES[word] ?: listOf(Regex.escape(word))).joinToString("|")
        // A guess names it ("is it a car?", "a car!", "I think it's a car"); "is it found in a car?" isn't one.
        val guessed = Regex(
            """(?:\b(?:is it|it'?s|it is|is that|was it|it must be|my guess is|i guess|i think it'?s|you thought of)|^\W*)""" +
                """\s*(?:an? |the |your )?(?:\w+\s+)?(?:$names)s?\b""",
        ).containsMatchIn(lower) && !Regex("""\b(?:than|like|in|on|with|from|of|for|near|under)\s+(?:an? |the )?(?:$names)""").containsMatchIn(lower) &&
            !COMPOUNDS.containsMatchIn(lower) // "a hot dog" is food, not a dog
        if (guessed) {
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
        /** Two-word things that contain a secret word but are something else. */
        val COMPOUNDS = Regex("""\bhot ?dogs?\b|\bsea ?lions?\b|\bcar (?:park|wash|seat)s?\b|\bbook ?(?:shelf|shelves|case|mark)s?\b|\bapple (?:pie|juice)\b|\bcat ?fish\b|\bpine ?apples?\b""")
        /** Other ways speech-to-text or people say the secret thing. */
        val ALIASES = mapOf(
            "bicycle" to listOf("bicycle", "bike", "cycle"),
            "teapot" to listOf("tea ?pot", "kettle"),
            "dinosaur" to listOf("dinosaur", "dino", "t ?rex"),
            "butterfly" to listOf("butter ?fly"),
            "pizza" to listOf("pizza"),
            "car" to listOf("car"),
        )
    }
}
