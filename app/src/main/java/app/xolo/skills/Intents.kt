package app.xolo.skills

import java.time.LocalDateTime

enum class AlarmKind { TIMER, ALARM, REMINDER }

enum class GameKind(val title: String) {
    RPS("rock-paper-scissors"),
    GUESS("guess the number"),
    TWENTY("20 questions"),
}

/** What a sentence asks Xolo to do (if it's one of the skills). */
sealed interface Intent {
    /** [at] = when it rings; null if you didn't say when (Xolo asks). */
    data class SetAlarm(val kind: AlarmKind, val at: LocalDateTime?, val seconds: Long?, val label: String) : Intent
    /**
     * [kind] null = any kind. [all] = "cancel all my timers" / "cancel everything".
     * [which] = what you said about which one ("the 7 o'clock alarm", "the 5 minute timer"): matched with [matches].
     */
    data class CancelAlarms(val kind: AlarmKind?, val all: Boolean = false, val which: String = "", val last: Boolean = false) : Intent
    data class ListAlarms(val kind: AlarmKind?) : Intent
    data object StopwatchStart : Intent
    data object StopwatchStop : Intent
    data object StopwatchStatus : Intent
    data object GoToSleep : Intent
    data object HowAreYou : Intent
    data class PlayGame(val game: GameKind?) : Intent
}

/**
 * Finds skills in what you said, with plain rules (fast and exact).
 * Add a new skill: a new [Intent], a rule here, and the action in [Skills].
 */
object Intents {
    private fun re(p: String) = Regex(p, RegexOption.IGNORE_CASE)

    /** Little words people put in front of a command ("okay go to sleep", "um, hey Xolo, ..."). */
    private const val FILLER = """(?:please|you can|can you|could you|now|yeah|yes|ok|okay|alright|all right|um+|uh+|hmm+|hey|hi|then|so|well|xolo|nova|buddy|hi nova)"""
    private const val KIND = """(?:timers?|alarms?|reminders?)"""

    private val kindWord = re("""\b(timers?|alarms?|reminders?)\b""")
    // The cancel word must come before the timer/alarm word: "set a timer to turn off the oven" isn't a cancel.
    private val cancel = re(
        """\b(?:cancel|delete|remove|clear|stop|kill|dismiss|turn off|switch off|get rid of|scrap|forget about)\b(?:\s+\S+){0,6}?\s+$KIND\b""" +
            """|\b(?:turn|switch)\s+(?:\S+\s+){0,5}?$KIND\s+off\b|\b$KIND\s+off\b""",
    )
    private val cancelAll = re("""\b(?:cancel|delete|remove|clear|stop)\s+(?:it\s+)?(?:all|everything|them all|all of them)\b""")
    private val allWord = re("""\b(?:all|every|everything|both)\b""")
    private val listQuestion = re(
        """^\W*(?:$FILLER[,\s]+)*(?:what|what's|which|when|when's|any|list|show|tell me|read)\b""" +
            """|\b(?:do i have|have i got|is there|are there|how many|anything set)\b""",
    )
    private val timeLeft = re("""\bhow (much|long)\b.*\b(left|remaining|to go)\b""")
    /** "how long until my alarm", "how much longer on the timer", "is my alarm set", "did you set the alarm". */
    private val status = re(
        """\bhow (?:much|long)\b.{0,25}\b(?:until|till|before|longer)\b|^\W*(?:$FILLER[,\s]+)*(?:is|are|did you set|have you set)\s+(?:my|the|an?|any)\s+$KIND\b(?:\s+(?:set|on|still on|running|going))?\W*$""",
    )
    /** "cancel it", "never mind, cancel that": the one just set. */
    private val cancelIt = re(
        """^\W*(?:(?:$FILLER|never ?mind|nevermind|oh|actually|wait|no)[,\s]+)*(?:cancel|delete|remove|scrap|undo|forget)\s+(?:it|that|this|that one|this one)\W*$""",
    )
    /** "don't set an alarm", "no need to start a timer". */
    private val dontSet = re("""\b(?:don'?t|do not|no need to|never mind|nevermind)\b.{0,12}\b(?:set|start|make|add|create)\b""")
    /** "the alarm I just set", "the last one": the newest. */
    private val newest = re("""\b(?:just set|i (?:just )?set|you (?:just )?set|last|latest|newest|most recent|recent)\b""")
    private val startsWithSet = re("""^\W*(?:$FILLER[,\s]+)*(?:set|start|make|create|add|put|wake me|remind me)\b""")
    private val setVerb = re("""\b(?:set|start|make|create|add|put|need|want|give me|schedule|new)\b""")
    private val timer = re("""\btimer\b""")
    private val remind = re(
        """\bremind me\b|\b(?:set|add|make|create|schedule|new|put)\s+(?:me\s+)?(?:a|an|another|one more)?\s*reminder\b""" +
            """|(?:^|[,.!?]\s*|\b$FILLER\s+|\band\s+)remember to\b|\bdon'?t (?:let me )?forget to\b""",
    )
    private val remindQuestion = re("""\bremind me\s+(?:what|how|who|where|why|which|whose|of|again what)\b""")
    private val wakeMe = re("""\bwake me\b""")
    private val alarm = re("""\balarm\b""")
    private val stopwatch = re("""\bstop ?watch\b""")
    private val sleep = re(
        """(?:^|[,.!?]\s*|\b$FILLER\s+)(?:go (?:back )?to sleep|go to bed|sleep now|take a nap|have a nap)\b""" +
            """|^\W*(?:$FILLER[,\s]+)*(?:it'?s |its )?(?:time (?:to|for) (?:sleep|bed)|bed ?time)\W*$""" +
            """|^\W*(?:$FILLER[,\s]+)*good ?night\b""",
    )
    private val howAreYou = re(
        """\bhow(?: are|'re| r) (?:you|u)(?:\s+(?:doing|feeling|today|now|xolo|nova|buddy|friend|my friend))*\s*(?:[?.!,]|$)""" +
            """|\bhow(?: are)? (?:you|u) doing\b|\bhow do you feel\b(?!\s+(?:about|when|if|like))|\bhow('s| is) it going\b|\bare you (ok|okay|alright)\b|\bhow are things\b""",
    )
    private val play = re("""\b(play|let's play|lets play|wanna play|want to play)\b""")
    private val rps = re("""\b(?:rock|stone)\b.*\bpaper\b|\bpaper\b.*\bscissors?\b""")
    private val guess = re("""\bguess(?:ing)? (?:the |a |my )?number\b|\bnumber (?:guessing )?game\b|\bguessing game\b""")
    private val twenty = re("""\b(20|twenty) questions\b""")
    // The play word starts the sentence or follows "let's / can we / want to": "is it used to play games?" isn't a request.
    private val aGame = re(
        """(?:^\W*(?:$FILLER[,\s]+)*|\b(?:let'?s|lets|can we|could we|shall we|want to|wanna|do you want to)\s+)play\b.{0,25}?\b(?:a game|some game|any game|games|something|with me|with you)\b""" +
            """|^\W*(?:$FILLER[,\s]+)*(?:do you )?(?:wanna|want to) play\W*$""",
    )

