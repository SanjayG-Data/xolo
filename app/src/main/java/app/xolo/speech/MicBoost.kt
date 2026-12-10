package app.xolo.speech

import kotlin.math.abs
import kotlin.math.min

/**
 * Makes quiet (far-away) speech louder, without making loud (near) speech clip.
 * The microphone source Xolo uses has no automatic volume control of its own.
 *
 * Per 32 ms chunk: aim for a peak of [TARGET_PEAK]. The gain drops at once when the
 * sound gets loud, and rises slowly (about x2 per second) when it gets quiet again.
 * Never above [maxGain], never below 1 (Xolo never makes sound quieter).
 */
class MicBoost(var maxGain: Float) {
    var gain = 1f
        private set

    fun process(x: FloatArray) {
        var peak = 0f
        for (v in x) { val a = abs(v); if (a > peak) peak = a }
        val desired = if (peak > 1e-4f) min(maxGain, TARGET_PEAK / peak) else maxGain
        gain = (if (desired < gain) desired else min(desired, gain * RELEASE)).coerceAtLeast(1f)
        if (gain > 1f) for (i in x.indices) x[i] = (x[i] * gain).coerceIn(-1f, 1f)
    }

    companion object {
        const val TARGET_PEAK = 0.5f
        private const val RELEASE = 1.02f // per 32 ms chunk
    }
}
