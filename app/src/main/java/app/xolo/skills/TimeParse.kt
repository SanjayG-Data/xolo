package app.xolo.skills

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Understands numbers, durations ("5 minutes", "half an hour") and clock times
 * ("7:30 am", "at 7", "half past 6", "tomorrow at 7") in what you said.
 * Pure code (no AI, no Android), so it is exact and unit-tested.
 */
object TimeParse {
    private val units = mapOf(
        "zero" to 0, "oh" to 0, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "thirteen" to 13, "fourteen" to 14, "fifteen" to 15, "sixteen" to 16, "seventeen" to 17,
        "eighteen" to 18, "nineteen" to 19,
    )
    private val tens = mapOf(
        "twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90,
    )

    /** Lower-case, "twenty five" → "25", "a.m." → "am". Words that aren't numbers stay as they are. */
    fun normalize(text: String): String {
        val words = text.lowercase()
            .replace("a.m.", "am").replace("p.m.", "pm")
            .replace(Regex("""(\d)\s*([ap])\.?m\b"""), "$1 $2m")
            .replace("-", " ")
            .split(Regex("""\s+""")).filter { it.isNotEmpty() }
        val out = ArrayList<String>()
        var i = 0
        while (i < words.size) {
            val (word, tail) = splitPunct(words[i])
            val t = tens[word]
            val u = units[word]
            when {
                t != null -> {
                    val next = words.getOrNull(i + 1)?.let { splitPunct(it) }
                    val nu = next?.first?.let { units[it] }
                    if (tail.isEmpty() && nu != null && nu in 1..9) {
                        out += "${t + nu}${next.second}"; i += 2; continue
                    }
                    out += "$t$tail"
                }
                u != null && word != "oh" -> out += "$u$tail"
                else -> out += words[i]
            }
            i++
        }
        return out.joinToString(" ")
    }

    private fun splitPunct(w: String): Pair<String, String> {
        val core = w.trimEnd(',', '.', '!', '?', ';', ':')
        return core to w.substring(core.length)
    }

    /** A duration in what was said, in seconds ("1 hour and 30 minutes" → 5400), or null. */
    fun duration(text: String): Long? {
        val s = normalize(text)
        var total = 0.0
        var found = false
        Regex("""\b(\d+(?:\.\d+)?)\s*(hours?|hrs?|minutes?|mins?|seconds?|secs?)\b""").findAll(s).forEach { m ->
            total += m.groupValues[1].toDouble() * unitSeconds(m.groupValues[2]); found = true
        }
        // "1 and a half hours", "an hour and a half"
        Regex("""\b(\d+)\s+and a half\s+(hours?|minutes?)\b""").findAll(s).forEach { m ->
            total += (m.groupValues[1].toInt() + 0.5) * unitSeconds(m.groupValues[2]); found = true
        }
        if (Regex("""\bhalf an? hour\b""").containsMatchIn(s)) { total += 1800; found = true }
        if (Regex("""\bquarter (?:of an? )?hour\b""").containsMatchIn(s)) { total += 900; found = true }
        Regex("""\ban? (hour|minute|second)\b(?: and a half\b)?""").findAll(s).forEach { m ->
            if (s.substring(maxOf(0, m.range.first - 9), m.range.first).contains("half")) return@forEach
            if (s.substring(maxOf(0, m.range.first - 11), m.range.first).contains("quarter")) return@forEach
            val one = unitSeconds(m.groupValues[1])
            total += if (m.value.endsWith("and a half")) one * 1.5 else one.toDouble()
            found = true
        }
        return if (found && total >= 1) total.toLong() else null
    }

    private fun unitSeconds(unit: String): Long = when {
        unit.startsWith("h") -> 3600
        unit.startsWith("m") -> 60
        else -> 1
    }