    /** "my alarm is set for 7", "the timer went off": talking about one, not asking for one. */
    private val aboutOne = re("""^\W*(?:$FILLER[,\s]+)*(?:my|the|your|that) $KIND (?:is|was|went|has|had|did|didn'?t|rang|goes|keeps)\b""")

    fun find(text: String, now: LocalDateTime = LocalDateTime.now()): Intent? {
        val s = text.trim()
        val kind = kindWord.find(s)?.let { kindOf(it.value) }
        if (aboutOne.containsMatchIn(s)) return null

        if (cancelAll.containsMatchIn(s)) return Intent.CancelAlarms(kind, all = true)
        if (cancelIt.containsMatchIn(s)) return Intent.CancelAlarms(null, last = true)
        if (kind != null && cancel.containsMatchIn(s)) {
            val which = whichPart(s)
            return if (newest.containsMatchIn(which)) Intent.CancelAlarms(kind, last = true)
            else Intent.CancelAlarms(kind, all = allWord.containsMatchIn(s), which = which)
        }
        if (kind != null && (status.containsMatchIn(s) || listQuestion.containsMatchIn(s) && !startsWithSet.containsMatchIn(s)) ||
            timeLeft.containsMatchIn(s)
        ) {
            return Intent.ListAlarms(kind)
        }
        if (kind != null && dontSet.containsMatchIn(s)) return null
        if (stopwatch.containsMatchIn(s)) {
            val rest = s.replace(stopwatch, "")
            return when {
                re("""\b(stop|end|pause|finish|reset|clear)\b""").containsMatchIn(rest) -> Intent.StopwatchStop
                re("""\b(start|begin|go|run|set)\b""").containsMatchIn(rest) -> Intent.StopwatchStart
                else -> Intent.StopwatchStatus
            }
        }
        if (remind.containsMatchIn(s)) {
            // "set a timer for 5 minutes and remind me to stir" = a reminder in 5 minutes.
            val sec = durationFromNow(s) ?: if (timer.containsMatchIn(s)) TimeParse.duration(s) else null
            val at = sec?.let { now.plusSeconds(it) } ?: TimeParse.clockTime(s, now)
            if (at == null && remindQuestion.containsMatchIn(s)) return null // "remind me what my sister's name is"
            return Intent.SetAlarm(AlarmKind.REMINDER, at, sec, reminderLabel(s))
        }
        if (timer.containsMatchIn(s)) {
            val sec = TimeParse.duration(s)?.takeIf { it <= MAX_TIMER_SECONDS } // longer: Xolo asks again
            // "the timer was loud" is just talk: a timer needs a length or a "set" word.
            if (sec == null && !setVerb.containsMatchIn(s) && TimeParse.duration(s) == null) return null
            return Intent.SetAlarm(AlarmKind.TIMER, sec?.let { now.plusSeconds(it) }, sec, "")
        }
        val wake = wakeMe.containsMatchIn(s)
        if (wake || alarm.containsMatchIn(s)) {
            val clock = TimeParse.clockTime(s, now, wakeUp = wake, alarm = true)
            // "set an alarm for 20 minutes" means 20 minutes from now (when there's no clock time).
            val sec = durationFromNow(s) ?: if (clock == null) TimeParse.duration(s) else null
            val at = sec?.let { now.plusSeconds(it) } ?: clock
            // "my alarm didn't go off" is just talk: an alarm needs a time or a "set" word.
            if (!wake && at == null && !setVerb.containsMatchIn(s)) return null
            return Intent.SetAlarm(AlarmKind.ALARM, at, sec, if (wake) "wake up" else "")
        }
        if (sleep.containsMatchIn(s)) return Intent.GoToSleep
        if (howAreYou.containsMatchIn(s)) return Intent.HowAreYou
        return when {
            rps.containsMatchIn(s) -> Intent.PlayGame(GameKind.RPS)
            twenty.containsMatchIn(s) -> Intent.PlayGame(GameKind.TWENTY)
            // "I guess the number is 40" is a guess, not a new game.
            guess.containsMatchIn(s) && !re("""\bnumber (?:is|was)\b|\d""").containsMatchIn(TimeParse.normalize(s)) ->
                Intent.PlayGame(GameKind.GUESS)
            aGame.containsMatchIn(s) -> Intent.PlayGame(null)
            else -> null
        }
    }

