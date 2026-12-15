package app.xolo.routine

import java.time.LocalTime

/** A habit Xolo noticed and wants to check with you before remembering it. */
data class Habit(val key: String, val value: String, val question: String, val fact: String)

/**
 * "You usually start around 9, right?" Xolo asks once about each habit it is fairly sure of
 * (and again only if the habit really changes). A yes saves it as a "noticed" fact.
 */
object Habits {
    /** Enough days before asking. */
    const val MIN_WEEKDAYS = 5
    const val MIN_WEEKEND_DAYS = 3
    /** Ask again only if the time moved this much since the last question. */
    const val CHANGED_MINUTES = 45

    /** The next habit to ask about, or null. [asked]: habit key → the value it had when asked. */
    fun next(r: Routine, owner: String, asked: Map<String, String>): Habit? {
        val candidates = buildList {
            if (r.weekdaysSeen >= MIN_WEEKDAYS) {
                r.weekdayStart?.let { add(time("weekday_start", it, "You usually start around %s on weekdays, right?", "$owner usually starts around %s on weekdays")) }
                r.weekdayEnd?.let { add(time("weekday_end", it, "You usually finish around %s on weekdays, right?", "$owner usually finishes around %s on weekdays")) }
            }
            if (r.weekendDaysSeen >= MIN_WEEKEND_DAYS) {
                r.weekendStart?.let { add(time("weekend_start", it, "At weekends you usually start around %s, right?", "$owner usually starts around %s at weekends")) }
            }
            if (r.weekdaysSeen >= MIN_WEEKDAYS) r.sessionMinutes?.let { m ->
                val spoken = Patterns.spokenMinutes(m)
                add(Habit("session", "$m", "You usually sit for about $spoken at a time, right?", "$owner usually sits for about $spoken at a time"))
            }
        }
        return candidates.firstOrNull { h -> asked[h.key]?.let { changedEnough(h.key, it, h.value) } ?: true }
    }

    private fun time(key: String, t: LocalTime, q: String, f: String): Habit {
        val c = Patterns.clock(t)
        return Habit(key, c, q.format(c), f.format(c))
    }

    private fun changedEnough(key: String, old: String, new: String): Boolean {
        if (key == "session") {
            val o = old.toIntOrNull() ?: return true
            val n = new.toIntOrNull() ?: return true
            return kotlin.math.abs(o - n) >= CHANGED_MINUTES
        }
        val o = parse(old) ?: return true
        val n = parse(new) ?: return true
        return kotlin.math.abs(Patterns.minutesOfDay(o) - Patterns.minutesOfDay(n)) >= CHANGED_MINUTES
    }

    private fun parse(c: String): LocalTime? = runCatching {
        val (h, m) = c.split(":").map { it.toInt() }
        LocalTime.of(h, m)
    }.getOrNull()

    private val yes = Regex(
        """^\W*(?:(?:um+|uh+|oh|well|hmm+)[,\s]+)*(?:yes|yeah|yep|yup|ya|right|correct|exactly|sure|true|that's right|that is right|uh huh|mhm|of course|i do|absolutely|definitely|usually)\b""",
        RegexOption.IGNORE_CASE,
    )
    private val no = Regex(
        """^\W*(?:(?:um+|uh+|oh|well|hmm+)[,\s]+)*(?:no|nope|nah|not really|wrong|not quite|that's not|that is not|i don't|not usually|never|not at all|""" +
            """(?:of course|absolutely|definitely|certainly|usually|probably|really) not)\b""",
        RegexOption.IGNORE_CASE,
    )

    /** true = yes, false = no, null = not an answer. */
    fun answer(text: String): Boolean? = when {
        no.containsMatchIn(text) -> false
        yes.containsMatchIn(text) -> true
        else -> null
    }
}
