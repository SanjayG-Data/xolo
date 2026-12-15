package app.xolo.system

/** How warm the phone is. */
enum class Heat { COOL, WARM, HOT }

/** When is the phone warm or hot? With a gap between going up and coming down, so it doesn't flicker. */
object HeatRules {
    // Android's thermal status numbers (PowerManager.THERMAL_STATUS_*).
    const val LIGHT = 1
    const val MODERATE = 2
    const val SEVERE = 3

    const val WARM_C = 42f
    const val HOT_C = 46f
    /** Cool down this much below a limit before it counts as cooler again. */
    const val GAP_C = 2f

    fun next(now: Heat, thermal: Int, batteryC: Float?): Heat {
        val t = batteryC ?: 0f
        val hotNow = thermal >= SEVERE || t >= HOT_C
        val warmNow = thermal >= MODERATE || t >= WARM_C
        return when (now) {
            Heat.HOT -> when {
                hotNow || t >= HOT_C - GAP_C -> Heat.HOT
                warmNow || t >= WARM_C - GAP_C -> Heat.WARM
                else -> Heat.COOL
            }
            Heat.WARM -> when {
                hotNow -> Heat.HOT
                warmNow || t >= WARM_C - GAP_C -> Heat.WARM
                else -> Heat.COOL
            }
            Heat.COOL -> when {
                hotNow -> Heat.HOT
                warmNow -> Heat.WARM
                else -> Heat.COOL
            }
        }
    }
}
