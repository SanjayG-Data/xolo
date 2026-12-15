package app.xolo.skills

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.random.Random

class SkillsTest {
    // Friday 11 December 2026, 14:00
    private val now = LocalDateTime.of(2026, 12, 11, 14, 0)

    @Test fun numbers() {
        assertEquals("set a timer for 25 minutes", TimeParse.normalize("Set a timer for twenty-five minutes"))
        assertEquals("7 30 am", TimeParse.normalize("seven thirty a.m."))
        assertEquals(42, TimeParse.firstNumber("Is it forty two?"))
        assertEquals(7, TimeParse.firstNumber("seven"))
    }

    @Test fun durations() {
        assertEquals(300L, TimeParse.duration("set a timer for 5 minutes"))
        assertEquals(300L, TimeParse.duration("five minute timer"))
        assertEquals(5400L, TimeParse.duration("1 hour and 30 minutes"))
        assertEquals(5400L, TimeParse.duration("an hour and a half"))
        assertEquals(5400L, TimeParse.duration("one and a half hours"))
        assertEquals(1800L, TimeParse.duration("half an hour"))
        assertEquals(900L, TimeParse.duration("a quarter of an hour"))
        assertEquals(60L, TimeParse.duration("a minute"))
        assertEquals(10L, TimeParse.duration("10 seconds"))
        assertNull(TimeParse.duration("what is the time"))
    }

    @Test fun clockTimes() {
        assertEquals(LocalDateTime.of(2026, 12, 11, 19, 0), TimeParse.clockTime("at 7", now))         // next 7 o'clock
        assertEquals(LocalDateTime.of(2026, 12, 12, 7, 0), TimeParse.clockTime("at 7 am", now))
        assertEquals(LocalDateTime.of(2026, 12, 12, 7, 0), TimeParse.clockTime("tomorrow at 7", now))
        assertEquals(LocalDateTime.of(2026, 12, 11, 18, 30), TimeParse.clockTime("6:30 pm", now))
        assertEquals(LocalDateTime.of(2026, 12, 11, 18, 30), TimeParse.clockTime("half past six", now))
        assertEquals(LocalDateTime.of(2026, 12, 12, 7, 30), TimeParse.clockTime("seven thirty in the morning", now))
        assertEquals(LocalDateTime.of(2026, 12, 11, 16, 45), TimeParse.clockTime("quarter to 5", now))
        assertEquals(LocalDateTime.of(2026, 12, 12, 0, 0), TimeParse.clockTime("at midnight", now))
        assertEquals(LocalDateTime.of(2026, 12, 11, 15, 15), TimeParse.clockTime("at 3:15", now))
        assertNull(TimeParse.clockTime("what is the time", now))
    }

    @Test fun timerIntents() {
        val t = Intents.find("Set a timer for 5 minutes", now) as Intent.SetAlarm
        assertEquals(AlarmKind.TIMER, t.kind)
        assertEquals(300L, t.seconds)
        assertEquals(now.plusMinutes(5), t.at)
        val noTime = Intents.find("Can you set a timer?", now) as Intent.SetAlarm
        assertNull(noTime.at)
        assertEquals(Intent.CancelAlarms(AlarmKind.TIMER), Intents.find("Cancel the timer", now))
        assertEquals(Intent.ListAlarms(AlarmKind.TIMER), Intents.find("How much time is left on the timer?", now))
        assertEquals(Intent.ListAlarms(AlarmKind.ALARM), Intents.find("What alarms do I have?", now))
    }

    @Test fun alarmAndReminderIntents() {
        val a = Intents.find("Wake me up at 7 tomorrow", now) as Intent.SetAlarm
        assertEquals(AlarmKind.ALARM, a.kind)
        assertEquals("wake up", a.label)
        assertEquals(LocalDateTime.of(2026, 12, 12, 7, 0), a.at)
        val r = Intents.find("Remind me to call mom at 6 pm", now) as Intent.SetAlarm
        assertEquals(AlarmKind.REMINDER, r.kind)
        assertEquals("call mom", r.label)
        assertEquals(LocalDateTime.of(2026, 12, 11, 18, 0), r.at)
        val r2 = Intents.find("Remind me to drink water in 20 minutes", now) as Intent.SetAlarm
        assertEquals("drink water", r2.label)
        assertEquals(now.plusMinutes(20), r2.at)
        val a2 = Intents.find("Set an alarm for 6:30 in the morning", now) as Intent.SetAlarm
        assertEquals(LocalDateTime.of(2026, 12, 12, 6, 30), a2.at)
    }

    @Test fun otherIntents() {
        assertEquals(Intent.StopwatchStart, Intents.find("Start the stopwatch", now))
        assertEquals(Intent.StopwatchStop, Intents.find("Stop the stopwatch", now))
        assertEquals(Intent.StopwatchStatus, Intents.find("What's on the stopwatch?", now))
        assertEquals(Intent.GoToSleep, Intents.find("Yeah, go back to sleep.", now))
        assertEquals(Intent.GoToSleep, Intents.find("Good night!", now))
        assertNull(Intents.find("When do I usually go to sleep?", now))
        assertEquals(Intent.HowAreYou, Intents.find("How are you?", now))
        assertEquals(Intent.PlayGame(GameKind.RPS), Intents.find("Let's play rock paper scissors", now))
        assertEquals(Intent.PlayGame(GameKind.GUESS), Intents.find("Can we play guess the number?", now))
        assertEquals(Intent.PlayGame(GameKind.TWENTY), Intents.find("Let's play twenty questions", now))
        assertEquals(Intent.PlayGame(null), Intents.find("Do you want to play a game?", now))
        assertNull(Intents.find("What is the time?", now))
        assertNull(Intents.find("What is my favorite color?", now))
    }

    @Test fun rockPaperScissors() {
        val g = Games(Random(1))
        assertTrue(g.start(GameKind.RPS, "Sanjay", 0).contains("rock-paper-scissors"))
        val note = g.move("Rock!", "Sanjay", 1_000)!!
        assertTrue(note, note.contains("Sanjay chose rock"))
        assertTrue(g.move("scissor", "Sanjay", 2_000)!!.contains("chose scissors"))
        assertTrue(g.move("stop the game", "Sanjay", 3_000)!!.contains("Final score"))
        assertNull(g.active)
    }

    @Test fun guessTheNumber() {
        val g = Games(Random(7))
        g.start(GameKind.GUESS, "Sanjay", 0)
        var lo = 1; var hi = 100; var t = 0L
        repeat(10) {
            val n = (lo + hi) / 2
            t += 1_000
            val note = g.move("is it $n", "Sanjay", t)!!
            when {
                note.contains("guessed your number") -> return
                note.contains("higher") -> lo = n + 1
                else -> hi = n - 1
            }
        }
        throw AssertionError("binary search should win within 7 guesses")
    }

    @Test fun twentyQuestionsAndTimeout() {
        val g = Games(Random(3))
        val start = g.start(GameKind.TWENTY, "Sanjay", 0)
        assertTrue(start.contains("20 questions"))
        assertTrue(g.move("Is it an animal?", "Sanjay", 1_000)!!.contains("question 1 of 20"))
        assertNull(g.move("Is it big?", "Sanjay", 10 * 60_000)) // idle too long: the game ended
        assertNotNull(g.start(GameKind.TWENTY, "Sanjay", 0))
    }
}