    /**
     * After Xolo asked "how long?" / "what time?": the answer alone ("five minutes", "at 7", "six thirty").
     * Returns the finished request, or null if the answer has no time in it.
     */
    fun fill(kind: AlarmKind, label: String, text: String, now: LocalDateTime = LocalDateTime.now()): Intent.SetAlarm? {
        val s = text.trim()
        val sec = durationFromNow(s) ?: TimeParse.duration(s)
            // "how long?" → "um, 10": a bare number for a timer means minutes
            ?: if (kind == AlarmKind.TIMER) bareNumber(s)?.takeIf { it in 1..999 }?.let { it * 60L } else null
        if (kind == AlarmKind.TIMER) return sec?.takeIf { it <= MAX_TIMER_SECONDS }?.let { Intent.SetAlarm(kind, now.plusSeconds(it), it, label) }
        if (sec != null) return Intent.SetAlarm(kind, now.plusSeconds(sec), sec, label)
        val wake = label == "wake up"
        val isAlarm = kind == AlarmKind.ALARM
        val at = TimeParse.clockTime(s, now, wake, isAlarm)
            // just a number: "six", "6 30", "um, 7"
            ?: TimeParse.normalize(stripFiller(s)).takeIf { re("""^\W*\d{1,2}(?:[ :.]\d{2})?\W*$""").matches(it) }
                ?.let { TimeParse.clockTime("at ${it.trim().trimEnd('.', '!', '?')}", now, wake, isAlarm) }
        return at?.let { Intent.SetAlarm(kind, it, null, label) }
    }

    /** The longest timer (a day); for longer, set an alarm or a reminder. */
    const val MAX_TIMER_SECONDS = 24L * 3600

    private val fillerStart = re("""^\W*(?:$FILLER[,\s]+)+""")
    private fun stripFiller(s: String) = s.replace(fillerStart, "")

    /** "um, 10" → 10 (only a number, nothing else). */
    private fun bareNumber(s: String): Long? =
        re("""^\W*(\d{1,3})\W*$""").find(TimeParse.normalize(stripFiller(s)))?.groupValues?.get(1)?.toLongOrNull()

