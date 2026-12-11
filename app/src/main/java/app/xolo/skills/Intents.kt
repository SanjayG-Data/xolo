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
    data class CancelAlarms(val kind: AlarmKind?) : Intent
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

    private val kindWord = re("""\b(timers?|alarms?|reminders?)\b""")
    private val cancel = re("""\b(cancel|delete|remove|turn off|switch off|clear|stop)\b""")
    private val list = re("""\b(what|which|any|list|show|how many|do i have|is there|are there)\b""")
    private val timeLeft = re("""\bhow (much|long)\b.*\b(left|remaining|to go)\b""")
    private val timer = re("""\btimer\b""")
    private val remind = re("""\bremind me\b""")
    private val alarm = re("""\b(alarm|wake me)\b""")
    private val stopwatch = re("""\bstop ?watch\b""")
    private val sleep = re(
        """(?:^|[,.!?]\s*|\b(?:please|you can|can you|now|yeah|yes|ok|okay|then|so|xolo|nova|buddy)\s+)""" +
            """(?:go (?:back )?to sleep|go to bed|sleep now|take a nap|have a nap)\b|^\s*good ?night\b""",
    )
    private val howAreYou = re("""\bhow (are|r) (you|u)\b|\bhow do you feel\b|\bhow('s| is) it going\b|\bare you (ok|okay|alright)\b|\bhow are things\b""")
    private val play = re("""\b(play|let's play|lets play|wanna play|want to play|start)\b""")
    private val rps = re("""\brock\b.*\bpaper\b|\bpaper\b.*\bscissors?\b|\brock paper\b""")
    private val guess = re("""\bguess(ing)? (the |a |my )?number\b|\bnumber (guessing )?game\b""")
    private val twenty = re("""\b(20|twenty) questions\b""")
    private val aGame = re("""\b(a game|some game|any game|games|something|with me)\b""")

    fun find(text: String, now: LocalDateTime = LocalDateTime.now()): Intent? {
        val s = text.trim()
        val kind = kindWord.find(s)?.let { kindOf(it.value) }

        if (kind != null && cancel.containsMatchIn(s)) return Intent.CancelAlarms(kind)
        if (kind != null && list.containsMatchIn(s) || timeLeft.containsMatchIn(s)) return Intent.ListAlarms(kind)
        if (timer.containsMatchIn(s)) {
            val sec = TimeParse.duration(s)
            return Intent.SetAlarm(AlarmKind.TIMER, sec?.let { now.plusSeconds(it) }, sec, "")
        }
        if (remind.containsMatchIn(s)) {
            val sec = durationAfterIn(s)
            val at = sec?.let { now.plusSeconds(it) } ?: TimeParse.clockTime(s, now)
            return Intent.SetAlarm(AlarmKind.REMINDER, at, sec, reminderLabel(s))
        }
        if (alarm.containsMatchIn(s)) {
            val sec = durationAfterIn(s)
            val at = sec?.let { now.plusSeconds(it) } ?: TimeParse.clockTime(s, now)
            val label = if (re("""\bwake me\b""").containsMatchIn(s)) "wake up" else ""
            return Intent.SetAlarm(AlarmKind.ALARM, at, sec, label)
        }
        if (stopwatch.containsMatchIn(s)) {
            return when {
                re("""\b(stop|end|pause|finish)\b(?! ?watch)""").containsMatchIn(s.replace(stopwatch, "")) -> Intent.StopwatchStop
                re("""\b(start|begin|go|run|set)\b""").containsMatchIn(s) -> Intent.StopwatchStart
                else -> Intent.StopwatchStatus
            }
        }
        if (sleep.containsMatchIn(s)) return Intent.GoToSleep
        if (howAreYou.containsMatchIn(s)) return Intent.HowAreYou
        if (play.containsMatchIn(s) || twenty.containsMatchIn(s) || guess.containsMatchIn(s)) {
            when {
                rps.containsMatchIn(s) -> return Intent.PlayGame(GameKind.RPS)
                guess.containsMatchIn(s) -> return Intent.PlayGame(GameKind.GUESS)
                twenty.containsMatchIn(s) -> return Intent.PlayGame(GameKind.TWENTY)
                play.containsMatchIn(s) && aGame.containsMatchIn(s) -> return Intent.PlayGame(null)
            }
        }
        return null
    }

    private fun kindOf(word: String): AlarmKind = when {
        word.startsWith("timer", true) -> AlarmKind.TIMER
        word.startsWith("alarm", true) -> AlarmKind.ALARM
        else -> AlarmKind.REMINDER
    }

    /** "in 20 minutes" → 1200 s (only a duration after "in", so "at 7" isn't read as one). */
    private fun durationAfterIn(s: String): Long? {
        val m = re("""\b(?:in|after)\s+(.+)""").find(s) ?: return null
        return TimeParse.duration(m.groupValues[1])
    }

    /** "remind me to call mom at 6" → "call mom". */
    fun reminderLabel(s: String): String {
        val m = re("""\bremind me\s+(?:to|that|about)\s+(.+)""").find(s) ?: return ""
        return m.groupValues[1]
            .replace(re("""\s+(?:in|after)\s+(?:an?|\d+|one|two|three|four|five|ten|twenty|thirty|half)\b.*$"""), "")
            .replace(re("""\s+(?:at|by|tomorrow|tonight|this)\b.*$"""), "")
            .trim().trimEnd('.', '!', '?', ',')
    }
}
