package app.xolo.memory

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryRulesTest {
    private val min = 60_000L

    @Test fun arriveStayAndLeave() {
        val p = PresenceTracker(leaveAfterMs = 5 * min)
        assertEquals(PresenceTracker.Change.Arrived(0, null), p.seen(0))
        assertNull(p.seen(1 * min))
        assertNull(p.tick(3 * min))           // looked away for 2 min: still here
        assertNull(p.seen(40 * min))
        assertEquals(0, p.minutesSinceSeen(41 * min))
        assertNull(p.tick(44 * min))
        assertEquals(PresenceTracker.Change.Left(40 * min, 40), p.tick(45 * min))
        assertNull(p.tick(50 * min))          // only once
        assertEquals(20, p.minutesSinceSeen(60 * min))
        assertEquals(PresenceTracker.Change.Arrived(70 * min, 30), p.seen(70 * min))
    }

    @Test fun pauseIsNotLeaving() {
        val p = PresenceTracker(leaveAfterMs = 5 * min)
        p.seen(0)
        // camera off for 3 min: a short pause, still here
        assertNull(p.resume(3 * min))
        assertNull(p.tick(4 * min))
        assertEquals(PresenceTracker.Change.Left(3 * min, 3), p.tick(8 * min))
    }

    @Test fun longPauseEndsAtLastSighting() {
        val p = PresenceTracker(leaveAfterMs = 5 * min)
        p.seen(0)
        p.seen(30 * min)
        // night / privacy from 31 min to 8 hours: you left when last seen, the night isn't part of the stay
        assertEquals(PresenceTracker.Change.Left(30 * min, 30), p.resume(480 * min))
        assertNull(p.tick(481 * min))
        assertEquals(PresenceTracker.Change.Arrived(490 * min, 460), p.seen(490 * min))
    }

    @Test fun neverSeen() {
        val p = PresenceTracker()
        assertNull(p.tick(100 * min))
        assertNull(p.minutesSinceSeen(100 * min))
    }

    @Test fun rememberThat() {
        assertEquals("Sanjay's sister is called Priya", FactText.extract("Remember that my sister is called Priya", "Sanjay"))
        assertEquals("Sanjay has an exam on Friday", FactText.extract("Xolo, please remember I have an exam on Friday.", "Sanjay"))
        assertEquals("Sanjay is allergic to peanuts", FactText.extract("Can you remember that I'm allergic to peanuts?", "Sanjay"))
        assertEquals("Sanjay was born in Pune", FactText.find("set a timer for 5 minutes and remember that I was born in Pune", "Sanjay")?.text)
        val both = FactText.find("remember that my sister is called Priya and set a timer for 5 minutes", "Sanjay")
        assertEquals("Sanjay's sister is called Priya", both?.text)
        assertEquals("set a timer for 5 minutes", both?.rest)
        assertEquals(26, FactText.find("set a timer for 5 minutes and remember that I was born in Pune", "Sanjay")?.start)
    }

    @Test fun notFacts() {
        assertNull(FactText.extract("What is the time?", "Sanjay"))
        assertNull(FactText.extract("Do you remember what I told you?", "Sanjay"))
        assertNull(FactText.extract("Remember me", "Sanjay"))
        assertNull(FactText.extract("Remember this", "Sanjay"))
        assertNull(FactText.extract("I can't remember", "Sanjay"))
        assertNull(FactText.extract("Remember to call mom at 6", "Sanjay")) // a reminder (skill), not a fact
        assertNull(FactText.extract("Can you remember what my sister's name is", "Sanjay"))
        assertNull(FactText.extract("Remember when we went to Goa", "Sanjay"))
    }

    @Test fun thirdPerson() {
        val t = FactText.toThirdPerson("I think my cat likes me", "Sanjay")
        assertEquals("Sanjay thinks Sanjay's cat likes Sanjay", t)
        assertTrue(FactText.toThirdPerson("I'm tired", "Sanjay").startsWith("Sanjay is"))
    }

    @Test fun whenLabels() {
        val zone = java.time.ZoneId.of("Europe/Berlin")
        fun at(d: Int, h: Int, m: Int) = java.time.ZonedDateTime.of(2026, 12, d, h, m, 0, 0, zone).toInstant().toEpochMilli()
        val now = at(11, 15, 0)
        assertEquals("today 14:05", WhenLabel.of(at(11, 14, 5), now, zone))
        assertEquals("yesterday 09:30", WhenLabel.of(at(10, 9, 30), now, zone))
        assertEquals("Wed 9 Dec 18:00", WhenLabel.of(at(9, 18, 0), now, zone))
    }
}
