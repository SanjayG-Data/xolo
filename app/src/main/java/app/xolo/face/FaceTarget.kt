package app.xolo.face

import androidx.compose.ui.graphics.Color
import app.xolo.brain.Emotion
import app.xolo.brain.PetState

/** Soft cyan, not pure white: easier on an AMOLED panel that is on all day. */
val EyeCyan = Color(0xFF4FE3F0)

/**
 * The shape of the face for one emotion. The face springs smoothly from one
 * target to the next. Sizes are relative (1 = normal), so this works on any screen.
 */
data class FaceTarget(
    /** How open the eyes are (1 open, 0.05 shut). */
    val open: Float = 1f,
    val width: Float = 1f,
    val height: Float = 1f,
    /** Top eyelid: how much of the eye it covers (0..1) and its angle in degrees
     *  (positive = inner corners down = angry; negative = outer corners down = sad). */
    val lidTop: Float = 0f,
    val lidAngle: Float = 0f,
    /** Bottom cut that makes "smiling" ^ ^ eyes (0..1). */
    val lidBottom: Float = 0f,
    /** Moves both eyes up (-) or down (+), in eye heights. */
    val offsetY: Float = 0f,
    val leftScale: Float = 1f,
    val rightScale: Float = 1f,
    /** Head tilt in degrees. */
    val tilt: Float = 0f,
    /** Where the eyes look (-1..1). Added to the idle glances. */
    val gazeX: Float = 0f,
    val gazeY: Float = 0f,
    // Extras, 0 = hidden, 1 = fully shown
    val heart: Float = 0f,
    val spiral: Float = 0f,
    val sweat: Float = 0f,
    val zzz: Float = 0f,
    val dots: Float = 0f,
    /** Happy bouncing and wobbly swaying. */
    val bounce: Float = 0f,
    val wobble: Float = 0f,
    /** Overall brightness of the drawing (1 = normal). */
    val dim: Float = 1f,
    val color: Color = EyeCyan,
) {
    fun toArray() = floatArrayOf(
        open, width, height, lidTop, lidAngle, lidBottom, offsetY, leftScale, rightScale,
        tilt, gazeX, gazeY, heart, spiral, sweat, zzz, dots, bounce, wobble, dim,
    )

    companion object {
        // Indexes into toArray(), in the same order.
        const val OPEN = 0; const val WIDTH = 1; const val HEIGHT = 2
        const val LID_TOP = 3; const val LID_ANGLE = 4; const val LID_BOTTOM = 5
        const val OFFSET_Y = 6; const val LEFT_SCALE = 7; const val RIGHT_SCALE = 8
        const val TILT = 9; const val GAZE_X = 10; const val GAZE_Y = 11
        const val HEART = 12; const val SPIRAL = 13; const val SWEAT = 14; const val ZZZ = 15
        const val DOTS = 16; const val BOUNCE = 17; const val WOBBLE = 18; const val DIM = 19
        const val COUNT = 20

        val NEUTRAL = FaceTarget()

        /** Attentive: clearly bigger, brighter, looking straight at you (FaceView adds a slow pulse). */
        val LISTENING = FaceTarget(
            width = 1.2f, height = 1.4f, offsetY = -0.06f, color = Color(0xFFA8F7FF),
        )

        fun forState(state: PetState, emotion: Emotion): FaceTarget = when (state) {
            PetState.SLEEPING -> FaceTarget(open = 0.06f, offsetY = 0.15f, zzz = 1f, dim = 0.45f)
            PetState.OVERHEATED -> forEmotion(Emotion.OVERHEATED)
            PetState.LISTENING -> LISTENING
            else -> forEmotion(emotion)
        }

        fun forEmotion(emotion: Emotion): FaceTarget = when (emotion) {
            Emotion.NEUTRAL -> NEUTRAL
            Emotion.HAPPY -> FaceTarget(lidBottom = 0.45f, offsetY = -0.05f, bounce = 0.25f)
            Emotion.EXCITED -> FaceTarget(
                width = 1.12f, height = 1.15f, lidBottom = 0.3f, offsetY = -0.08f, bounce = 1f,
            )
            Emotion.SAD -> FaceTarget(
                height = 0.9f, lidTop = 0.35f, lidAngle = -18f, offsetY = 0.12f, gazeY = 0.5f,
                color = Color(0xFF5AA9F0),
            )
            Emotion.SURPRISED -> FaceTarget(width = 1.15f, height = 1.25f, offsetY = -0.05f)
            Emotion.CURIOUS -> FaceTarget(
                leftScale = 1.12f, rightScale = 0.85f, tilt = -8f, lidTop = 0.08f, gazeX = 0.3f,
            )
            Emotion.SLEEPY -> FaceTarget(
                lidTop = 0.55f, lidAngle = -5f, offsetY = 0.08f, gazeY = 0.3f, dim = 0.8f,
            )
            Emotion.ANNOYED -> FaceTarget(
                height = 0.95f, lidTop = 0.42f, lidAngle = 20f, color = Color(0xFFFFA25A),
            )
            Emotion.LOVE -> FaceTarget(heart = 1f, bounce = 0.35f, color = Color(0xFFFF6FA8))
            Emotion.DIZZY -> FaceTarget(spiral = 1f, wobble = 1f)
            Emotion.THINKING -> FaceTarget(
                lidTop = 0.18f, rightScale = 0.9f, gazeX = 0.6f, gazeY = -0.6f, dots = 1f,
            )
            Emotion.OVERHEATED -> FaceTarget(
                height = 0.95f, lidTop = 0.3f, lidAngle = -10f, sweat = 1f, wobble = 0.3f,
                color = Color(0xFFFF7A45),
            )
        }
    }
}
