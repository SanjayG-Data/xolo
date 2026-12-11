package app.xolo.senses

import app.xolo.brain.Lines
import app.xolo.brain.NightSchedule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class SensesTest {
    private val g = 9.81f

    /** Feeds [ms] of samples at 50 per second; returns the events that came out. */
    private fun MotionDetector.run(fromMs: Long, ms: Long, sample: (Long) -> FloatArray): List<MotionEvent> {
        val out = ArrayList<MotionEvent>()
        var t = fromMs
        while (t < fromMs + ms) {
            val a = sample(t)
            feed(a[0], a[1], a[2], t)?.let { out += it }
            t += 20
        }
        return out
    }

    private val flatUp: (Long) -> FloatArray = { floatArrayOf(0f, 0f, g) }

    @Test fun lyingStillGivesNothing() {
        val d = MotionDetector()
        assertTrue(d.run(0, 20_000, flatUp).isEmpty())
    }

    @Test fun shakingIsNoticed() {
        val d = MotionDetector()
        d.run(0, 5_000, flatUp)
        // Strong back-and-forth along x, 5 times a second.
        val events = d.run(5_000, 1_500) { t -> floatArrayOf(25f * sin(t / 1000.0 * 2 * Math.PI * 5).toFloat(), 0f, g) }
        assertTrue(events.toString(), MotionEvent.SHAKEN in events)
    }

    @Test fun aBumpOnTheDeskIsNotAShakeOrAPickUp() {
        val d = MotionDetector()
        d.run(0, 5_000, flatUp)
        val events = d.run(5_000, 40) { floatArrayOf(0f, 0f, g + 15f) } + d.run(5_040, 3_000, flatUp)
        assertTrue(events.toString(), events.isEmpty())
    }

    @Test fun pickingUpIsNoticed() {
        val d = MotionDetector()
        d.run(0, 5_000, flatUp)
        // Lifted with small hand jitter and tilted 60° towards you over half a second.
        val events = d.run(5_000, 2_000) { t ->
            val k = ((t - 5_000) / 500f).coerceAtMost(1f)
            val angle = Math.toRadians(60.0 * k)
            val jitter = if ((t / 20) % 2 == 0L) 1.2f else -1.2f
            floatArrayOf(jitter, (g * sin(angle)).toFloat(), (g * cos(angle)).toFloat())
        }
        assertEquals(listOf(MotionEvent.PICKED_UP), events)
    }

    @Test fun faceDownAndBackUp() {
        val d = MotionDetector()
        d.run(0, 3_000, flatUp)
        val down = d.run(3_000, 3_000) { floatArrayOf(0f, 0f, -g) }
        assertTrue(down.toString(), MotionEvent.FACE_DOWN in down)
        assertTrue(d.faceDown)
        val up = d.run(6_000, 2_000, flatUp)
        assertTrue(up.toString(), MotionEvent.FACE_UP in up)
        assertFalse(d.faceDown)
    }

    @Test fun nightOverMidnight() {
        fun night(h: Int, m: Int = 0) = NightSchedule.isNight(h * 60 + m, 23, 7)
        assertTrue(night(23))
        assertTrue(night(2, 30))
        assertTrue(night(6, 59))
        assertFalse(night(7))
        assertFalse(night(12))
        assertFalse(night(22, 59))
    }

    @Test fun nightSameDayAndOff() {
        assertTrue(NightSchedule.isNight(3 * 60, 1, 6))
        assertFalse(NightSchedule.isNight(7 * 60, 1, 6))
        assertFalse(NightSchedule.isNight(3 * 60, 5, 5)) // same hour = no night
    }

    @Test fun linesDontRepeatAtOnce() {
        var last = Lines.tap()
        repeat(30) {
            val next = Lines.tap()
            assertNotEquals(last, next)
            last = next
        }
        assertTrue(Lines.greeting(8, "Sanjay").contains("Sanjay"))
    }
}