    /**
     * A clock time in what was said, as the next moment it happens after [now], or null.
     * Without am/pm, "at 7" means the next 7 o'clock (7:00 or 19:00, whichever comes first),
     * unless "morning" / "evening" / "tonight" / "afternoon" says which.
     */
    fun clockTime(text: String, now: LocalDateTime): LocalDateTime? {
        val s = normalize(text)
        var hour: Int
        var minute = 0
        var ampm: String? = null
        val m1 = Regex("""\b(\d{1,2})(?::|\.|\s)(\d{2})\s*(am|pm)?\b""").find(s)
        val m2 = Regex("""\b(\d{1,2})\s*(am|pm|o'?clock)\b""").find(s)
        val m3 = Regex("""\b(\d{3,4})\s*(am|pm)\b""").find(s)
        val half = Regex("""\bhalf past (\d{1,2})\b""").find(s)
        val qPast = Regex("""\bquarter past (\d{1,2})\b""").find(s)
        val qTo = Regex("""\bquarter to (\d{1,2})\b""").find(s)
        val at = Regex("""\b(?:at|for) (\d{1,2})\b(?!\s*(?:minutes?|mins?|hours?|seconds?))""").find(s)
        when {
            Regex("""\b(noon|midday)\b""").containsMatchIn(s) -> { hour = 12; ampm = "pm" }
            Regex("""\bmidnight\b""").containsMatchIn(s) -> { hour = 0; ampm = "am" }
            half != null -> { hour = half.groupValues[1].toInt(); minute = 30 }
            qPast != null -> { hour = qPast.groupValues[1].toInt(); minute = 15 }
            qTo != null -> { hour = qTo.groupValues[1].toInt() - 1; minute = 45; if (hour < 0) hour = 11 }
            m3 != null -> {
                val v = m3.groupValues[1].toInt(); hour = v / 100; minute = v % 100; ampm = m3.groupValues[2]
            }
            m1 != null && m1.groupValues[2].toInt() < 60 -> {
                hour = m1.groupValues[1].toInt(); minute = m1.groupValues[2].toInt()
                ampm = m1.groupValues[3].ifEmpty { null }
            }
            m2 != null -> { hour = m2.groupValues[1].toInt(); ampm = m2.groupValues[2].takeIf { it == "am" || it == "pm" } }
            at != null -> hour = at.groupValues[1].toInt()
            else -> return null
        }
        if (hour > 23 || minute > 59) return null
        if (ampm == null) {
            when {
                Regex("""\b(morning)\b""").containsMatchIn(s) -> ampm = "am"
                Regex("""\b(evening|tonight|afternoon|night)\b""").containsMatchIn(s) && hour in 1..11 -> ampm = "pm"
            }
        }
        if (ampm != null && hour in 1..12) {
            hour = hour % 12 + if (ampm == "pm") 12 else 0
        }
        val tomorrow = s.contains("tomorrow")
        val base = if (tomorrow) now.toLocalDate().plusDays(1) else now.toLocalDate()
        val time = LocalTime.of(hour, minute)
        if (tomorrow) {
            return base.atTime(time)
        }
        val candidates = buildList {
            add(base.atTime(time))
            if (ampm == null && hour in 1..11) add(base.atTime(LocalTime.of(hour + 12, minute)))
        }.flatMap { listOf(it, it.plusDays(1)) }
        return candidates.filter { it.isAfter(now) }.minOrNull()
    }

    /** "5 minute", "1 hour 30 minute", "45 second": how Xolo names a timer. */
    fun describe(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return buildList {
            if (h > 0) add("$h hour")
            if (m > 0) add("$m minute")
            if (s > 0) add("$s second")
        }.joinToString(" ").ifEmpty { "0 second" }
    }

    /** "7:05", "19:30" */
    fun clock(t: LocalDateTime) = "%d:%02d".format(t.hour, t.minute)

    /** The first whole number in what was said ("forty two" → 42), or null. */
    fun firstNumber(text: String): Int? =
        Regex("""\b(\d{1,6})\b""").find(normalize(text))?.groupValues?.get(1)?.toInt()
}
