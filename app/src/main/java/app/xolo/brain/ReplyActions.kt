package app.xolo.brain

import app.xolo.memory.FactText
import app.xolo.skills.GameKind

/**
 * Notes the AI adds at the end of a reply for the app, in square brackets:
 *  - `[remember: Sanjay's favourite colour is orange]`: the AI decided this is worth keeping.
 *  - `[play: rock-paper-scissors]`: the AI starts a game (the app keeps the score and the secrets).
 *  - `[look]`: the AI needs to see ("what colour are my glasses?"): the app takes one photo and
 *    shows it to the AI, which then answers. The photo is kept in memory only.
 *
 * The AI decides; the app checks each note before acting on it (see [FactText.checkAiFact]).
 * The notes are never spoken: [EmotionTag.parse] removes everything in square brackets.
 * Pure logic, unit-tested.
 */
object ReplyActions {
    sealed interface Action {
        data class Remember(val fact: String) : Action
        data class Play(val game: GameKind) : Action
        data object Look : Action
    }

    private val actionTag = Regex("""\[\s*(remember|play)\s*:\s*([^\[\]]{1,400})]""", RegexOption.IGNORE_CASE)
    private val lookTag = Regex("""\[\s*look(?:ing)?(?:\s*:[^\[\]]{0,100})?\s*]""", RegexOption.IGNORE_CASE)

    fun find(raw: String, owner: String = PetProfile.OWNER_NAME): List<Action> =
        (if (lookTag.containsMatchIn(raw)) listOf<Action>(Action.Look) else emptyList()) +
        actionTag.findAll(raw).mapNotNull { m ->
            val what = m.groupValues[2].trim()
            when (m.groupValues[1].lowercase()) {
                "remember" -> FactText.checkAiFact(what, owner)?.let { Action.Remember(it) }
                else -> gameOf(what)?.let { Action.Play(it) }
            }
        }.distinct().toList()

    /**
     * The AI decides when to look, but a small model copies `[look]` into later replies ("what is
     * SQL?" got a photo in the 17 December test). So a look is only taken when the words asked
     * about something to see. Pure logic, unit-tested.
     */
    private val seeingWords = Regex(
        """\b(?:see|seeing|saw|look|looking|looks|watch|wear|wearing|wore|hold|holding|fingers?|colou?rs?|glasses|""" +
            """shirt|t-shirt|clothes|dress|hat|hair|beard|face|smile|smiling|show|picture|photo|camera|eyes|""" +
            """room|desk|table|behind me|in my hand|in front of you|how do i look|what is this|what's this|""" +
            """what am i|who is|how many)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun asksToSee(said: String): Boolean = seeingWords.containsMatchIn(said)

    fun gameOf(name: String): GameKind? {
        val s = name.lowercase()
        return when {
            "rock" in s || "scissor" in s || s.trim() == "rps" -> GameKind.RPS
            "20" in s || "twenty" in s || "question" in s -> GameKind.TWENTY
            "guess" in s || "number" in s -> GameKind.GUESS
            else -> null
        }
    }
}

/**
 * The one-line note Xolo writes about each conversation goes into later conversations, so a line
 * that isn't really about the chat ("I will write that note now.") must not be kept.
 */
object ChatNote {
    private val talkVerb = Regex(
        """\b(?:asked|talked|told|said|shared|chatted|wanted|played|set|mentioned|discussed|wondered|greeted|requested)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun isGood(line: String, owner: String = PetProfile.OWNER_NAME): Boolean {
        val s = line.trim()
        if (s.length < 10) return false
        // Written by Xolo about itself ("I will…", "Sure, here is…"), not about the chat.
        if (Regex("""^(?:i\b|i'|sure\b|okay\b|ok\b|here\b|note\b)""", RegexOption.IGNORE_CASE).containsMatchIn(s)) return false
        return s.contains(owner, ignoreCase = true) && talkVerb.containsMatchIn(s)
    }
}
