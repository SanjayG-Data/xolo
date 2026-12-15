package app.xolo.skills

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Understands numbers, durations ("5 minutes", "half an hour") and clock times
 * ("7:30 am", "at 7", "half past 6", "twenty past six", "tomorrow at 7") in what you said.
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

    /** Every number word, for other rules ("in fifteen minutes"). */
    val NUMBER_WORDS: String = (units.keys - "oh" + tens.keys + "hundred").joinToString("|")

    private const val UNIT = """(?:hours?|hrs?|minutes?|mins?|seconds?|secs?)"""

    /** Lower-case, "twenty five" → "25", "a hundred and twenty" → "120", "a.m." → "am". */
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
        // "1 hundred and 20" / "a hundred" → 120 / 100
        return out.joinToString(" ").replace(Regex("""\b(?:(\d)\s+|an?\s+)?hundred(?:\s+(?:and\s+)?(\d{1,2})\b(?!\s*:))?""")) { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 1
            val rest = m.groupValues[2].toIntOrNull() ?: 0
            "${h * 100 + rest}"
        }
    }

    private fun splitPunct(w: String): Pair<String, String> {
        val core = w.trimEnd(',', '.', '!', '?', ';', ':')
        return core to w.substring(core.length)
    }

    /** Longest duration understood (a year); anything longer is a mistake, not a timer. */
    const val MAX_SECONDS = 366L * 24 * 3600

    /** "5 minutes, no wait, 10 minutes": only what comes after the correction counts. */
    private val correction = Regex("""\b(?:no wait|no,? wait|wait no|actually|i mean|sorry|make (?:it|that)|no no|scratch that)\b""", RegexOption.IGNORE_CASE)

    /** A duration in what was said, in seconds ("1 hour and 30 minutes" → 5400), or null. */
    fun duration(text: String): Long? {
        // A correction: use the last part if it has a duration in it.
        correction.findAll(text).lastOrNull()?.let { m ->
            durationRaw(text.substring(m.range.last + 1))?.let { return it }
        }
        return durationRaw(text)
    }

    private fun durationRaw(text: String): Long? {
        // "-5 minutes", "minus 5 minutes": not a real duration.
        if (Regex("""(?:^|[\s(])-\s*\d|\b(?:minus|negative)\s+\S""", RegexOption.IGNORE_CASE).containsMatchIn(text)) return null
        val s = normalize(text)
        var total = 0.0
        var found = false
        // "a couple of minutes" = 2, "a few minutes" = 3
        Regex("""\b(?:a )?(couple|few)(?: of)? (hours?|minutes?|mins?|seconds?|secs?)\b""").findAll(s).forEach { m ->
            total += (if (m.groupValues[1] == "couple") 2 else 3) * unitSeconds(m.groupValues[2]); found = true
        }
        Regex("""\b(\d+(?:\.\d+)?)\s*($UNIT)\b""").findAll(s).forEach { m ->
            total += (m.groupValues[1].toDoubleOrNull() ?: return null) * unitSeconds(m.groupValues[2]); found = true
        }
        // "1 and a half hours", "an hour and a half"
        Regex("""\b(\d+)\s+and a half\s+(hours?|minutes?)\b""").findAll(s).forEach { m ->
            total += (m.groupValues[1].toInt() + 0.5) * unitSeconds(m.groupValues[2]); found = true
        }
        // "half an hour", "half a minute"
        Regex("""\bhalf an? (hour|minute)\b""").findAll(s).forEach { m ->
            total += unitSeconds(m.groupValues[1]) / 2.0; found = true
        }
        if (Regex("""\bquarter (?:of an? )?hour\b""").containsMatchIn(s)) { total += 900; found = true }
        Regex("""\ban? (hour|minute|second)\b(?: and a half\b)?""").findAll(s).forEach { m ->
            if (s.substring(maxOf(0, m.range.first - 9), m.range.first).contains("half")) return@forEach
            if (s.substring(maxOf(0, m.range.first - 11), m.range.first).contains("quarter")) return@forEach
            val one = unitSeconds(m.groupValues[1])
            total += if (m.value.endsWith("and a half")) one * 1.5 else one.toDouble()
            found = true
        }
        // "a minute thirty" (= 1:30), "an hour twenty" (= 1:20): a bare number after the unit is the next smaller unit.
        Regex("""\b(?:an?|\d+)\s+(hours?|hrs?|minutes?|mins?)\s+(?:and\s+)?(\d{1,2})\b(?!\s*(?:$UNIT|and a half|:|\d))""")
            .findAll(s).forEach { m ->
                val n = m.groupValues[2].toInt()
                if (n < 60) total += n * (if (m.groupValues[1].startsWith("h")) 60 else 1)
            }
        return if (found && total >= 1 && total <= MAX_SECONDS) total.toLong() else null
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
     * [wakeUp]: a wake-up alarm, so "6" means 6 in the morning.
     */
    fun clockTime(text: String, now: LocalDateTime, wakeUp: Boolean = false, alarm: Boolean = false): LocalDateTime? {
        val s = normalize(text)
        // "good night" / "good morning" are greetings, not times of day.
        val dayPart = s.replace(Regex("""\bgood ?(?:morning|night|evening|afternoon)\b"""), " ")
        var hour: Int
        var minute = 0
        var ampm: String? = null
        val ap = """(?:\s*(am|pm)\b)?"""
        val m1 = Regex("""\b(\d{1,2})(?::|\.|\s)(\d{2})\s*(am|pm)?\b""").find(s)
        val m2 = Regex("""\b(\d{1,2})\s*(am|pm|o'?clock)\b""").find(s)
        val m3 = Regex("""\b(\d{3,4})\s*(am|pm)\b""").find(s)
        val past = Regex("""\b(half|quarter|\d{1,2})(?: minutes?)? past (\d{1,2})\b$ap""").find(s)
        val to = Regex("""\b(quarter|\d{1,2})(?: minutes?)? to (\d{1,2})\b(?!\s*$UNIT)$ap""").find(s)
        val halfN = Regex("""\bhalf (\d{1,2})\b(?!\s*$UNIT)$ap""").find(s) // "half seven" = 7:30
        val at = Regex("""\b(?:at|for|by) (\d{1,2})\b(?!\s*(?:$UNIT|:|\.\d))""").find(s)
        when {
            Regex("""\b(noon|midday)\b""").containsMatchIn(s) -> { hour = 12; ampm = "pm" }
            Regex("""\bmidnight\b""").containsMatchIn(s) -> { hour = 0; ampm = "am" }
            past != null -> {
                val mm = past.groupValues[1]
                minute = when (mm) { "half" -> 30; "quarter" -> 15; else -> mm.toInt() }
                hour = past.groupValues[2].toInt()
                ampm = past.groupValues[3].ifEmpty { null }
                if (minute > 59) return null
            }
            to != null -> {
                val mm = to.groupValues[1]
                val before = if (mm == "quarter") 15 else mm.toInt()
                if (before !in 1..59) return null
                val h = to.groupValues[2].toInt()
                if (h !in 1..12) return null
                hour = if (h == 1) 12 else h - 1 // "quarter to 1" = 12:45 (noon or midnight, see below)
                minute = 60 - before
                ampm = to.groupValues[3].ifEmpty { null }
                if (ampm != null && h == 12) ampm = if (ampm == "am") "pm" else "am" // "10 to 12 am" = 23:50
            }
            halfN != null -> { hour = halfN.groupValues[1].toInt(); minute = 30; ampm = halfN.groupValues[2].ifEmpty { null } }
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
        if (ampm == null && hour in 1..12) {
            when {
                Regex("""\bmorning\b""").containsMatchIn(dayPart) -> ampm = "am"
                Regex("""\b(evening|tonight|afternoon|night)\b""").containsMatchIn(dayPart) && hour in 1..11 -> ampm = "pm"
                wakeUp && hour in 1..11 -> ampm = "am"
            }
        }
        if (ampm != null && hour in 1..12) {
            hour = hour % 12 + if (ampm == "pm") 12 else 0
        }
        val today = now.toLocalDate()
        // A day was named: "tomorrow", "monday", "on friday".
        val weekday = WEEKDAYS.entries.firstOrNull { (name, _) -> Regex("""\b$name\b""").containsMatchIn(s) }?.value
        if (s.contains("tomorrow") || weekday != null) {
            // Without am/pm: an alarm at 1–11 is in the morning; a reminder at 1–6 is in the afternoon.
            if (ampm == null && hour in 1..6 && !alarm) hour += 12 // "tomorrow at 2" = 14:00; "tomorrow at 7" = 7:00
            val day = if (weekday != null) {
                val d = today.with(java.time.temporal.TemporalAdjusters.nextOrSame(weekday))
                if (d == today && !today.atTime(hour, minute).isAfter(now)) d.plusWeeks(1) else d
            } else if (now.hour < 4) today else today.plusDays(1) // just after midnight, "tomorrow" = the coming morning
            val t = day.atTime(LocalTime.of(hour, minute))
            return if (t.isAfter(now)) t else t.plusDays(1)
        }
        val candidates = buildList {
            add(LocalTime.of(hour, minute))
            if (ampm == null && hour in 1..11) add(LocalTime.of(hour + 12, minute))
            if (ampm == null && hour == 12) add(LocalTime.of(0, minute)) // "12 30" late at night = 00:30
        }.flatMap { listOf(today.atTime(it), today.plusDays(1).atTime(it)) }
        return candidates.filter { it.isAfter(now) }.minOrNull()
    }

    private val WEEKDAYS = linkedMapOf(
        "mondays?" to java.time.DayOfWeek.MONDAY, "tuesdays?" to java.time.DayOfWeek.TUESDAY,
        "wednesdays?" to java.time.DayOfWeek.WEDNESDAY, "thursdays?" to java.time.DayOfWeek.THURSDAY,
        "fridays?" to java.time.DayOfWeek.FRIDAY, "saturdays?" to java.time.DayOfWeek.SATURDAY,
        "sundays?" to java.time.DayOfWeek.SUNDAY,
    )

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
