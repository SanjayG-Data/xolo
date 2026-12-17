package app.xolo.memory

import app.xolo.brain.PetProfile

/**
 * Turns "a face is there" moments into arrive / leave events (times in ms, wall clock).
 * You count as gone after [leaveAfterMs] without being seen, so a quick look away or a
 * missed frame is not a "leave". Pure logic, unit-tested.
 */
class PresenceTracker(private val leaveAfterMs: Long = 5 * 60_000L) {
    sealed interface Change {
        data class Arrived(val at: Long, val awayMinutes: Int?) : Change
        /** [at] = when you were last seen; [minutes] = how long you stayed. */
        data class Left(val at: Long, val minutes: Int) : Change
    }

    var present = false
        private set
    var lastSeenAt: Long? = null
        private set
    private var arrivedAt = 0L

    /** When you sat down (wall-clock ms), while you are here; null when away. */
    val sittingSince: Long? get() = if (present) arrivedAt else null

    fun seen(now: Long): Change? {
        val last = lastSeenAt
        lastSeenAt = now
        if (present) return null
        present = true
        arrivedAt = now
        return Change.Arrived(now, last?.let { ((now - it) / 60_000).toInt() })
    }

    /**
     * The camera is watching again after a pause (privacy, night, covered). A short pause doesn't count as
     * "left"; after a long one you count as gone since you were last really seen (so the stay isn't stretched).
     */
    fun resume(now: Long): Change? {
        val last = lastSeenAt ?: return null
        if (!present) return null
        if (now - last < leaveAfterMs) { lastSeenAt = now; return null }
        present = false
        return Change.Left(last, ((last - arrivedAt) / 60_000).toInt())
    }

    fun tick(now: Long): Change? {
        val last = lastSeenAt ?: return null
        if (!present || now - last < leaveAfterMs) return null
        present = false
        return Change.Left(last, ((last - arrivedAt) / 60_000).toInt())
    }

    /** Minutes since you were last seen: 0 while you are here, null if never seen. */
    fun minutesSinceSeen(now: Long): Int? {
        val last = lastSeenAt ?: return null
        return if (present) 0 else ((now - last) / 60_000).toInt()
    }
}

/** Finds "remember that …" in what you said, and turns it into a fact about you. */
object FactText {
    private val rememberRe = Regex(
        """(?:^|[.!?,]\s*|\b(?:please|can you|could you|will you|and|also|okay|ok|hey|so|now|um+|xolo|nova|you to)\s+)""" +
            """(?:remember|don'?t forget)[,:\s]+(?:that\s+)?(.+)""",
        RegexOption.IGNORE_CASE,
    )
    private val notAFact = Regex("""^(?:me|this|it|that|what|when|how|to|if|my name)\b[\s?.!]*$""", RegexOption.IGNORE_CASE)
    /** "remember what my sister's name is", "remember when we went to Goa": questions or memories, not facts. */
    private val question = Regex("""^(?:what|when|where|who|whom|whose|why|how|which|whether|if)\b""", RegexOption.IGNORE_CASE)

    /**
     * A fact found in [said]: [text] is rewritten for the memory, [start] is where "remember" begins,
     * [rest] is a request that came after it ("… and set a timer for 5 minutes"), for the skills.
     */
    data class Found(val text: String, val start: Int, val rest: String = "")

    /** Longest fact kept (facts go into every message, so they stay short). */
    const val MAX_CHARS = 300