    /**
     * Does a stored timer/alarm/reminder match what you said about it ("the 7 o'clock alarm", "the 5 minute timer",
     * "the reminder about mom")? With nothing said, everything matches.
     */
    fun matches(which: String, kind: AlarmKind, at: LocalDateTime, seconds: Long?, label: String, now: LocalDateTime): Boolean {
        if (which.isBlank()) return true
        val w = which.lowercase()
        // Parts of the day and days: "my morning alarm", "tomorrow's alarm", "tonight's reminder".
        when {
            Regex("""\bmorning\b""").containsMatchIn(w) && at.hour in 4..11 -> return true
            Regex("""\bafternoon\b""").containsMatchIn(w) && at.hour in 12..17 -> return true
            Regex("""\b(?:evening|tonight)""").containsMatchIn(w) && at.hour in 17..23 -> return true
            Regex("""\btomorrow""").containsMatchIn(w) && at.toLocalDate() == now.toLocalDate().plusDays(1) -> return true
            Regex("""\btoday""").containsMatchIn(w) && at.toLocalDate() == now.toLocalDate() -> return true
        }
        val sec = TimeParse.duration(which)
        if (kind == AlarmKind.TIMER && sec != null) return seconds == sec
        val clock = TimeParse.clockTime(which, now) ?: TimeParse.clockTime("at $which", now)
        if (clock != null && kind != AlarmKind.TIMER) {
            return clock.minute == at.minute && (clock.hour % 12 == at.hour % 12)
        }
        if (Regex("""\b(?:morning|afternoon|evening|tonight|tomorrow|today)""").containsMatchIn(w)) return false
        val words = which.lowercase().split(Regex("""\W+""")).filter { it.length > 2 && it !in SMALL_WORDS }
        if (words.isEmpty()) return true
        val l = label.lowercase()
        return words.any { Regex("""\b${Regex.escape(it)}""").containsMatchIn(l) }
    }

    private val SMALL_WORDS = setOf(
        "the", "my", "for", "and", "about", "that", "one", "please", "can", "you", "cancel", "delete", "remove",
        "clear", "stop", "turn", "off", "switch", "timer", "timers", "alarm", "alarms", "reminder", "reminders", "xolo",
        "nova", "okay", "set", "get", "rid", "kill", "dismiss", "scrap", "forget",
    )

    /** "cancel the reminder about mom" → "about mom"; "delete my 7 o'clock alarm" → "my 7 o'clock". */
    private fun whichPart(s: String): String =
        s.replace(re("""^.*?\b(?:cancel|delete|remove|clear|stop|kill|dismiss|turn off|switch off|get rid of|scrap|forget about)\b"""), "")
            // "cancel the alarm and set a new one for 8": the new request is not part of "which".
            .replace(re("""\s*,?\s*\b(?:and|then)\s+(?:please\s+)?(?:set|make|start|add|create|put)\b.*$"""), "")
            .replace(re("""\b(?:the|all|every|both|please|my|it|that|this|now|turn|switch|off|$KIND)\b"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim().trimEnd('.', '!', '?').trim()

    private fun kindOf(word: String): AlarmKind = when {
        word.startsWith("timer", true) -> AlarmKind.TIMER
        word.startsWith("alarm", true) -> AlarmKind.ALARM
        else -> AlarmKind.REMINDER
    }

    /** "in 20 minutes" / "2 hours from now" → seconds (so "at 7" isn't read as one). */
    private fun durationFromNow(s: String): Long? {
        re("""\b(?:in|after)\s+(.+)""").find(s)?.let { m -> TimeParse.duration(m.groupValues[1])?.let { return it } }
        re("""^(.*)\bfrom now\b""").find(s)?.let { m -> return TimeParse.duration(m.groupValues[1]) }
        return null
    }

    private val NUM = """(?:\d+|${TimeParse.NUMBER_WORDS})"""
    private val N = """(?:an?|half(?: an?)?|a few|a couple of|$NUM)"""

    /** "remind me to call mom at 6" → "call mom"; "remind me in 10 minutes to check the oven" → "check the oven". */
    fun reminderLabel(s: String): String {
        val m = re("""\b(?:remind me|reminder|remember|forget)\b.*?\b(?:to|that|about|of)\s+(.+)""").find(s) ?: return ""
        return m.groupValues[1]
            .replace(re("""\s+(?:in|after)\s+$N(?:[\s-]+$N)?\s+(?:and a half\s+)?(?:hours?|hrs?|minutes?|mins?|seconds?|secs?)\b.*$"""), "")
            .replace(re("""\s+(?:in|after)\s+half an hour\b.*$"""), "")
            .replace(re("""\s+(?:at|by|around)\s+(?:\d|$NUM\b|noon|midnight|midday|half|quarter).*$"""), "")
            .replace(re("""\s+(?:tomorrow|tonight|today|this (?:morning|evening|afternoon))\b.*$"""), "")
            .replace(re("""\s+$N\s+(?:hours?|minutes?)\s+from now\b.*$"""), "")
            .trim().trimEnd('.', '!', '?', ',')
    }
}
