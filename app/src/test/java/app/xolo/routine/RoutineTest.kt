package app.xolo.routine

import app.xolo.memory.EventKind
import app.xolo.memory.MemoryEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset

class RoutineTest {
    private val zone = ZoneOffset.UTC
    private var id = 0L
    private fun ms(t: LocalDateTime) = t.toInstant(zone).toEpochMilli()
    private fun arrived(t: LocalDateTime) = MemoryEvent(id++, ms(t), EventKind.ARRIVED, "", null)
    private fun left(t: LocalDateTime, minutes: Int) = MemoryEvent(id++, ms(t), EventKind.LEFT, "", minutes)
    private fun chat(t: LocalDateTime) = MemoryEvent(id++, ms(t), EventKind.CHAT, "talked", 3)

    /** Mon 7 Dec 2026 … : a day at the desk from [start] to [end] (end may be after midnight). */
    private fun workDay(day: LocalDate, start: LocalTime, end: LocalDateTime): List<MemoryEvent> {
        val s = day.atTime(start)
        val mins = java.time.Duration.between(s, end).toMinutes().toInt()
        return listOf(arrived(s), chat(s.plusMinutes(30)), left(end, mins))
    }

    private val mon = LocalDate.of(2026, 12, 7)

    @Test fun dayStartsAtFour() {
        assertEquals(mon, Patterns.dayOf(mon.plusDays(1).atTime(3, 30)))
        assertEquals(mon.plusDays(1), Patterns.dayOf(mon.plusDays(1).atTime(4, 0)))
    }

    @Test fun usualTimes() {
        val events = buildList {
            addAll(workDay(mon, LocalTime.of(9, 2), mon.atTime(18, 0)))
            addAll(workDay(mon.plusDays(1), LocalTime.of(8, 55), mon.plusDays(1).atTime(18, 30)))
            addAll(workDay(mon.plusDays(2), LocalTime.of(9, 10), mon.plusDays(3).atTime(0, 30))) // worked past midnight
            addAll(workDay(mon.plusDays(3), LocalTime.of(9, 5), mon.plusDays(3).atTime(17, 45)))
            addAll(workDay(mon.plusDays(5), LocalTime.of(11, 0), mon.plusDays(5).atTime(13, 0))) // Saturday
        }
        val r = Patterns.routine(events, zone)
        assertEquals(LocalTime.of(9, 5), r.weekdayStart)
        // ends: 17:45, 18:00, 18:30, 00:30 → middle (counted from 04:00) is 18:30
        assertEquals(LocalTime.of(18, 30), r.weekdayEnd)
        assertNull(r.weekendStart) // only one weekend day
        assertEquals(4, r.weekdaysSeen)
        assertEquals(1, r.weekendDaysSeen)
        assertTrue(r.describe("Sanjay").startsWith("Sanjay usually starts around 9:05 on weekdays"))
        assertEquals(LocalTime.of(9, 5), r.startOn(mon))
        assertNull(r.startOn(mon.plusDays(5)))
    }

    @Test fun tooFewDaysIsNoRoutine() {
        val r = Patterns.routine(workDay(mon, LocalTime.of(9, 0), mon.atTime(17, 0)), zone)
        assertNull(r.weekdayStart)
        assertEquals("", r.describe("Sanjay"))
    }

    @Test fun week() {
        val events = buildList {
            addAll(workDay(mon, LocalTime.of(9, 0), mon.atTime(17, 0)))
            addAll(workDay(mon.plusDays(1), LocalTime.of(9, 0), mon.plusDays(1).atTime(23, 15))) // late
            addAll(workDay(mon.plusDays(2), LocalTime.of(10, 0), mon.plusDays(2).atTime(16, 0)))
        }
        val w = Patterns.week(events, Routine(), mon.plusDays(3).atTime(12, 0), zone)
        assertEquals(3, w.days.size)
        assertEquals(8 * 60 + (14 * 60 + 15) + 6 * 60, w.totalMinutes)
        assertEquals(1, w.lateDays)
        assertEquals(3, w.chats)
        val note = Patterns.weekNote(w, "Sanjay")
        assertTrue(note, note.contains("at the desk on 3 days"))
        assertTrue(note, note.contains("worked late on 1 day,"))
        assertTrue(note, note.contains("latest finish 23:15 on Tuesday"))
        assertTrue(Patterns.weekNote(Patterns.week(emptyList(), Routine(), mon.atTime(12, 0), zone), "Sanjay").contains("no record"))
    }

