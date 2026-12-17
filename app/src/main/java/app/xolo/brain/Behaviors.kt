package app.xolo.brain

import android.content.Context
import android.os.SystemClock
import app.xolo.debug.XoloLog
import app.xolo.memory.EventKind
import app.xolo.memory.Memory
import app.xolo.memory.PresenceTracker
import app.xolo.senses.BodySenses
import app.xolo.senses.Eyesight
import app.xolo.senses.MotionEvent
import app.xolo.senses.SeenFace
import app.xolo.speech.Ears
import app.xolo.speech.Speaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime
import kotlin.random.Random

/** Why Xolo is asleep (decides what may wake it). */
enum class SleepReason { NIGHT, BORED, COVERED, FACE_DOWN, TOLD }

/**
 * Phase 4: what Xolo does with its senses, without the language model (so it is instant).
 *
 * - Sees you after a while away → greets you (with a cooldown).
 * - Nobody around for a long time → bored (looks around) → sleepy → falls asleep.
 * - Night (23:00–07:00 by default): sleeps; only the wake phrase or a touch wakes it.
 * - Tap → surprised; many fast taps → annoyed; stroking the screen → happy, then love.
 * - Shaken or picked up → dizzy. Covered or face-down → sleeps. Dark room → sleepy.
 */
