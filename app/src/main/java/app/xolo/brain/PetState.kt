package app.xolo.brain

import android.os.SystemClock

/** What Xolo is doing right now. Owned by [PetBrain]. */
enum class PetState {
    SLEEPING, IDLE, NOTICING, LISTENING, THINKING, SPEAKING, REACTING, OVERHEATED, LOW_POWER,
}

/** How Xolo feels right now. [tag] is the word used in LLM emotion tags like `[happy]`. */
enum class Emotion(val tag: String) {
    NEUTRAL("neutral"),
    HAPPY("happy"),
    EXCITED("excited"),
    SAD("sad"),
    SURPRISED("surprised"),
    CURIOUS("curious"),
    SLEEPY("sleepy"),
    ANNOYED("annoyed"),
    LOVE("love"),
    DIZZY("dizzy"),
    THINKING("thinking"),
    OVERHEATED("overheated");

    companion object {
        fun fromTag(tag: String): Emotion? =
            entries.firstOrNull { it.tag.equals(tag.trim(), ignoreCase = true) }
    }
}

/** Everything the face (and later the rest of the app) needs to know, as one value. */
data class PetSnapshot(
    val state: PetState = PetState.IDLE,
    val emotion: Emotion = Emotion.NEUTRAL,
    /** elapsedRealtime of the last interaction (used to dim the screen when idle). */
    val lastInteractionAt: Long = SystemClock.elapsedRealtime(),
)

/** One-off things the face should act out, that are not a lasting state. */
enum class FaceEvent { YAWN, LOOK_AROUND }