    @Test fun weekQuestions() {
        assertTrue(Patterns.isWeekQuestion("tell me about my week"))
        assertTrue(Patterns.isWeekQuestion("Xolo, how was my week?"))
        assertTrue(Patterns.isWeekQuestion("what was my week like"))
        assertTrue(Patterns.isWeekQuestion("can you summarize this week"))
        assertFalse(Patterns.isWeekQuestion("I have an exam next week"))
        assertFalse(Patterns.isWeekQuestion("what day of the week is it"))
    }

    @Test fun habits() {
        val r = Routine(weekdayStart = LocalTime.of(9, 5), weekdayEnd = LocalTime.of(18, 30), sessionMinutes = 50, weekdaysSeen = 6)
        val h = Habits.next(r, "Sanjay", emptyMap())!!
        assertEquals("weekday_start", h.key)
        assertEquals("You usually start around 9:05 on weekdays, right?", h.question)
        assertEquals("Sanjay usually starts around 9:05 on weekdays", h.fact)
        // asked already (same time) → next habit
        assertEquals("weekday_end", Habits.next(r, "Sanjay", mapOf("weekday_start" to "9:05"))!!.key)
        // asked at 9:00, now 9:05: not changed enough → still skipped
        assertEquals("weekday_end", Habits.next(r, "Sanjay", mapOf("weekday_start" to "9:00"))!!.key)
        // asked at 7:30: changed a lot → ask again
        assertEquals("weekday_start", Habits.next(r, "Sanjay", mapOf("weekday_start" to "7:30"))!!.key)
        assertEquals("session", Habits.next(r, "Sanjay", mapOf("weekday_start" to "9:05", "weekday_end" to "18:30"))!!.key)
        assertNull(Habits.next(r.copy(weekdaysSeen = 3), "Sanjay", emptyMap())) // not sure enough yet
    }

    @Test fun answers() {
        assertEquals(true, Habits.answer("yes"))
        assertEquals(true, Habits.answer("Yeah, that's right"))
        assertEquals(true, Habits.answer("um yes usually"))
        assertEquals(false, Habits.answer("no, not really"))
        assertEquals(false, Habits.answer("Nope"))
        assertNull(Habits.answer("set a timer for 5 minutes"))
        assertNull(Habits.answer("I know"))
    }

    @Test fun splitNotes() {
        val text = "# Week plan\n\nMonday: gym at 7.\n\nTuesday: dentist at 3 pm.\n\n" + "Long paragraph. ".repeat(80)
        val pieces = NotesSearch.split(text, max = 200)
        assertTrue(pieces.size >= 5)
        assertTrue(pieces.all { it.length <= 201 })
        assertTrue(pieces[0].contains("Monday"))
        assertEquals(emptyList<String>(), NotesSearch.split("   \n "))
    }

    @Test fun searchNotes() {
        val pieces = listOf(
            "Monday: gym at 7. Tuesday: dentist appointment at 3 pm.",
            "My sister Priya lives in Pune. Her birthday is on 5 March.",
            "Shopping list: milk, eggs, bread, coffee.",
            "Project Apollo deadline is Friday. Meeting with the team on Thursday.",
        )
        val find = { q: String -> NotesSearch.search(q, pieces, { it }) }
        assertEquals(pieces[0], find("when is my dentist appointment").first())
        assertEquals(pieces[1], find("When is Priya's birthday?").first())
        assertEquals(pieces[3], find("what's the deadline for apollo").first())
        assertTrue(find("tell me a joke").isEmpty())
        assertTrue(find("hi xolo how are you").isEmpty())
        assertTrue(find("do I need eggs").contains(pieces[2]))
    }
}