    /** Facts must not try to change how Xolo behaves (they are added to every message). */
    private val instructions = Regex(
        """[\[\]{}<>]|\b(?:ignore|disregard|forget)\b.{0,25}\b(?:instructions?|rules?|prompt|previous|above|everything)\b|""" +
            """\bsystem prompt\b|\byou (?:must|have to|should always|are now|will now)\b|\bnew (?:rules?|instructions?)\b""",
        RegexOption.IGNORE_CASE,
    )
    /** A verb, so "my birthday" alone ("can you remember my birthday?") isn't taken as a fact. */
    private val hasVerb = Regex(
        """\b(?:is|are|was|were|am|be|been|has|have|had|will|can|could|does|do|did|likes?|loves?|hates?|lives?|works?|wants?|needs?|prefers?)\b|'s\b|'re\b|'m\b|'ve\b|\w+(?:ed|es)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** "… and set a timer …": where a new request starts inside a fact. */
    private val andThen = Regex(
        """\s*[,;]?\s+(?:and|then|also|and then|and also)\s+(?=(?:please\s+)?(?:set|start|wake|remind|cancel|stop|play|turn|delete|go to sleep)\b)""",
        RegexOption.IGNORE_CASE,
    )

    /** The thing to remember, already rewritten ("my sister is Priya" → "Sanjay's sister is Priya"), or null. */
    fun extract(said: String, owner: String = PetProfile.OWNER_NAME): String? = find(said, owner)?.text

    fun find(input: String, owner: String = PetProfile.OWNER_NAME): Found? {
        val said = input.replace('\u2019', '\'').replace('\u2018', '\'') // curly apostrophes from keyboards
        val m = rememberRe.find(said) ?: return null
        val all = m.groupValues[1]
        val cut = andThen.find(all)
        val rest = cut?.let { all.substring(it.range.last + 1).trim() }.orEmpty()
        val what = (if (cut != null) all.substring(0, cut.range.first) else all).trim().trimEnd('.', '!', '?', ',').trim()
        // Questions like "do you remember what I said" are not facts.
        if (said.trim().lowercase().let { it.startsWith("do you remember") || it.startsWith("did you remember") }) return null
        val saidThat = Regex("""(?:remember|forget)[,\s]+that\b""", RegexOption.IGNORE_CASE).containsMatchIn(m.value)
        if (!saidThat && question.containsMatchIn(what)) return null
        // "can you remember my birthday?": a question, not a fact (no "that", and a "?" or no verb).
        if (!saidThat && (said.trim().endsWith("?") || !hasVerb.containsMatchIn(what))) return null
        if (what.length > MAX_CHARS || instructions.containsMatchIn(what)) return null
        // "Remember to call mom at 6" is a reminder (a skill), not a fact.
        if (what.startsWith("to ", ignoreCase = true)) return null
        if (what.length < 4 || notAFact.matches(what)) return null
        return Found(toThirdPerson(what, owner).replaceFirstChar { it.uppercase() }, m.range.first, rest)
    }

    /**
     * A fact the AI chose to save (`[remember: …]`, see ReplyActions): the same safety checks as a
     * "remember that …" fact. Returns the fact to save, or null if it must not be saved.
     */
    fun checkAiFact(text: String, owner: String = PetProfile.OWNER_NAME): String? {
        val what = text.replace('’', '\'').replace('‘', '\'').trim().trimEnd('.', '!', ',').trim()
        if (what.length < 4 || what.length > MAX_CHARS || instructions.containsMatchIn(what)) return null
        if (question.containsMatchIn(what) || what.endsWith("?") || !hasVerb.containsMatchIn(what)) return null
        if (notAFact.matches(what)) return null
        return toThirdPerson(what, owner).replaceFirstChar { it.uppercase() }
    }

    /** "I like" → "Sanjay likes": everyday verbs after "I" get their -s. */
    private val iVerb = Regex(
        """\bI (like|love|hate|want|need|prefer|enjoy|live|work|study|play|eat|drink|speak|own|use|know|think|feel|wake|sleep|go|do|watch|teach|wish|miss|drive|run|walk|read|write|cook|take|get|make|keep|believe|support|collect|listen|start|finish)\b""",
        RegexOption.IGNORE_CASE,
    )

    private fun thirdPersonVerb(v: String): String {
        val l = v.lowercase()
        return when {
            l == "go" || l == "do" -> l + "es"
            l.endsWith("ch") || l.endsWith("sh") || l.endsWith("ss") -> l + "es"
            l.endsWith("y") && l.length > 2 && l[l.length - 2] !in "aeiou" -> l.dropLast(1) + "ies"
            else -> l + "s"
        }
    }

    fun toThirdPerson(text: String, owner: String): String = text
        .replace(iVerb) { m -> "$owner ${thirdPersonVerb(m.groupValues[1])}" }
        .replace(Regex("""\bI am\b|\bI'm\b""", RegexOption.IGNORE_CASE), "$owner is")
        .replace(Regex("""\bI was\b""", RegexOption.IGNORE_CASE), "$owner was")
        .replace(Regex("""\bI have\b|\bI've\b""", RegexOption.IGNORE_CASE), "$owner has")
        .replace(Regex("""\bI\b""", RegexOption.IGNORE_CASE), owner) // speech-to-text often writes "i"
        .replace(Regex("""\bmy\b""", RegexOption.IGNORE_CASE), "$owner's")
        .replace(Regex("""\bmine\b""", RegexOption.IGNORE_CASE), "$owner's")
        .replace(Regex("""\bme\b""", RegexOption.IGNORE_CASE), owner)
        .replace(Regex("""\bmyself\b""", RegexOption.IGNORE_CASE), owner)
}

/** "today 14:05", "yesterday 09:30", "Mon 9 Dec 18:00" — for the prompt and the memory screen. */
object WhenLabel {
    fun of(at: Long, now: Long = System.currentTimeMillis(), zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
        val t = java.time.Instant.ofEpochMilli(at).atZone(zone)
        val today = java.time.Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val time = "%02d:%02d".format(t.hour, t.minute)
        return when (t.toLocalDate()) {
            today -> "today $time"
            today.minusDays(1) -> "yesterday $time"
            else -> t.format(java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.ENGLISH)) + " $time"
        }
    }
}
