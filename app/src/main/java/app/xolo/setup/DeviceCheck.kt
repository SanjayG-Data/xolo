package app.xolo.setup

/** How well this phone can run Xolo. */
enum class Fit { GOOD, OK, WEAK, TOO_WEAK }

data class DeviceAdvice(val fit: Fit, val modelId: String, val modelName: String, val text: String)

/**
 * Picks a brain model from the phone's memory (plain rules, unit-tested).
 * Android reports a bit less than the number on the box: an 8 GB phone shows about 7.3–7.6 GB.
 * Measured: Gemma 4 E2B plus voice and camera uses about 2.4 GB on a Galaxy S23 (8 GB).
 */
object DeviceCheck {
    const val E4B_MIN_MB = 10_500L   // phones sold with 12 GB or more
    const val E2B_MIN_MB = 7_000L    // 8 GB phones
    const val QWEN_MIN_MB = 5_200L   // 6 GB phones
    const val ABSOLUTE_MIN_MB = 3_500L

    fun advise(totalRamMb: Long, chip: String): DeviceAdvice {
        val gb = "%.1f GB".format(totalRamMb / 1024.0)
        val chipText = chip.ifBlank { "unknown chip" }
        return when {
            totalRamMb >= E4B_MIN_MB -> DeviceAdvice(
                Fit.GOOD, "gemma4-e4b", "Gemma 4 E4B",
                "This phone has $gb of memory ($chipText). It can run the bigger Gemma 4 E4B (smarter, a bit slower). " +
                    "Gemma 4 E2B also works and answers faster.",
            )
            totalRamMb >= E2B_MIN_MB -> DeviceAdvice(
                Fit.GOOD, "gemma4-e2b", "Gemma 4 E2B",
                "This phone has $gb of memory ($chipText). Gemma 4 E2B is the best fit.",
            )
            totalRamMb >= QWEN_MIN_MB -> DeviceAdvice(
                Fit.OK, "qwen3-1.7b", "Qwen3 1.7B",
                "This phone has $gb of memory ($chipText). Use the small Qwen3 1.7B: Gemma may not fit next to the voice and camera.",
            )
            totalRamMb >= ABSOLUTE_MIN_MB -> DeviceAdvice(
                Fit.WEAK, "qwen3-1.7b", "Qwen3 1.7B",
                "This phone has only $gb of memory ($chipText). Xolo may be slow or be closed by Android. " +
                    "Try Qwen3 1.7B and turn the camera off.",
            )
            else -> DeviceAdvice(
                Fit.TOO_WEAK, "qwen3-1.7b", "Qwen3 1.7B",
                "This phone has only $gb of memory ($chipText). That is probably too little for an AI brain on the phone. " +
                    "The face, timers, alarms and reminders still work without it.",
            )
        }
    }
}
