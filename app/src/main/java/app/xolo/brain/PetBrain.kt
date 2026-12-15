package app.xolo.brain

import android.os.SystemClock
import app.xolo.debug.XoloLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The central state machine. Everything that happens to Xolo becomes a call here,
 * and everything that shows Xolo (the face, later the voice and body) follows [state].
 *
 * Phase 1 only has reactions, sleep and wake. Later phases add listening, thinking,
 * speaking, overheating and so on.
 */
class PetBrain(private val scope: CoroutineScope) {

    private val _state = MutableStateFlow(PetSnapshot())
    val state: StateFlow<PetSnapshot> = _state.asStateFlow()

    private val _faceEvents = MutableSharedFlow<FaceEvent>(extraBufferCapacity = 8)
    val faceEvents: SharedFlow<FaceEvent> = _faceEvents.asSharedFlow()

    private var reactionJob: Job? = null

    /** Phase 6: the phone is hot. Xolo shows a sweaty face and its brain rests. */
    @Volatile var hot = false
        private set

    fun overheat(on: Boolean) {
        if (on == hot) return
        hot = on
        reactionJob?.cancel()
        XoloLog.i(TAG, if (on) "overheated" else "cooled down")
        _state.update {
            if (on && it.state == PetState.SLEEPING) it // keeps sleeping; it wakes up sweaty
            else if (on) it.copy(state = PetState.OVERHEATED, emotion = Emotion.OVERHEATED)
            else if (it.state == PetState.OVERHEATED) it.copy(state = PetState.IDLE, emotion = mood)
            else it
        }
    }

    /** Where Xolo goes when nothing else is happening: idle, or overheated while hot. */
    private fun rest(s: PetSnapshot, touched: Boolean = false): PetSnapshot {
        val base = if (hot) s.copy(state = PetState.OVERHEATED, emotion = Emotion.OVERHEATED) else s.copy(state = PetState.IDLE, emotion = mood)
        return if (touched) base.copy(lastInteractionAt = now()) else base
    }

    /** The resting emotion when nothing else is going on (sleepy at night or in the dark). */
    var mood: Emotion = Emotion.NEUTRAL
        private set

    fun setMood(emotion: Emotion) {
        if (emotion == mood) return
        mood = emotion
        XoloLog.i(TAG, "mood ${emotion.tag}")
        _state.update { if (it.state == PetState.IDLE) it.copy(emotion = emotion) else it }
    }

    /** Show [emotion] for [holdMs], then calm down to neutral. */
    fun react(emotion: Emotion, holdMs: Long = 8_000) {
        reactionJob?.cancel()
        _state.update {
            it.copy(state = PetState.REACTING, emotion = emotion, lastInteractionAt = now())
        }
        XoloLog.i(TAG, "react ${emotion.tag}")
        reactionJob = scope.launch {
            delay(holdMs)
            _state.update { rest(it) }
        }
    }

    fun sleep() {
        reactionJob?.cancel()
        _state.update { it.copy(state = PetState.SLEEPING, emotion = Emotion.SLEEPY) }
        XoloLog.i(TAG, "sleep")
    }

    fun wake() {
        reactionJob?.cancel()
        _state.update { rest(it, touched = true) }
        XoloLog.i(TAG, "wake")
    }

    /** Heard the wake word (or a follow-up window is open): eyes wide, waiting for words. */
    fun listening() {
        reactionJob?.cancel()
        _state.update {
            it.copy(state = PetState.LISTENING, emotion = Emotion.NEUTRAL, lastInteractionAt = now())
        }
        XoloLog.i(TAG, "listening")
    }

    /** Waiting for the language model. */
    fun thinking() {
        reactionJob?.cancel()
        _state.update {
            it.copy(state = PetState.THINKING, emotion = Emotion.THINKING, lastInteractionAt = now())
        }
    }

    /** The reply is coming in (Phase 3: spoken aloud). */
    fun speaking(emotion: Emotion) {
        reactionJob?.cancel()
        _state.update { it.copy(state = PetState.SPEAKING, emotion = emotion, lastInteractionAt = now()) }
    }

    /** Back to a calm, neutral idle (e.g. a reply was stopped). */
    fun calm() {
        reactionJob?.cancel()
        _state.update { rest(it, touched = true) }
    }

    /** Someone touched or used the app: keeps the screen bright for a while. */
    fun touch() {
        _state.update { it.copy(lastInteractionAt = now()) }
    }

    fun faceEvent(event: FaceEvent) {
        _faceEvents.tryEmit(event)
        touch()
    }

    private fun now() = SystemClock.elapsedRealtime()

    private companion object { const val TAG = "Brain" }
}
