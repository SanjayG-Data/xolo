package app.xolo.senses

import kotlin.math.sqrt

enum class MotionEvent { SHAKEN, PICKED_UP, FACE_DOWN, FACE_UP }

/**
 * Turns accelerometer samples (m/s², including gravity; time in ms) into events.
 * Pure logic, no Android, so it can be tested on the computer.
 *
 * - SHAKEN: 3 strong jolts within 1.2 s.
 * - PICKED_UP: after lying still for 3 s, the phone tilts by more than 25°.
 *   (A bump on the desk shakes it but doesn't tilt it, so it doesn't count.)
 * - FACE_DOWN / FACE_UP: the screen faces the desk for 1.5 s / is turned back up.
 */
class MotionDetector {
    private var gx = 0f
    private var gy = 0f
    private var gz = 0f
    private var started = false

    private val peaks = ArrayDeque<Long>()
    private var lastPeakAt = Long.MIN_VALUE / 2
    private var shakeQuietUntil = Long.MIN_VALUE / 2

    private var stillSince = 0L
    private var armed = false // lying still long enough that a tilt means "picked up"
    private val rest = FloatArray(3)

    private var downSince = -1L
    var faceDown = false
        private set

    fun feed(x: Float, y: Float, z: Float, t: Long): MotionEvent? {
        if (!started) {
            gx = x; gy = y; gz = z; started = true; stillSince = t
            return null
        }
        // Slow-moving average = gravity; what's left = how hard the phone is being moved.
        gx += ALPHA * (x - gx); gy += ALPHA * (y - gy); gz += ALPHA * (z - gz)
        val lx = x - gx; val ly = y - gy; val lz = z - gz
        val jolt = sqrt(lx * lx + ly * ly + lz * lz)
        val g = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.1f)

        // Shake
        if (jolt > SHAKE_JOLT && t - lastPeakAt > 100) {
            lastPeakAt = t
            peaks.addLast(t)
        }
        while (peaks.isNotEmpty() && t - peaks.first() > SHAKE_WINDOW_MS) peaks.removeFirst()
        if (peaks.size >= 3 && t >= shakeQuietUntil) {
            peaks.clear()
            shakeQuietUntil = t + 3_000
            armed = false
            stillSince = t
            return MotionEvent.SHAKEN
        }

        // Face down / up
        val zShare = gz / g
        if (zShare < -0.85f) {
            if (downSince < 0) downSince = t
            if (!faceDown && t - downSince >= FACE_DOWN_MS) { faceDown = true; return MotionEvent.FACE_DOWN }
        } else {
            downSince = -1
            if (faceDown && zShare > -0.5f) { faceDown = false; return MotionEvent.FACE_UP }
        }

        // Picked up
        if (jolt > STILL_JOLT) stillSince = t
        if (t - stillSince >= STILL_MS) {
            armed = true
            rest[0] = gx / g; rest[1] = gy / g; rest[2] = gz / g
        } else if (armed) {
            val cos = (gx * rest[0] + gy * rest[1] + gz * rest[2]) / g
            if (cos < TILT_COS) {
                armed = false
                return MotionEvent.PICKED_UP
            }
        }
        return null
    }

    companion object {
        private const val ALPHA = 0.1f // at ~50 samples/s: gravity follows within ~0.2 s
        const val SHAKE_JOLT = 12f
        private const val SHAKE_WINDOW_MS = 1_200L
        private const val STILL_JOLT = 0.6f
        private const val STILL_MS = 3_000L
        private const val FACE_DOWN_MS = 1_500L
        private val TILT_COS = kotlin.math.cos(Math.toRadians(25.0)).toFloat()
    }
}