class Behaviors(
    private val scope: CoroutineScope,
    context: Context,
    private val brain: PetBrain,
    private val chat: ChatController,
    private val speaker: Speaker,
    private val ears: Ears,
    private val eyes: Eyesight,
    private val body: BodySenses,
    private val memory: Memory,
) {
    /** Arrive / leave for the memory's event log (wall-clock times). */
    private val presence = PresenceTracker()
    private var wasWatching = false
    private val prefs = context.getSharedPreferences("xolo_senses", Context.MODE_PRIVATE)

    /** Short spoken words with reactions (Debug panel → Senses). */
    var words: Boolean = prefs.getBoolean("words", true)
        private set
    var nightStart: Int = prefs.getInt("night_start", 23)
        private set
    var nightEnd: Int = prefs.getInt("night_end", 7)
        private set

    private val _status = MutableStateFlow("")
    /** One line per sense, for the debug panel. */
    val status: StateFlow<String> = _status.asStateFlow()

    private var sleepReason: SleepReason? = null
    private val started = SystemClock.elapsedRealtime()
    // So the first face after the app starts gets a greeting.
    private var lastFaceAt = started - AWAY_MS
    private var faceVisible = false
    private var lastGreetAt = Long.MIN_VALUE / 2
    private var lastWordsAt = Long.MIN_VALUE / 2
    private var lastLookAroundAt = started
    private var lookAroundGap = 90_000L
    private var wasNight = isNight()
    private var dark = false
    private var darkSince = -1L
    private var brightSince = -1L
    private var coverJob: Job? = null
    private val taps = ArrayDeque<Long>()
    private val strokes = ArrayDeque<Long>()
    private var lastPetReactAt = Long.MIN_VALUE / 2

    init {
        body.onMotion = ::onMotion
        scope.launch { eyes.face.collect { onFace(it) } }
        scope.launch { body.covered.collect { onCovered(it) } }
        scope.launch { brain.state.collect { updateEyes() } }
        scope.launch { memory.privacy.collect { eyes.setPrivacy(it) } }
        scope.launch {
            while (true) {
                delay(TICK_MS)
                tick()
            }
        }
    }

    fun setWords(on: Boolean) { words = on; prefs.edit().putBoolean("words", on).apply() }

    fun setNight(start: Int, end: Int) {
        nightStart = start.mod(24); nightEnd = end.mod(24)
        prefs.edit().putInt("night_start", nightStart).putInt("night_end", nightEnd).apply()
        tick()
    }

    fun isNight(): Boolean {
        val t = LocalTime.now()
        return NightSchedule.isNight(t.hour * 60 + t.minute, nightStart, nightEnd)
    }

    /** "Go to sleep": sleeps until the wake phrase or a touch (your face doesn't wake it). */
    fun sleepNow() = goToSleep(SleepReason.TOLD)

    /** Something important (an alarm) needs Xolo awake. */
    fun wakeFor(why: String) = wakeUp(why)

    /** Phase 5c: a different greeting (e.g. "you're late today"), or null for the usual one. */
    var greetingOverride: () -> String? = { null }
    /** Phase 5c: called a moment after a greeting (e.g. to ask about a habit). */
    var afterGreeting: () -> Unit = {}

    /** When you sat down (wall-clock ms) if the camera sees you're here now, else null. */
    fun sittingSince(): Long? = if (eyes.canSee()) presence.sittingSince else null

    /** Say a line with a feeling (routine nudges). Skipped while Xolo talks, listens or sleeps. */
    fun express(line: String, emotion: Emotion, holdMs: Long = 6_000): Boolean {
        val s = brain.state.value.state
        if (s != PetState.IDLE && s != PetState.REACTING) return false
        if (chat.ui.value.busy) return false
        brain.react(emotion, holdMs)
        say(line, force = true)
        return true
    }

    /** Checked first on every tap; returns true if it used the tap (e.g. to stop a ringing alarm). */
    var onTapFirst: () -> Boolean = { false }

    // ---- Touch (called by the screen) ----

    /** A single tap on the face. */
    fun onTap() {
        distrustCover() // a finger on the screen: it isn't covered
        if (onTapFirst()) return
        val s = brain.state.value.state
        when (s) {
            PetState.SLEEPING -> { wakeUp("touch"); say(Lines.wokenByTouch()) }
            PetState.THINKING, PetState.SPEAKING -> chat.stop() // tap = "stop talking"
            PetState.LISTENING -> { ears.cancelListening(); brain.calm() }
            else -> {
                val now = now()
                taps.addLast(now)
                while (taps.isNotEmpty() && now - taps.first() > TAPS_WINDOW_MS) taps.removeFirst()
                when {
                    taps.size >= ANNOYED_TAPS -> {
                        taps.clear()
                        brain.react(Emotion.ANNOYED, 5_000)
                        say(Lines.annoyed(), force = true)
                    }
                    taps.size == 1 -> {
                        brain.react(Emotion.SURPRISED, 2_500)
                        say(Lines.tap())
                    }
                    else -> brain.touch()
                }
            }
        }
    }

    /** One stroke of petting (a finger sliding over the face). */
    fun onStroke() {
        val s = brain.state.value.state
        if (s == PetState.THINKING || s == PetState.SPEAKING || s == PetState.LISTENING) return
        if (s == PetState.SLEEPING) wakeUp("petting")
        val now = now()
        strokes.addLast(now)
        while (strokes.isNotEmpty() && now - strokes.first() > STROKES_WINDOW_MS) strokes.removeFirst()
        val cur = brain.state.value
        val shows = if (cur.state == PetState.REACTING) cur.emotion else null
        when {
            // Already in love: keep it while the petting goes on (don't flip back to happy).
            shows == Emotion.LOVE -> if (now - lastPetReactAt > PET_REFRESH_MS) {
                lastPetReactAt = now
                brain.react(Emotion.LOVE, 8_000)
            }
            strokes.size >= LOVE_STROKES -> {
                lastPetReactAt = now
                brain.react(Emotion.LOVE, 8_000)
                say(Lines.love(), force = true)
            }
            shows != Emotion.HAPPY -> {
                lastPetReactAt = now
                brain.react(Emotion.HAPPY, 5_000)
                say(Lines.pet())
            }
            now - lastPetReactAt > PET_REFRESH_MS -> {
                lastPetReactAt = now
                brain.react(Emotion.HAPPY, 5_000)
            }
        }
    }

    // ---- Body ----

    /** Phase 7: true while the robot body holds the phone (its own moves are not "picked up" or "shaken"). */
    var onBody: () -> Boolean = { false }

    private fun onMotion(e: MotionEvent) {
        val s = brain.state.value.state
        if (onBody() && (e == MotionEvent.PICKED_UP || e == MotionEvent.SHAKEN)) return
        when (e) {
            MotionEvent.SHAKEN -> {
                if (s == PetState.THINKING || s == PetState.SPEAKING) chat.stop()
                if (s == PetState.LISTENING) ears.cancelListening()
                brain.react(Emotion.DIZZY, 7_000)
                say(Lines.shaken(), force = true)
            }
            MotionEvent.PICKED_UP -> {
                if (s == PetState.THINKING || s == PetState.SPEAKING || s == PetState.LISTENING) return
                if (s == PetState.SLEEPING && reason() == SleepReason.FACE_DOWN) return // FACE_UP handles it
                brain.react(Emotion.DIZZY, 4_000)
                say(Lines.pickedUp())
            }
            MotionEvent.FACE_DOWN -> {
                if (s == PetState.THINKING || s == PetState.SPEAKING) chat.stop()
                if (s == PetState.LISTENING) ears.cancelListening()
                speaker.stop()
                goToSleep(SleepReason.FACE_DOWN)
            }
            MotionEvent.FACE_UP -> {
                // Turning the phone back over is a clear "wake up", even at night.
                if (s == PetState.SLEEPING && reason() == SleepReason.FACE_DOWN) wakeUp("turned face-up")
            }
        }
    }

    /**
     * The proximity sensor said "covered", but you tapped or talked to Xolo since, so it is
     * probably stale (seen on the S23: "covered" for 15 minutes while in use; the sensor sits
     * under the screen, which Xolo dims nearly off while asleep). Ignored until it changes again.
     */
    @Volatile private var coverStale = false

    /** You tapped or talked to Xolo: a "covered" reading can't be right any more. */
    private fun distrustCover() {
        if (!body.covered.value || coverStale) return
        coverStale = true
        XoloLog.i(TAG, "proximity says covered, but you are using Xolo: ignoring it until it changes")
        if (brain.state.value.state == PetState.SLEEPING && reason() == SleepReason.COVERED) wakeUp("used while 'covered'")
        updateEyes()
    }

    /** Wake word or voice: called by the app when Xolo starts listening. */
    fun onSpokenTo() = distrustCover()

    /** The AI is about to look ([look]): make sure the camera is on (it wakes Xolo if needed). */
    fun lookingSoon() {
        distrustCover()
        if (brain.state.value.state == PetState.SLEEPING) wakeUp("asked to look")
        updateEyes()
    }

    private fun onCovered(covered: Boolean) {
        coverStale = false // a fresh reading from the sensor
        coverJob?.cancel()
        if (covered) {
            coverJob = scope.launch {
                delay(COVERED_MS)
                val s = brain.state.value.state
                if (s == PetState.IDLE || s == PetState.REACTING || s == PetState.OVERHEATED) goToSleep(SleepReason.COVERED)
            }
        } else if (reason() == SleepReason.COVERED) {
            if (isNight()) sleepReason = SleepReason.NIGHT // at night it stays asleep
            else wakeUp("uncovered")
        }
        updateEyes()
    }

    // ---- Eyes ----

    /** Minutes since the camera last saw you (0 = here now), or null if the camera can't tell. */
    fun minutesSinceSeen(): Int? =
        if (eyes.canSee()) presence.minutesSinceSeen(System.currentTimeMillis()) else null

    private fun onFace(face: SeenFace?) {
        if (face == null) return
        (presence.seen(System.currentTimeMillis()) as? PresenceTracker.Change.Arrived)?.let { a ->
            scope.launch { memory.logEvent(EventKind.ARRIVED, a.awayMinutes?.let { "after $it min away" } ?: "", at = a.at) }
        }
        val now = now()
        val away = now - lastFaceAt
        lastFaceAt = now
        if (!faceVisible) {
            faceVisible = true
            XoloLog.v(TAG) { "face seen (away ${away / 60_000} min, size %.2f)".format(face.size) }
            if (away >= AWAY_MS) maybeGreet()
        }
    }

    private fun maybeGreet() {
        if (isNight()) return // at night a face doesn't wake or greet; wake phrase or touch does
        val now = now()
        if (now - lastGreetAt < GREET_COOLDOWN_MS) return
        val s = brain.state.value.state
        if (s == PetState.LISTENING || s == PetState.THINKING || s == PetState.SPEAKING || chat.ui.value.busy) return
        if (s == PetState.SLEEPING) {
            val r = reason()
            if (r == SleepReason.COVERED || r == SleepReason.FACE_DOWN || r == SleepReason.TOLD) return
            wakeUp("saw you")
        }
        lastGreetAt = now
        XoloLog.i(TAG, "greeting")
        brain.react(if (Random.nextBoolean()) Emotion.HAPPY else Emotion.EXCITED, 6_000)
        say(greetingOverride() ?: Lines.greeting(LocalTime.now().hour), force = true)
        scope.launch {
            delay(4_000)
            afterGreeting()
        }
    }

    /** Camera only when it can be useful: not asleep at night, not covered, not face-down. */
    private fun updateEyes() {
        val s = brain.state.value.state
        val asleep = s == PetState.SLEEPING
        val r = reason()
        val want = !(asleep && (r == SleepReason.NIGHT || r == SleepReason.COVERED || r == SleepReason.FACE_DOWN)) &&
            !(body.covered.value && !coverStale) && !body.faceDown.value
        eyes.setWanted(want)
        eyes.setSlow(asleep)
    }

    // ---- Every few seconds ----

    private fun tick() {
        val now = now()
        val snap = brain.state.value
        if (faceVisible && now - lastFaceAt > FACE_GONE_MS) {
            faceVisible = false
            XoloLog.i(TAG, "face gone")
        }
        // "Left" only counts while the camera is really watching (not while it's off for privacy or sleep).
        val watching = eyes.mode.value == app.xolo.senses.EyesMode.WATCHING
        val resumed = if (watching && !wasWatching) presence.resume(System.currentTimeMillis()) else null
        wasWatching = watching
        if (watching) ((resumed ?: presence.tick(System.currentTimeMillis())) as? PresenceTracker.Change.Left)?.let { l ->
            XoloLog.v(TAG) { "you left (stayed ${l.minutes} min)" }
            scope.launch { memory.logEvent(EventKind.LEFT, "stayed ${l.minutes} min", minutes = l.minutes, at = l.at) }
        }
        val night = isNight()
        if (night != wasNight) {
            wasNight = night
            XoloLog.i(TAG, if (night) "night time" else "morning")
            if (!night && snap.state == PetState.SLEEPING && reason() == SleepReason.NIGHT) {
                wakeUp("morning")
                brain.faceEvent(FaceEvent.YAWN)
            }
        }
        // Nobody around: interactions always count; a face counts only in the daytime.
        val touchedAgo = now - snap.lastInteractionAt
        val aloneFor = if (night) touchedAgo else minOf(touchedAgo, now - lastFaceAt)
        if (snap.state == PetState.IDLE || snap.state == PetState.OVERHEATED) {
            when {
                night && aloneFor >= NIGHT_IDLE_MS -> goToSleep(SleepReason.NIGHT)
                !night && aloneFor >= SLEEP_AFTER_MS -> goToSleep(SleepReason.BORED)
                !night && aloneFor >= BORED_AFTER_MS && now - lastLookAroundAt > lookAroundGap -> {
                    lastLookAroundAt = now
                    lookAroundGap = Random.nextLong(60_000, 150_000)
                    brain.faceEvent(FaceEvent.LOOK_AROUND)
                }
            }
        }
        // Dark room (with a delay both ways, so a passing shadow doesn't count).
        val lux = body.lux.value
        if (lux >= 0f) {
            if (lux < DARK_LUX) { brightSince = -1; if (darkSince < 0) darkSince = now } else darkSince = -1
            if (lux > BRIGHT_LUX) { if (brightSince < 0) brightSince = now } else brightSince = -1
            if (!dark && darkSince >= 0 && now - darkSince >= DARK_MS) { dark = true; XoloLog.i(TAG, "room is dark") }
            if (dark && brightSince >= 0 && now - brightSince >= BRIGHT_MS) { dark = false; XoloLog.i(TAG, "room is light") }
        }
        val sleepy = night || dark || (!night && aloneFor >= SLEEPY_AFTER_MS)
        brain.setMood(if (sleepy) Emotion.SLEEPY else Emotion.NEUTRAL)
        updateEyes()
        _status.value = describe(now, night, aloneFor)
    }

    private fun describe(now: Long, night: Boolean, aloneFor: Long): String {
        val face = eyes.face.value
        val faceLine = when {
            face != null && now - face.at < FACE_GONE_MS ->
                "Face: seen at x %.2f, y %.2f, size %.2f".format(face.x, face.y, face.size)
            else -> "Face: not seen (last ${(now - lastFaceAt) / 1000 / 60} min ago)"
        }
        val lux = body.lux.value
        return listOf(
            faceLine,
            "Alone for ${aloneFor / 60_000} min (bored 5, sleepy 15, sleep 30)",
            "Light: ${if (lux < 0) "no sensor" else "%.0f lux".format(lux)}${if (dark) " (dark)" else ""}" +
                ", covered: ${if (body.covered.value) "yes" else "no"}, face-down: ${if (body.faceDown.value) "yes" else "no"}",
            "Night %02d:00–%02d:00: %s".format(nightStart, nightEnd, if (night) "yes" else "no") +
                (reason()?.let { ", asleep because: ${it.name.lowercase().replace('_', ' ')}" } ?: ""),
        ).joinToString("\n")
    }

    // ---- Helpers ----

    private fun reason(): SleepReason? =
        if (brain.state.value.state == PetState.SLEEPING) sleepReason else null

    private fun goToSleep(why: SleepReason) {
        if (brain.state.value.state == PetState.SLEEPING && sleepReason == why) return
        sleepReason = why
        XoloLog.i(TAG, "falls asleep (${why.name.lowercase()})")
        brain.sleep()
        updateEyes()
    }

    private fun wakeUp(why: String) {
        XoloLog.i(TAG, "wakes up ($why)")
        sleepReason = null
        brain.wake()
        updateEyes()
    }

    /** Say a short line, unless Xolo is in a conversation or just said something. */
    private fun say(line: String, force: Boolean = false) {
        if (!words || !speaker.isReady() || chat.ui.value.busy) return
        val s = brain.state.value.state
        if (s == PetState.LISTENING || s == PetState.THINKING || s == PetState.SPEAKING) return
        val now = now()
        if (!force && now - lastWordsAt < WORDS_GAP_MS) return
        if (speaker.speaking.value) { if (!force) return; speaker.stop() }
        lastWordsAt = now
        XoloLog.v(TAG) { "says: $line" }
        scope.launch {
            speaker.say(line)
            speaker.finish()
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private companion object {
        const val TAG = "Senses"
        const val TICK_MS = 2_000L
        const val AWAY_MS = 10 * 60_000L          // away this long → greeting when you come back
        const val GREET_COOLDOWN_MS = 30 * 60_000L
        const val FACE_GONE_MS = 3_000L
        const val BORED_AFTER_MS = 5 * 60_000L
        const val SLEEPY_AFTER_MS = 15 * 60_000L
        const val SLEEP_AFTER_MS = 30 * 60_000L
        const val NIGHT_IDLE_MS = 2 * 60_000L     // at night: back to sleep 2 min after the last touch/talk
        const val COVERED_MS = 3_000L
        const val DARK_LUX = 5f
        const val BRIGHT_LUX = 15f
        const val DARK_MS = 30_000L
        const val BRIGHT_MS = 10_000L
        const val TAPS_WINDOW_MS = 2_000L
        const val ANNOYED_TAPS = 4
        const val STROKES_WINDOW_MS = 4_000L
        const val LOVE_STROKES = 4
        const val PET_REFRESH_MS = 2_000L
        const val WORDS_GAP_MS = 2_500L
    }
}
