package app.xolo.routine

import android.os.SystemClock
import app.xolo.brain.Behaviors
import app.xolo.brain.ChatController
import app.xolo.brain.Emotion
import app.xolo.brain.FaceEvent
import app.xolo.brain.Lines
import app.xolo.brain.PetBrain
import app.xolo.brain.PetProfile
import app.xolo.brain.PetState
import app.xolo.debug.XoloLog
import app.xolo.memory.EventKind
import app.xolo.memory.Memory
import app.xolo.memory.NotePiece
import app.xolo.skills.SkillOutcome
import app.xolo.speech.Ears
import app.xolo.speech.Speaker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Phase 5c: Xolo learns your routine and acts on it.
 *
 * - Works out your routine from the event log ([Patterns], plain code) and asks you to confirm habits.
 * - Writes a short diary at night while asleep, and once a week an "about you" profile (the AI writes them).
 * - Gets excited at your usual arrival time, a bit worried if you're very late, nudges you to stretch
 *   after a long sitting, and tells you to go to bed when you work much later than usual.
 * - Answers "tell me about my week", and finds your imported notes when they're relevant.
 */
class RoutineKeeper(
    private val scope: CoroutineScope,
    private val brain: PetBrain,
    private val chat: ChatController,
    private val speaker: Speaker,
    private val ears: Ears,
    private val behaviors: Behaviors,
    private val memory: Memory,
) {
    @Volatile var routine = Routine()
        private set
    @Volatile private var profile = ""
    @Volatile private var notes: List<NotePiece> = emptyList()
    /** The notes with their words worked out once (searching is then quick, even with many notes). */
    @Volatile private var noteIndex: Pair<List<NotePiece>, List<Set<String>>> = emptyList<NotePiece>() to emptyList()
    private var seenChanges = -1
    private var routineAt = 0L

    // Once-a-day things (by day: a day runs 04:00–04:00).
    private var excitedDay: LocalDate? = null
    private var worriedDay: LocalDate? = null
    private var welcomedLateDay: LocalDate? = null
    private var bedtimeDay: LocalDate? = null
    private var lastStretchAt = 0L
    private var lastDiaryTry = 0L

    // A habit question waiting for a yes or no.
    @Volatile private var pendingHabit: Habit? = null
    @Volatile private var pendingAt = 0L

    private val _status = MutableStateFlow("")
    /** For the debug panel and the memory screen. */
    val status: StateFlow<String> = _status.asStateFlow()

    private val owner get() = PetProfile.OWNER_NAME

    init {
        behaviors.greetingOverride = ::greetingLine
        behaviors.afterGreeting = { scope.launch { askHabitMaybe() } }
        scope.launch {
            while (true) {
                try {
                    tick()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    XoloLog.e(TAG, "routine check failed", e)
                }
                delay(TICK_MS)
            }
        }
    }

    // ---- For the prompt ----

    /** The "about you" text for every message: the weekly profile plus the routine. */
    fun about(): String = listOf(profile, routine.describe(owner)).filter { it.isNotBlank() }.joinToString(" ")

    /** Imported notes that match what you just said (at most two short pieces). */
    suspend fun notesFor(text: String): List<String> = withContext(Dispatchers.Default) {
        val (pieces, words) = noteIndex
        NotesSearch.search(text, pieces, { it.text }, wordSets = words)
            .map { "from your note '${it.title}': ${it.text.replace('\n', ' ')}" }
    }

    // ---- Called for every message, before the other skills ----

    suspend fun handle(text: String): SkillOutcome? {
        val habit = pendingHabit?.takeIf { SystemClock.elapsedRealtime() - pendingAt < ANSWER_WINDOW_MS }
        pendingHabit = null
        if (habit != null) {
            when (Habits.answer(text)) {
                true -> {
                    val saved = memory.addFact(habit.fact, source = "noticed")
                    memory.setValue(ASKED + habit.key, habit.value)
                    return if (saved) SkillOutcome(
                        "($owner said yes: you saved '${habit.fact}' to your memory. Say thanks in a few happy words.)",
                        "Got it, I'll remember that!",
                    ) else SkillOutcome(
                        "($owner said yes, but your privacy switch is on, so you could NOT save it. Say so.)",
                        "My privacy switch is on, so I can't save that.",
                    )
                }
                false -> {
                    memory.setValue(ASKED + habit.key, habit.value) // don't ask again unless it changes a lot
                    return SkillOutcome("($owner said no, that's not a habit. Say okay in a few words, you won't save it.)", "Okay!")
                }
                null -> Unit // not an answer: a normal message
            }
        }
        if (Patterns.isWeekQuestion(text)) {
            val events = memory.eventsSince(System.currentTimeMillis() - 8 * DAY_MS)
            val w = Patterns.week(events, routine, LocalDateTime.now())
            return SkillOutcome(Patterns.weekNote(w, owner), plainWeek(w))
        }
        return null
    }

    private fun plainWeek(w: WeekSummary): String =
        if (w.days.isEmpty()) "I didn't see you at the desk this week."
        else "You were at the desk ${w.days.size} days this week, about ${Patterns.spokenMinutes(w.totalMinutes)} in total."

    // ---- Every half minute ----

    private suspend fun tick() {
        val nowMs = System.currentTimeMillis()
        val changes = memory.changes.value
        if (changes != seenChanges || nowMs - routineAt > ROUTINE_EVERY_MS) {
            seenChanges = changes
            routineAt = nowMs
            reload(nowMs)
        }
        val now = LocalDateTime.now()
        val day = Patterns.dayOf(now)
        val state = brain.state.value.state
        val awake = state == PetState.IDLE || state == PetState.REACTING
        val night = behaviors.isNight()

        // Night, asleep: write the diary (and the weekly profile).
        if (night && state == PetState.SLEEPING && SystemClock.elapsedRealtime() - lastDiaryTry > DIARY_RETRY_MS) {
            lastDiaryTry = SystemClock.elapsedRealtime()
            writeDiaryMaybe(day)
        }
        if (!awake) { updateStatus(); return }

        val minutesAway = behaviors.minutesSinceSeen() // null = the camera can't tell
        val here = minutesAway == 0
        val start = routine.startOn(day)
        val arrivedToday = lastArrivalDay == day || here
        if (!night && start != null && !arrivedToday && minutesAway != null) {
            val m = Patterns.minutesOfDay(now) - Patterns.minutesOfDay(start)
            // Around your usual time: excited, looking around for you.
            if (m in -10..20 && excitedDay != day && behaviors.express(Lines.expecting(), Emotion.EXCITED)) {
                excitedDay = day
                brain.faceEvent(FaceEvent.LOOK_AROUND)
                XoloLog.i(TAG, "expecting the owner around the usual time")
            }
            // Very late: a bit worried (once).
            if (m in LATE_MINUTES..LATE_MINUTES + 180 && worriedDay != day && behaviors.express(Lines.worried(), Emotion.SAD)) {
                worriedDay = day
                XoloLog.i(TAG, "owner is late today")
            }
        }
        // A long sitting without a break: time to stretch.
        val since = behaviors.sittingSince()
        if (here && since != null) {
            val sat = ((nowMs - maxOf(since, lastStretchAt)) / 60_000).toInt()
            if (sat >= STRETCH_AFTER_MIN && behaviors.express(Lines.stretch(((nowMs - since) / 60_000).toInt()), Emotion.EXCITED)) {
                lastStretchAt = nowMs
                XoloLog.i(TAG, "stretch nudge after ${(nowMs - since) / 60_000} min")
            }
        }
        // Working much later than usual: sleepy, and "go to bed".
        val end = routine.endOn(day)
        val lateEvening = if (end != null) Patterns.minutesOfDay(now) - Patterns.minutesOfDay(end) >= LATE_MINUTES
            else now.hour >= Patterns.LATE_HOUR + 1 || now.hour < Patterns.DAY_STARTS_HOUR
        if (here && lateEvening && bedtimeDay != day && behaviors.express(Lines.bedtime(), Emotion.SLEEPY, 8_000)) {
            bedtimeDay = day
            XoloLog.i(TAG, "bedtime nudge")
        }
        updateStatus()
    }

    private var lastArrivalDay: LocalDate? = null

    private suspend fun reload(nowMs: Long) {
        val events = memory.eventsSince(nowMs - ROUTINE_DAYS * DAY_MS)
        routine = Patterns.routine(events)
        lastArrivalDay = events.lastOrNull { it.kind == EventKind.ARRIVED }?.let { Patterns.dayOf(it.at) }
        profile = memory.getValue(PROFILE).orEmpty()
        val fresh = memory.notes()
        if (fresh.map { it.id } != noteIndex.first.map { it.id }) {
            val words = withContext(Dispatchers.Default) { fresh.map { NotesSearch.words(it.text).toSet() } }
            noteIndex = fresh to words
        }
        notes = fresh
    }

    /** "You're late today" when you finally arrive after Xolo got worried. */
    private fun greetingLine(): String? {
        val day = Patterns.dayOf(LocalDateTime.now())
        if (worriedDay == day && welcomedLateDay != day) {
            welcomedLateDay = day
            return Lines.welcomeLate()
        }
        return null
    }

    /** After a greeting: ask about one habit Xolo noticed (at most one a day). */
    private suspend fun askHabitMaybe() {
        if (memory.privacy.value || !speaker.isReady()) return
        val today = Patterns.dayOf(LocalDateTime.now()).toString()
        if (memory.getValue(ASKED_DAY) == today) return
        val asked = HABIT_KEYS.mapNotNull { k -> memory.getValue(ASKED + k)?.let { k to it } }.toMap()
        val habit = Habits.next(routine, owner, asked) ?: return
        val s = brain.state.value.state
        if ((s != PetState.IDLE && s != PetState.REACTING) || chat.ui.value.busy || speaker.speaking.value) return
        memory.setValue(ASKED_DAY, today)
        XoloLog.i(TAG, "asking about a habit: ${habit.key}")
        brain.react(Emotion.CURIOUS, 6_000)
        speaker.say(habit.question)
        speaker.finish()
        pendingHabit = habit
        pendingAt = SystemClock.elapsedRealtime()
        ears.followUp() // listen for the answer without the wake phrase
    }

    // ---- Diary and profile ----

    private suspend fun writeDiaryMaybe(today: LocalDate) {
        if (memory.privacy.value) return
        val diary = memory.diary(limit = 8)
        val dayText = today.toString()
        if (diary.any { it.day == dayText }) { profileMaybe(diary.map { it.day to it.text }); return }
        val zone = ZoneId.systemDefault()
        val from = today.atTime(Patterns.DAY_STARTS_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
        val events = memory.eventsSince(from).filter { Patterns.dayOf(it.at) == today }
        if (events.isEmpty()) return // nothing happened today: no diary
        val log = events.joinToString("\n") { e ->
            val t = Patterns.clock(Patterns.local(e.at).toLocalTime())
            when (e.kind) {
                EventKind.ARRIVED -> "$t $owner came to the desk"
                EventKind.LEFT -> "$t $owner left after ${e.minutes ?: 0} minutes"
                EventKind.CHAT -> "$t you talked: ${e.detail}"
            }
        }
        val prompt = "This is your log of $owner's day (${today.dayOfWeek.name.lowercase()}, $dayText):\n$log\n\n" +
            "Write tonight's diary entry: at most 70 words, in your own voice (\"I\"), about $owner in the third person. " +
            "Say what $owner did at the desk, what you talked about, and how you felt. Use only the log; don't invent anything. " +
            "Plain text: no emotion tag, no lists."
        val text = chat.sideTask(DIARY_SYSTEM, prompt, 160)?.take(800)?.trim() ?: return
        if (text.isBlank()) return
        if (memory.addDiary(dayText, text)) XoloLog.i(TAG, "diary written for $dayText (${text.length} chars)")
        profileMaybe(listOf(dayText to text) + diary.map { it.day to it.text })
    }

    /** Once a week (or when there's none yet and 3 diaries), rewrite the "about you" profile. */
    private suspend fun profileMaybe(diaries: List<Pair<String, String>>) {
        if (memory.privacy.value || diaries.size < 3) return
        val updated = memory.getValue(PROFILE_UPDATED)?.toLongOrNull() ?: 0L
        if (System.currentTimeMillis() - updated < 7 * DAY_MS) return
        val facts = memory.facts().take(30).joinToString("\n") { "- ${it.text}" }
        val prompt = buildString {
            append("Your current notes about $owner:\n${profile.ifBlank { "(none yet)" }}\n\n")
            append("$owner's routine: ${routine.describe(owner).ifBlank { "not known yet" }}\n\n")
            append("Facts:\n${facts.ifBlank { "(none)" }}\n\n")
            append("Your last diary entries:\n")
            diaries.take(7).forEach { (d, t) -> append("$d: $t\n") }
            append("\nWrite an updated 'About $owner' profile: at most 250 words, in the third person, plain sentences. ")
            append("Keep what matters from the old notes (people, likes, goals, habits, upcoming events) and add what's new. ")
            append("Use only what is written above; don't invent anything. No emotion tag, no lists, no headings.")
        }
        val text = chat.sideTask(DIARY_SYSTEM, prompt, 420)?.take(2_000)?.trim() ?: return
        if (text.isBlank()) return
        memory.setValue(PROFILE, text)
        memory.setValue(PROFILE_UPDATED, System.currentTimeMillis().toString())
        profile = text
        XoloLog.i(TAG, "profile updated (${text.length} chars)")
    }

    private fun updateStatus() {
        val r = routine
        _status.value = buildList {
            add(r.describe(owner).ifBlank { "Routine: not enough days yet (${r.weekdaysSeen} weekdays, ${r.weekendDaysSeen} weekend days)" })
            add("Profile: ${if (profile.isBlank()) "not written yet" else "${profile.length} chars"} · notes: ${notes.map { it.title }.distinct().size}")
        }.joinToString("\n")
    }

    private companion object {
        const val TAG = "Routine"
        const val TICK_MS = 30_000L
        const val DAY_MS = 24 * 3600_000L
        const val ROUTINE_DAYS = 28L
        const val ROUTINE_EVERY_MS = 30 * 60_000L
        const val DIARY_RETRY_MS = 20 * 60_000L
        const val ANSWER_WINDOW_MS = 60_000L
        const val LATE_MINUTES = 60
        const val STRETCH_AFTER_MIN = 90
        const val PROFILE = "about_profile"
        const val PROFILE_UPDATED = "about_profile_updated"
        const val ASKED = "habit_asked_"
        const val ASKED_DAY = "habit_asked_day"
        val HABIT_KEYS = listOf("weekday_start", "weekday_end", "weekend_start", "session")
        const val DIARY_SYSTEM = "You are Xolo, a small, kind robot pet. You are writing in your private notebook. " +
            "Write plain, short sentences. Never invent facts."
    }
}
