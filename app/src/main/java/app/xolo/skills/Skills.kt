package app.xolo.skills

import android.content.Context
import app.xolo.brain.Behaviors
import app.xolo.brain.ChatController
import app.xolo.brain.Emotion
import app.xolo.brain.PetBrain
import app.xolo.brain.PetProfile
import app.xolo.brain.PetState
import app.xolo.debug.DeviceStats
import app.xolo.debug.XoloLog
import app.xolo.memory.Memory
import app.xolo.memory.StoredAlarm
import app.xolo.speech.Chime
import app.xolo.speech.Speaker
import app.xolo.system.SystemAlarms
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * What a skill did: [note] tells the AI what happened (it words the reply in Xolo's voice);
 * [plain] is said directly if the brain isn't loaded; [after] runs once the reply was spoken.
 */
data class SkillOutcome(
    val note: String,
    val plain: String,
    val after: (suspend () -> Unit)? = null,
    /** No follow-up listening afterwards (e.g. "go to sleep"). */
    val endsConversation: Boolean = false,
)

/**
 * Offline skills: timers, alarms, reminders, stopwatch, games, "go to sleep", "how are you".
 * The app does the work (exact and reliable); the AI only says it nicely.
 * Timers and alarms ring while Xolo is on screen (Phase 6 makes them ring in the background too).
 */
class Skills(
    private val scope: CoroutineScope,
    context: Context,
    private val brain: PetBrain,
    private val chat: ChatController,
    private val speaker: Speaker,
    private val memory: Memory,
    private val chime: Chime,
    private val behaviors: Behaviors,
) {
    private val appContext = context.applicationContext
    private val games = Games()
    private var stopwatchStart: Long? = null
    @Volatile private var alarms: List<StoredAlarm> = emptyList()
    @Volatile private var ringing: StoredAlarm? = null
        set(value) { field = value; _isRinging.value = value != null }
    private val _isRinging = MutableStateFlow(false)
    /** True while a timer, alarm or reminder rings (the screen then shows over the lock screen). */
    val isRinging: StateFlow<Boolean> = _isRinging.asStateFlow()
    /** What was stopped last and when: "Xolo, stop the timer" stops the ringing (the wake phrase already did). */
    @Volatile private var stopped: StoredAlarm? = null
    @Volatile private var stoppedAt = 0L
    private val missed = ArrayList<StoredAlarm>()
    private var missedJob: Job? = null
    private var seenChanges = -1
    /** Xolo asked "how long?" / "what time?" for this; the next answer fills it in. */
    @Volatile private var asking: Intent.SetAlarm? = null
    @Volatile private var askedAt = 0L
    /** Xolo asked "which one?" to cancel; the next answer ("the 5 minute one", "all of them") picks it. */
    @Volatile private var askingWhich: AlarmKind? = null
    @Volatile private var askingWhichAny = false
    @Volatile private var askedWhichAt = 0L

    private val _status = MutableStateFlow("")
    /** For the debug panel: what's set, running or ringing. */
    val status: StateFlow<String> = _status.asStateFlow()

    private val stopRe = Regex("""\b(stop|ok|okay|enough|quiet|thanks|thank you|i'?m up|i'?m awake|got it|shut up|be quiet|silence|alright|pause)\b""", RegexOption.IGNORE_CASE)
    private val snoozeRe = Regex("""\b(snooze|(?:\w+ )?more minutes?|a bit longer|later)\b""", RegexOption.IGNORE_CASE)
    private val allRe = Regex("""\b(all|both|everything|all of them|every one)\b""", RegexOption.IGNORE_CASE)
    private val noneRe = Regex("""^\W*(?:no|none|nope|never ?mind|nevermind|keep (?:them|it|both|all)|leave (?:them|it))\b""", RegexOption.IGNORE_CASE)

    private val stopVerb = Regex("""\b(stop|dismiss|silence|shut|turn (it )?off|switch (it )?off)\b""", RegexOption.IGNORE_CASE)

    init {
        scope.launch {
            while (true) {
                try {
                    // Reload after any change (set, cancel, "forget everything", restore).
                    memory.changes.value.let { if (it != seenChanges) { seenChanges = it; reload() } }
                    checkAlarms()
                    updateStatus()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    XoloLog.e(TAG, "alarm check failed", e) // keep going: one bad moment mustn't stop all alarms
                }
                delay(1_000)
            }
        }
    }

    private val owner get() = PetProfile.OWNER_NAME

    // ---- Called by the chat for every message ----

    suspend fun handle(text: String): SkillOutcome? {
        val now = LocalDateTime.now()
        val nowMs = System.currentTimeMillis()
        // The answer to "how long?" / "what time?" ("five minutes", "at 7").
        val asked = asking?.takeIf { nowMs - askedAt < ASK_WINDOW_MS }
        asking = null
        val whichPending = nowMs - askedWhichAt < ASK_WINDOW_MS && (askingWhich != null || askingWhichAny)
        val whichKind = askingWhich
        askingWhich = null; askingWhichAny = false
        val found = Intents.find(text, now)
        // The answer to "which one?": "the 5 minute one", "the 7 o'clock", "all of them", "never mind".
        if (found == null && whichPending) {
            if (noneRe.containsMatchIn(text)) return SkillOutcome("(Nothing was cancelled. Say okay.)", "Okay, I'll keep them.")
            return cancel(Intent.CancelAlarms(whichKind, all = allRe.containsMatchIn(text), which = text.trim()), now)
        }
        val intent = found ?: asked?.let { Intents.fill(it.kind, it.label, text, now) }
        // "Stop" / "stop the timer" while it rings (or just after the wake phrase stopped it).
        val stopping = ringing ?: stopped?.takeIf { nowMs - stoppedAt < JUST_STOPPED_MS }
        // "Snooze" / "five more minutes" while an alarm rings (or just after the wake phrase stopped it).
        val ringingNow = stopping
        if (ringingNow != null && snoozeRe.containsMatchIn(text) && intent !is Intent.SetAlarm) {
            dismissAlarm()
            stopped = null
            val sec = TimeParse.duration(text)?.takeIf { it in 60..3600 } ?: SNOOZE_SECONDS
            memory.addAlarm(nowMs + sec * 1000, ringingNow.kind, ringingNow.label, if (ringingNow.kind == AlarmKind.TIMER.name) sec else null)
            reload()
            val t = spoken(sec)
            return SkillOutcome("(You snoozed the ${ringingNow.kind.lowercase()} for $t. Say so briefly.)", "Okay, $t more.")
        }
        if (stopping != null) {
            val isStop = when (intent) {
                null -> stopRe.containsMatchIn(text)
                is Intent.CancelAlarms -> !intent.all && intent.which.isBlank() &&
                    (intent.kind == null || intent.kind.name == stopping.kind || stopVerb.containsMatchIn(text))
                else -> false
            }
            if (isStop) {
                dismissAlarm()
                stopped = null
                val word = stopping.kind.lowercase()
                return SkillOutcome("(You stopped the ringing $word.)", "Okay, $word stopped!")
            }
        }
        // During a game, everything that isn't another skill is a game move.
        if (intent == null && games.activeAt(nowMs) != null) {
            games.move(text, owner, nowMs)?.let { return SkillOutcome(it, NO_BRAIN_FOR_GAMES) }
        }
        return when (intent) {
            null -> null
            is Intent.SetAlarm -> setAlarm(intent, now)
            is Intent.CancelAlarms -> cancel(intent, now)
            is Intent.ListAlarms -> SkillOutcome("(${listText(intent.kind, nowMs)} Tell $owner.)", listText(intent.kind, nowMs))
            Intent.StopwatchStart -> {
                stopwatchStart = nowMs
                SkillOutcome("(You started the stopwatch. Say so briefly.)", "Stopwatch started!")
            }
            Intent.StopwatchStop -> {
                val start = stopwatchStart
                if (start == null) SkillOutcome("(The stopwatch isn't running. Say so.)", "The stopwatch isn't running.")
                else {
                    stopwatchStart = null
                    val t = spoken((nowMs - start) / 1000)
                    SkillOutcome("(You stopped the stopwatch at $t. Tell $owner the time.)", "Stopped at $t.")
                }
            }
            Intent.StopwatchStatus -> {
                val start = stopwatchStart
                if (start == null) SkillOutcome("(The stopwatch isn't running. Offer to start it.)", "The stopwatch isn't running.")
                else spoken((nowMs - start) / 1000).let { SkillOutcome("(The stopwatch shows $it and is still running. Tell $owner.)", "It's at $it.") }
            }
            Intent.GoToSleep -> SkillOutcome(
                "($owner asked you to go to sleep. Say goodnight in a few words; you fall asleep right after.)",
                "Okay, goodnight!",
                after = { delay(500); behaviors.sleepNow() },
                endsConversation = true,
            )
            Intent.HowAreYou -> SkillOutcome(howINote(), "I'm okay!")
            is Intent.PlayGame -> {
                val game = intent.game
                if (game == null) SkillOutcome(
                    "($owner wants to play. Offer your three games: rock-paper-scissors, guess the number, and 20 questions.)",
                    "I can play rock-paper-scissors, guess the number, or 20 questions!",
                )
                else SkillOutcome(games.start(game, owner, nowMs), NO_BRAIN_FOR_GAMES)
            }
        }
    }

    // ---- Timers, alarms, reminders ----

    private suspend fun setAlarm(i: Intent.SetAlarm, now: LocalDateTime): SkillOutcome {
        if (i.at == null) { asking = i; askedAt = System.currentTimeMillis() }
        val at = i.at ?: return SkillOutcome(
            when (i.kind) {
                AlarmKind.TIMER -> "($owner wants a timer but didn't say how long. Ask, e.g. 'set a timer for 5 minutes'.)"
                AlarmKind.ALARM -> "($owner wants an alarm but didn't say when. Ask what time.)"
                AlarmKind.REMINDER -> "($owner wants a reminder but didn't say when. Ask, e.g. 'remind me to call mom at 6'.)"
            },
            "When?",
        )
        // A timer counts real seconds (a clock change during the night doesn't stretch it).
        val atMs = i.seconds?.takeIf { i.kind == AlarmKind.TIMER }?.let { System.currentTimeMillis() + it * 1000 }
            ?: at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        memory.addAlarm(atMs, i.kind.name, i.label, i.seconds)
        reload()
        val weekday = at.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ENGLISH)
        val day = when (at.toLocalDate()) {
            now.toLocalDate() -> "today"
            now.toLocalDate().plusDays(1) -> "tomorrow ($weekday)"
            else -> "on $weekday ${at.dayOfMonth}"
        }
        val clock = TimeParse.clock(at)
        XoloLog.i(TAG, "set ${i.kind.name.lowercase()} for $day $clock")
        return when (i.kind) {
            AlarmKind.TIMER -> {
                val d = TimeParse.describe(i.seconds ?: 0)
                SkillOutcome("(You set a $d timer. It rings at $clock. Confirm in a few words.)", "Timer set for ${spoken(i.seconds ?: 0)}.")
            }
            AlarmKind.ALARM -> SkillOutcome(
                "(You set an alarm for $clock $day${if (i.label.isNotBlank()) " to ${i.label} $owner" else ""}. Confirm in a few words.)",
                "Alarm set for ${clock12(at)} $day.",
            )
            AlarmKind.REMINDER -> SkillOutcome(
                "(You will remind $owner at $clock $day${if (i.label.isNotBlank()) " to ${toYou(i.label)}" else ""}. Confirm in a few words.)",
                "Okay, I'll remind you at ${clock12(at)} $day.",
            )
        }
    }

    private suspend fun cancel(c: Intent.CancelAlarms, now: LocalDateTime): SkillOutcome {
        val kind = c.kind
        val ofKind = alarms.filter { kind == null || it.kind == kind.name }
        var picked = when {
            c.last -> listOfNotNull(ofKind.maxByOrNull { it.id }) // "cancel it", "the one I just set"
            else -> ofKind.filter { a ->
                val k = runCatching { AlarmKind.valueOf(a.kind) }.getOrDefault(AlarmKind.ALARM)
                Intents.matches(c.which, k, localTime(a.at), a.seconds, a.label, now)
            }
        }
        // "cancel the pasta timer" with just one timer set: that one (as long as no other time was named).
        if (picked.isEmpty() && ofKind.size == 1 && TimeParse.duration(c.which) == null &&
            TimeParse.clockTime(c.which, now) == null && TimeParse.firstNumber(c.which) == null
        ) picked = ofKind
        if (picked.isEmpty() && ofKind.isNotEmpty()) {
            askingWhich = kind; askingWhichAny = kind == null; askedWhichAt = System.currentTimeMillis()
            val list = listText(kind, System.currentTimeMillis())
            return SkillOutcome("(None matches what $owner said. What is set: $list Ask which one to cancel. Nothing was cancelled.)", list)
        }
        // Several and you didn't say which: ask, don't guess (it could be tomorrow's wake-up alarm).
        if (!c.all && picked.size > 1) {
            val nowMs = System.currentTimeMillis()
            askingWhich = kind; askingWhichAny = kind == null; askedWhichAt = nowMs
            return SkillOutcome(
                "(There are ${picked.size}: ${listText(kind, nowMs)} Ask $owner which one to cancel, or 'all of them'. Nothing was cancelled yet.)",
                "Which one? ${listText(kind, nowMs)}",
            )
        }
        val gone = picked
        gone.forEach { memory.deleteAlarm(it.id) }
        reload()
        val word = (kind ?: AlarmKind.ALARM).name.lowercase()
        return if (gone.isEmpty()) SkillOutcome("(There was no $word to cancel. Say so.)", "There's no $word.")
        else SkillOutcome("(You cancelled ${gone.size} $word${if (gone.size > 1) "s" else ""}. Confirm briefly.)", "Cancelled.")
    }

    private fun listText(kind: AlarmKind?, nowMs: Long): String {
        val list = alarms.filter { kind == null || it.kind == kind.name }
        if (list.isEmpty()) return "There are no ${(kind?.name?.lowercase() ?: "timer, alarm or reminder")}s set."
        return list.joinToString(" ") { a ->
            val left = spoken(((a.at - nowMs) / 1000).coerceAtLeast(0))
            val clock = TimeParse.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(a.at), ZoneId.systemDefault()))
            when (a.kind) {
                AlarmKind.TIMER.name -> "A ${TimeParse.describe(a.seconds ?: 0)} timer has $left left."
                AlarmKind.ALARM.name -> "An alarm at $clock (in $left)."
                else -> "A reminder at $clock${if (a.label.isNotBlank()) " to ${a.label}" else ""} (in $left)."
            }
        }
    }

    private suspend fun reload() {
        alarms = memory.alarms()
        // Phase 6: Android's alarm clock wakes Xolo for the next one, even if it was stopped.
        // Only future ones: one that is already due is handled by the loop here (else Android would
        // fire again every few seconds while something else is still ringing).
        val now = System.currentTimeMillis()
        SystemAlarms.schedule(appContext, alarms.filter { it.at > now }.minOfOrNull { it.at })
    }

    /** Android's alarm clock went off (or the phone restarted): check right away. */
    fun checkNow() {
        scope.launch {
            try { reload(); checkAlarms(); updateStatus() } catch (e: CancellationException) { throw e } catch (e: Throwable) {
                XoloLog.e(TAG, "alarm check failed", e)
            }
        }
    }

    private fun localTime(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    /** The alarm loop and Android's alarm clock can both check at once: only one at a time, so nothing rings twice. */
    private val checkLock = Mutex()

    private suspend fun checkAlarms() = checkLock.withLock {
        if (ringing != null) return@withLock
        val now = System.currentTimeMillis()
        val due = alarms.firstOrNull { it.at <= now } ?: return@withLock
        memory.deleteAlarm(due.id)
        reload()
        if (now - due.at > MISSED_MS) {
            XoloLog.w(TAG, "missed a ${due.kind.lowercase()} (Xolo wasn't running when it was due)")
            missed += due
            tellMissed()
            return@withLock
        }
        ring(due)
    }

    /** Owns up to alarms that couldn't ring (the app was closed), once Xolo can speak. */
    private fun tellMissed() {
        if (missedJob?.isActive == true) return
        missedJob = scope.launch {
            // Wait until Xolo is awake and free (don't wake anyone at night just to say sorry).
            var waited = 0L
            while ((!speaker.isReady() || chat.ui.value.busy || ringing != null ||
                    brain.state.value.state == PetState.SLEEPING) && waited < 12 * 3600_000L
            ) {
                delay(1_000); waited += 1_000
            }
            delay(2_000) // let all missed ones be collected
            if (missed.isEmpty() || !speaker.isReady() || brain.state.value.state == PetState.SLEEPING) return@launch
            val what = missed.joinToString(" and ") { a ->
                val clock = TimeParse.clock(LocalDateTime.ofInstant(Instant.ofEpochMilli(a.at), ZoneId.systemDefault()))
                when (a.kind) {
                    AlarmKind.TIMER.name -> "your ${TimeParse.describe(a.seconds ?: 0)} timer"
                    AlarmKind.ALARM.name -> "your $clock alarm"
                    else -> "your $clock reminder${if (a.label.isNotBlank()) " to ${toYou(a.label)}" else ""}"
                }
            }
            missed.clear()
            brain.react(Emotion.SAD, 6_000)
            speaker.say("$owner, sorry! I missed $what, because my app was closed.")
            speaker.finish()
        }
    }

    private fun ring(a: StoredAlarm) {
        ringing = a
        XoloLog.i(TAG, "ringing: ${a.kind.lowercase()}")
        SystemAlarms.showRinging(appContext, ringText(a))
        scope.launch {
            var waited = 0
            while (chat.ui.value.busy && waited < 20_000) { delay(250); waited += 250 } // let a reply finish
            if (brain.state.value.state == PetState.SLEEPING) behaviors.wakeFor("alarm")
            // A wake-up alarm keeps going for up to 10 minutes; timers and reminders ring a few times.
            repeat(if (a.kind == AlarmKind.ALARM.name) ALARM_RINGS else RINGS) { n ->
                if (ringing !== a) return@launch
                brain.react(Emotion.EXCITED, 10_000)
                chime.alarm()
                delay(1_200)
                if (ringing !== a) return@launch
                if (n < RINGS) { speaker.say(ringText(a)); speaker.finish() } // after that, just the tune
                var w = 0
                while (w < RING_GAP_MS && ringing === a) { delay(250); w += 250 }
            }
            if (ringing === a) { ringing = null; brain.calm(); SystemAlarms.hideRinging(appContext) }
        }
    }

    /**
     * While something rings, the ears pass on speech without the wake phrase if this says yes:
     * "stop", "okay", "pause", "snooze", "five more minutes".
     */
    fun stopsRinging(text: String): Boolean =
        ringing != null && (stopRe.containsMatchIn(text) || snoozeRe.containsMatchIn(text) || stopVerb.containsMatchIn(text))

    /** The AI started a game (`[play: …]`). A game already running is left alone. */
    fun startGame(game: GameKind) {
        val now = System.currentTimeMillis()
        if (games.activeAt(now) != null) return
        games.start(game, owner, now)
    }

    /** Tap or wake phrase while ringing. Returns true if something was ringing. */
    fun dismissAlarm(): Boolean {
        val a = ringing ?: return false
        ringing = null
        stopped = a
        stoppedAt = System.currentTimeMillis()
        SystemAlarms.hideRinging(appContext)
        speaker.stop()
        brain.calm()
        XoloLog.i(TAG, "${a.kind.lowercase()} stopped")
        return true
    }

    private fun ringText(a: StoredAlarm): String {
        val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(a.at), ZoneId.systemDefault())
        return when (a.kind) {
            AlarmKind.TIMER.name -> "$owner, your ${TimeParse.describe(a.seconds ?: 0)} timer is done!"
            AlarmKind.ALARM.name -> if (a.label == "wake up") "$owner, it's ${TimeParse.clock(at)}! Time to wake up!"
                else "$owner, it's ${TimeParse.clock(at)}! Your alarm is ringing!"
            else -> if (a.label.isBlank()) "$owner, it's time for your reminder!"
                else "$owner, a reminder: ${toYou(a.label)}."
        }
    }

    // ---- How are you ----

    private suspend fun howINote(): String {
        val s = withContext(Dispatchers.Default) { runCatching { DeviceStats.read(appContext) }.getOrNull() }
        val body = if (s == null) "fine" else buildString {
            s.batteryTempC?.let { append("%.0f°C warm, ".format(it)) }
            append(if (s.thermalStatus.startsWith("none") || s.thermalStatus == "light") "cool enough" else "getting hot")
            s.batteryPercent?.let { append(", battery $it%") }
            if (s.charging) append(" and charging")
        }
        return "(How you feel inside: your mood is ${brain.state.value.emotion.tag}, and your body (the phone) is $body. " +
            "Answer $owner from this in a cute way, then ask how $owner is.)"
    }

    private fun updateStatus() {
        val now = System.currentTimeMillis()
        _status.value = buildList {
            ringing?.let { add("Ringing: ${it.kind.lowercase()} (tap to stop)") }
            if (alarms.isNotEmpty()) add(listText(null, now))
            stopwatchStart?.let { add("Stopwatch: ${spoken((now - it) / 1000)}") }
            games.activeAt(now)?.let { add("Game: ${it.title}") }
        }.joinToString("\n").ifEmpty { "No timers, alarms, reminders or games." }
    }

    private companion object {
        const val TAG = "Skills"
        const val RINGS = 4
        const val ALARM_RINGS = 36 // about 10 minutes (each ring + 15 s gap)
        const val RING_GAP_MS = 15_000
        const val MISSED_MS = 30 * 60_000L
        const val JUST_STOPPED_MS = 20_000L
        const val ASK_WINDOW_MS = 60_000L
        const val NO_BRAIN_FOR_GAMES = "I need my brain for games, and it isn't ready right now. Timers and alarms still work!"
        const val SNOOZE_SECONDS = 9 * 60L

        /** "6 pm", "7:30 am" (read aloud more naturally than "18:00"). */
        fun clock12(t: LocalDateTime): String {
            val h = t.hour % 12
            val hh = if (h == 0) 12 else h
            val ampm = if (t.hour < 12) "am" else "pm"
            return if (t.minute == 0) "$hh $ampm" else "$hh:%02d $ampm".format(t.minute)
        }

        /** "2 minutes 13 seconds" */
        fun spoken(sec: Long): String {
            val h = sec / 3600; val m = (sec % 3600) / 60; val s = sec % 60
            return buildList {
                if (h > 0) add("$h hour${if (h > 1) "s" else ""}")
                if (m > 0) add("$m minute${if (m > 1) "s" else ""}")
                if (s > 0 || (h == 0L && m == 0L)) add("$s second${if (s != 1L) "s" else ""}")
            }.joinToString(" ")
        }

        /** "call my mom" → "call your mom" (the reminder is said to you). */
        fun toYou(label: String) = label
            .replace(Regex("""\bmy\b""", RegexOption.IGNORE_CASE), "your")
            .replace(Regex("""\bI'm\b|\bI am\b""", RegexOption.IGNORE_CASE), "you're")
            .replace(Regex("""\bI\b"""), "you")
            .replace(Regex("""\bme\b""", RegexOption.IGNORE_CASE), "you")
    }
}
