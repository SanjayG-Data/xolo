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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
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

    private val _status = MutableStateFlow("")
    /** For the debug panel: what's set, running or ringing. */
    val status: StateFlow<String> = _status.asStateFlow()

    private val stopRe = Regex("""\b(stop|ok|okay|enough|quiet|thanks|thank you|i'?m up|got it)\b""", RegexOption.IGNORE_CASE)

    init {
        scope.launch {
            reload()
            while (true) {
                checkAlarms()
                updateStatus()
                delay(1_000)
            }
        }
    }

    private val owner get() = PetProfile.OWNER_NAME

    // ---- Called by the chat for every message ----

    suspend fun handle(text: String): SkillOutcome? {
        if (ringing != null && stopRe.containsMatchIn(text)) {
            dismissAlarm()
            return SkillOutcome("(You stopped the ringing ${ringingWord()}.)", "Okay!")
        }
        val now = LocalDateTime.now()
        val nowMs = System.currentTimeMillis()
        val intent = Intents.find(text, now)
        // During a game, everything that isn't clearly another skill is a game move.
        if (games.active != null && (intent == null || intent is Intent.HowAreYou || intent is Intent.ListAlarms ||
                intent is Intent.SetAlarm && intent.at == null)
        ) {
            games.move(text, owner, nowMs)?.let { return SkillOutcome(it, BRAIN_SLEEPY) }
        }
        return when (intent) {
            null -> null
            is Intent.SetAlarm -> setAlarm(intent, now)
            is Intent.CancelAlarms -> cancel(intent.kind)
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
                else SkillOutcome(games.start(game, owner, nowMs), BRAIN_SLEEPY)
            }
        }
    }

    // ---- Timers, alarms, reminders ----

    private suspend fun setAlarm(i: Intent.SetAlarm, now: LocalDateTime): SkillOutcome {
        val at = i.at ?: return SkillOutcome(
            when (i.kind) {
                AlarmKind.TIMER -> "($owner wants a timer but didn't say how long. Ask, e.g. 'set a timer for 5 minutes'.)"
                AlarmKind.ALARM -> "($owner wants an alarm but didn't say when. Ask what time.)"
                AlarmKind.REMINDER -> "($owner wants a reminder but didn't say when. Ask, e.g. 'remind me to call mom at 6'.)"
            },
            "When?",
        )
        val atMs = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        memory.addAlarm(atMs, i.kind.name, i.label, i.seconds)
        reload()
        val day = if (at.toLocalDate() == now.toLocalDate()) "today" else "tomorrow"
        val clock = TimeParse.clock(at)
        XoloLog.i(TAG, "set ${i.kind.name.lowercase()} for $day $clock")
        return when (i.kind) {
            AlarmKind.TIMER -> {
                val d = TimeParse.describe(i.seconds ?: 0)
                SkillOutcome("(You set a $d timer. It rings at $clock. Confirm in a few words.)", "Timer set: $d.")
            }
            AlarmKind.ALARM -> SkillOutcome(
                "(You set an alarm for $clock $day${if (i.label.isNotBlank()) " to ${i.label} $owner" else ""}. Confirm in a few words.)",
                "Alarm set for $clock.",
            )
            AlarmKind.REMINDER -> SkillOutcome(
                "(You will remind $owner at $clock $day${if (i.label.isNotBlank()) ": ${i.label}" else ""}. Confirm in a few words.)",
                "Okay, I'll remind you at $clock.",
            )
        }
    }

    private suspend fun cancel(kind: AlarmKind?): SkillOutcome {
        val gone = alarms.filter { kind == null || it.kind == kind.name }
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

    private suspend fun reload() { alarms = memory.alarms() }

    private suspend fun checkAlarms() {
        if (ringing != null) return
        val now = System.currentTimeMillis()
        val due = alarms.firstOrNull { it.at <= now } ?: return
        memory.deleteAlarm(due.id)
        reload()
        if (now - due.at > MISSED_MS) {
            XoloLog.w(TAG, "missed a ${due.kind.lowercase()} (Xolo wasn't running when it was due)")
            return
        }
        ring(due)
    }

    private fun ring(a: StoredAlarm) {
        ringing = a
        XoloLog.i(TAG, "ringing: ${a.kind.lowercase()}")
        scope.launch {
            var waited = 0
            while (chat.ui.value.busy && waited < 20_000) { delay(250); waited += 250 } // let a reply finish
            if (brain.state.value.state == PetState.SLEEPING) behaviors.wakeFor("alarm")
            repeat(RINGS) {
                if (ringing !== a) return@launch
                brain.react(Emotion.EXCITED, 10_000)
                chime.alarm()
                delay(1_200)
                if (ringing !== a) return@launch
                speaker.say(ringText(a))
                speaker.finish()
                var w = 0
                while (w < RING_GAP_MS && ringing === a) { delay(250); w += 250 }
            }
            if (ringing === a) { ringing = null; brain.calm() }
        }
    }

    /** Tap or wake phrase while ringing. Returns true if something was ringing. */
    fun dismissAlarm(): Boolean {
        val a = ringing ?: return false
        ringing = null
        speaker.stop()
        brain.calm()
        XoloLog.i(TAG, "${a.kind.lowercase()} stopped")
        return true
    }

    private fun ringingWord() = ringing?.kind?.lowercase() ?: "alarm"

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
            games.active?.let { add("Game: ${it.title}") }
        }.joinToString("\n").ifEmpty { "No timers, alarms, reminders or games." }
    }

    private companion object {
        const val TAG = "Skills"
        const val RINGS = 4
        const val RING_GAP_MS = 15_000
        const val MISSED_MS = 30 * 60_000L
        const val BRAIN_SLEEPY = "My brain is still waking up. Ask me again in a moment!"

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
