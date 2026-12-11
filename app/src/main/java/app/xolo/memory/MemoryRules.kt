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

    fun seen(now: Long): Change? {
        val last = lastSeenAt
        lastSeenAt = now
        if (present) return null
        present = true
        arrivedAt = now
        return Change.Arrived(now, last?.let { ((now - it) / 60_000).toInt() })
    }

    /** The camera is watching again after a pause (privacy, night, covered): don't count the pause as "left". */
    fun resume(now: Long) {
        if (present) lastSeenAt = maxOf(lastSeenAt ?: now, now)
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
        """(?:^|[.!?,]\s*|\b(?:please|can you|could you|will you|and)\s+)remember\s+(?:that\s+)?(.+)""",
        RegexOption.IGNORE_CASE,
    )
    private val notAFact = Regex("""^(?:me|this|it|that|what|when|how|to|if|my name)\b[\s?.!]*$""", RegexOption.IGNORE_CASE)

    /** The thing to remember, already rewritten ("my sister is Priya" → "Sanjay's sister is Priya"), or null. */
    fun extract(said: String, owner: String = PetProfile.OWNER_NAME): String? {
        val m = rememberRe.find(said.trim()) ?: return null
        var what = m.groupValues[1].trim().trimEnd('.', '!', '?', ',').trim()
        // Questions like "do you remember what I said" are not facts.
        if (said.trim().lowercase().let { it.startsWith("do you remember") || it.startsWith("did you remember") }) return null
        if (what.length < 4 || notAFact.matches(what)) return null
        what = what.removePrefix("to ").let { if (it != what) "Remind $owner to $it" else what }
        return toThirdPerson(what, owner).replaceFirstChar { it.uppercase() }
    }

    fun toThirdPerson(text: String, owner: String): String = text
        .replace(Regex("""\bI am\b|\bI'm\b""", RegexOption.IGNORE_CASE), "$owner is")
        .replace(Regex("""\bI was\b""", RegexOption.IGNORE_CASE), "$owner was")
        .replace(Regex("""\bI have\b|\bI've\b""", RegexOption.IGNORE_CASE), "$owner has")
        .replace(Regex("""\bI\b"""), owner)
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
