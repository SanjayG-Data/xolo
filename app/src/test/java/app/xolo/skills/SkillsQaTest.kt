package app.xolo.skills

// Phrase tests from the Phase 5 QA pass (and the code review): how people really say things.

import app.xolo.memory.FactText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.random.Random

class SkillsQaTest {
    // Thursday 10 December 2026: late at night (midnight edges) and in the morning.
    private val night = LocalDateTime.of(2026, 12, 10, 23, 50)
    private val morning = LocalDateTime.of(2026, 12, 10, 9, 0)
    private fun dec(day: Int, h: Int, m: Int = 0) = LocalDateTime.of(2026, 12, day, h, m)

    private fun sa(text: String, now: LocalDateTime) = Intents.find(text, now) as Intent.SetAlarm

    // ================= Phrases that failed before the QA fixes =================

    // TimeParse.kt:72-74: the "half" look-back drops "a minute" in "half a minute".
    @Test fun halfAMinute() {
        assertEquals(30L, TimeParse.duration("set a timer for half a minute"))
    }

    // TimeParse.kt:63: the number after "a minute" has no unit, so it is ignored.
    @Test fun aMinuteThirty() {
        assertEquals(90L, TimeParse.duration("set a timer for a minute thirty"))
    }

    // TimeParse.kt:140: 12 without am/pm never tries 00:xx, so at 23:50 "12 30" is 12h40m away.
    @Test fun twelveThirtyLateAtNight() {
        assertEquals(dec(11, 0, 30), TimeParse.clockTime("set an alarm for 12 30", night))
    }

    // TimeParse.kt:101-104: "twenty past six" falls through to "at (\d)" and picks 20 → 20:00.
    @Test fun minutesPastTheHour() {
        assertEquals(dec(11, 6, 20), TimeParse.clockTime("wake me at twenty past six", night))
        assertEquals(dec(11, 6, 20), TimeParse.clockTime("wake me at twenty past six in the morning", night))
    }

    // TimeParse.kt:103-104: "ten to seven" → "for 10" → 10:00.
    @Test fun minutesToTheHour() {
        assertEquals(dec(10, 18, 50), TimeParse.clockTime("set an alarm for ten to seven", morning))
    }

    // TimeParse.kt:101: British/Indian "half seven" = 7:30 is not understood (returns null).
    @Test fun halfSeven() {
        assertEquals(dec(11, 7, 30), TimeParse.clockTime("set an alarm for half seven", night))
    }

    // TimeParse.kt:135-137: "tomorrow at 2" always takes the am hour → 02:00.
    @Test fun tomorrowAtTwoIsAfternoon() {
        assertEquals(dec(11, 14, 0), sa("remind me to call the bank tomorrow at 2", night).at)
    }

    // Intents.kt:264-266: only "in"/"after" starts a duration, so "two hours from now" asks "When?".
    @Test fun hoursFromNow() {
        assertEquals(morning.plusHours(2), sa("set an alarm for two hours from now", morning).at)
    }

    // Intents.kt:271: the label is only read when "to|that|about" comes right after "remind me".
    @Test fun reminderLabelAfterTheTime() {
        val r = sa("remind me in 10 minutes to check the oven", night)
        assertEquals(night.plusMinutes(10), r.at)
        assertEquals("check the oven", r.label)
        val r2 = sa("remind me at 7 tomorrow morning to walk the dog", night)
        assertEquals(dec(11, 7, 0), r2.at)
        assertEquals("walk the dog", r2.label)
    }

    // Intents.kt:273: the strip list only knows one|two|three|four|five|ten|twenty|thirty, not "fifteen".
    @Test fun reminderLabelWithNumberWord() {
        val r = sa("remind me to lock the door in fifteen minutes", night)
        assertEquals(night.plusMinutes(15), r.at)
        assertEquals("lock the door", r.label)
        assertEquals("feed the cat", sa("remind me to feed the cat in seven minutes", night).label)
    }

    // Intents.kt:202/226: only "remind me" sets a reminder; "set a reminder ..." returns null.
    @Test fun setAReminder() {
        val r = sa("set a reminder to call mom at 6", morning)
        assertEquals(AlarmKind.REMINDER, r.kind)
        assertEquals(dec(10, 18, 0), r.at)
        assertEquals("call mom", r.label)
    }

    // Intents.kt:202/226: "remind me what/how ..." is a question, not a reminder.
    @Test fun remindMeWhatIsAQuestion() {
        assertNull(Intents.find("remind me what my sister's name is", morning))
        assertNull(Intents.find("can you remind me how to play", morning))
    }

    // Intents.kt:220: CancelAlarms(null) is never produced.
    @Test fun cancelEverything() {
        assertEquals(Intent.CancelAlarms(null, all = true), Intents.find("cancel everything", night))
    }

    // Intents.kt:239-240: "reset" contains "set" but has no word boundary, so the result is Status.
    @Test fun resetStopwatch() {
        // There's no Reset intent. Stop (or a new Reset) is what the owner expects, not "it's at 3 minutes".
        assertEquals(Intent.StopwatchStop, Intents.find("reset the stopwatch", night))
    }

    // Intents.kt:206-207: fillers like "okay", "um", "hey" before the command (no comma from STT).
    @Test fun sleepWithFillers() {
        assertEquals(Intent.GoToSleep, Intents.find("okay good night", night))
        assertEquals(Intent.GoToSleep, Intents.find("um go to sleep", night))
        assertEquals(Intent.GoToSleep, Intents.find("hey go to sleep", night))
        assertEquals(Intent.GoToSleep, Intents.find("alright goodnight", night))
    }

    // Intents.kt:209
    @Test fun howAreYouVariants() {
        assertEquals(Intent.HowAreYou, Intents.find("how're you", night))
        assertEquals(Intent.HowAreYou, Intents.find("how you doing", night))
        assertNull(Intents.find("how are you able to hear me", night)) // a question, not "how are you"
    }

    // Intents.kt:246: rps isn't in the gate, so answering the game menu with "rock paper scissors" does nothing.
    @Test fun answeringTheGameMenu() {
        assertEquals(Intent.PlayGame(GameKind.RPS), Intents.find("rock paper scissors", night))
        assertEquals(Intent.PlayGame(GameKind.RPS), Intents.find("how about stone paper scissors", night))
    }

    // Intents.kt:212-214
    @Test fun moreWaysToAskForAGame() {
        assertEquals(Intent.PlayGame(null), Intents.find("I want to play with you", night))
        assertEquals(Intent.PlayGame(GameKind.GUESS), Intents.find("let's play the guessing game", night))
    }

    // Intents.kt:203/231: any sentence with "alarm" becomes "set an alarm" (and Xolo asks "what time?").
    @Test fun talkingAboutAnAlarmIsNotSettingOne() {
        assertNull(Intents.find("my alarm didn't go off this morning", morning))
        assertNull(Intents.find("the alarm was so loud", morning))
    }

    // ChatController.kt:430 skips skills whenever FactText matches, so "remember to X at 6 pm" never rings.
    // Proposed fix: "remember to <task> <time>" also becomes a reminder (and stays a fact).
    @Test fun rememberToWithATimeIsAlsoAReminder() {
        val r = sa("remember to call mom at 6 pm", morning)
        assertEquals(AlarmKind.REMINDER, r.kind)
        assertEquals(dec(10, 18, 0), r.at)
    }

    // MemoryRules.kt:57: "when/how" is only rejected when it is the WHOLE rest of the sentence.
    @Test fun rememberWhenIsAQuestion() {
        assertNull(FactText.extract("remember when we went to Goa?", "Sanjay"))
        assertNull(FactText.extract("remember how we laughed at the movie", "Sanjay"))
    }

    // MemoryRules.kt:74: \bI\b is case-sensitive, and speech-to-text gives a lowercase "i".
    @Test fun lowercaseI() {
        assertEquals("Sanjay likes mangoes", FactText.extract("remember that i like mangoes", "Sanjay"))
    }

    // MemoryRules.kt:54: fillers, a comma after "remember", and "don't forget".
    @Test fun moreWaysToSayRemember() {
        assertEquals("Sanjay's passport is in the drawer",
            FactText.extract("okay remember that my passport is in the drawer", "Sanjay"))
        assertEquals("Sanjay has a dentist appointment on friday",
            FactText.extract("remember, I have a dentist appointment on friday", "Sanjay"))
        assertEquals("Sanjay's mom's birthday is Sunday",
            FactText.extract("don't forget that my mom's birthday is Sunday", "Sanjay"))
    }

    // TimeParse.kt:12-21: no "hundred", so "one hundred" → 1.
    @Test fun hundred() {
        assertEquals(100, TimeParse.firstNumber("one hundred"))
        assertEquals(100, TimeParse.firstNumber("is it a hundred"))
    }

    // Games.kt:178: the FIRST number counts, so "one more guess, 64" is a guess of 1.
    @Test fun guessUsesTheRealGuess() {
        val g = Games(Random(5)); g.start(GameKind.GUESS, "Sanjay", 0)
        val note = g.move("ok one more guess, 64", "Sanjay", 1_000)!!
        assertTrue(note, note.contains("64"))
    }

    // Intents.kt:212 plus Skills.kt:91: "I guess the number is 40" mid-game is PlayGame(GUESS), so the game restarts.
    @Test fun aGuessIsNotANewGame() {
        assertNull(Intents.find("I guess the number is 40", night))
        assertNull(Intents.find("I'm guessing the number is 64", night))
    }

    // Intents.kt:214 plus Skills.kt:91: in 20 questions, "is it something you play with" opens the game menu.
    @Test fun twentyQuestionsQuestionIsNotAGameRequest() {
        assertNull(Intents.find("is it something you play with", night))
    }

    // Games.kt:117: no "cancel", "anymore", "done", "that's it".
    @Test fun moreWaysToStopAGame() {
        for (said in listOf("I don't want to play anymore", "cancel the game", "I'm done", "let's do something else")) {
            val g = Games(Random(1)); g.start(GameKind.RPS, "Sanjay", 0)
            val note = g.move(said, "Sanjay", 1_000)!!
            assertTrue("$said → $note", note.contains("Final score"))
            assertNull(said, g.active)
        }
    }

    // Games.kt:117/148: a stop word INSIDE a 20-questions question ends the game and reveals the secret.
    @Test fun stopWordInsideAQuestion() {
        for (q in listOf("does it stop moving?", "does it have an end?", "is it enough for two people?")) {
            val g = twentyWith("a robot")
            val note = g.move(q, "Sanjay", 1_000)!!
            assertTrue("$q → $note", note.contains("question 1 of 20"))
            assertNotNull(q, g.active)
        }
    }

    // Games.kt:193: saying the secret word anywhere counts as a correct guess.
    @Test fun mentioningTheThingIsNotGuessingIt() {
        val g = twentyWith("a car")
        assertFalse(g.move("is it found in a car?", "Sanjay", 1_000)!!.contains("guessed it"))
        val d = twentyWith("a dog")
        assertFalse(d.move("is it bigger than a dog?", "Sanjay", 1_000)!!.contains("guessed it"))
    }

    // Games.kt:193: speech-to-text splits compound words ("tea pot").
    @Test fun splitCompoundWordStillWins() {
        val g = twentyWith("a teapot")
        assertTrue(g.move("is it a tea pot", "Sanjay", 1_000)!!.contains("guessed it"))
    }

    // Games.kt:164: "stone paper scissors" is common in India; the game starts but "stone" is no move.
    @Test fun stoneIsRock() {
        val g = Games(Random(1)); g.start(GameKind.RPS, "Sanjay", 0)
        assertTrue(g.move("stone", "Sanjay", 1_000)!!.contains("Sanjay chose rock"))
    }

    // ================= Phrases that already worked =================

    @Test fun moreDurations() {
        assertEquals(90L, TimeParse.duration("um can you set a timer for a minute and a half please"))
        assertEquals(150L, TimeParse.duration("set a timer for two and a half minutes"))
        assertEquals(4500L, TimeParse.duration("set a timer for an hour and fifteen minutes"))
        assertEquals(90L, TimeParse.duration("set a timer for 90 seconds"))
        assertEquals(5400L, TimeParse.duration("one hour and thirty minutes"))
        assertNull(TimeParse.duration("set a timer for fifteen")) // no unit: Xolo asks
    }

    @Test fun midnightEdges() {
        val t = sa("set a timer for twenty minutes", night)
        assertEquals(dec(11, 0, 10), t.at)
        assertEquals(dec(11, 0, 0), TimeParse.clockTime("set an alarm for midnight", night))
        assertEquals(dec(10, 23, 55), TimeParse.clockTime("set an alarm for 11:55", night))
        assertEquals(dec(11, 6, 0), sa("wake me at 6", night).at)
        assertEquals(dec(11, 6, 0), sa("wake me up at 6 tomorrow", night).at)
        assertEquals(dec(11, 12, 0), TimeParse.clockTime("set an alarm for noon", night))
        assertEquals(dec(11, 7, 15), TimeParse.clockTime("wake me up at quarter past seven", night))
        assertEquals(dec(11, 19, 30), TimeParse.clockTime("set an alarm for seven thirty pm", night))
        assertEquals(dec(11, 7, 30), TimeParse.clockTime("set an alarm for 7:30 a.m.", night))
        assertEquals(dec(11, 0, 0), sa("remind me to take my pill at midnight", night).at)
        assertEquals("take my pill", sa("remind me to take my pill at midnight", night).label)
    }

    @Test fun morningEdges() {
        assertEquals(dec(10, 21, 0), TimeParse.clockTime("set an alarm for 9", morning))    // 9:00 itself is not "after" now
        assertEquals(dec(11, 9, 0), TimeParse.clockTime("set an alarm for 9 am", morning))
        assertEquals(dec(10, 19, 30), TimeParse.clockTime("set an alarm for 7 30", morning))
        assertEquals(dec(10, 20, 0), TimeParse.clockTime("set an alarm for 8 o'clock", morning))
        assertEquals(dec(11, 6, 0), TimeParse.clockTime("set an alarm for 6 in the morning", morning))
        assertEquals(morning.plusMinutes(20), sa("wake me up after twenty minutes", morning).at)
        val r = sa("remind me to put the clothes in the dryer in 20 minutes", morning)
        assertEquals(morning.plusMinutes(20), r.at)
        assertEquals("put the clothes in the dryer", r.label)
        assertEquals("the meeting", sa("remind me about the meeting at 3 30", morning).label)
        assertEquals(dec(10, 15, 30), sa("remind me about the meeting at 3 30", morning).at)
    }

    @Test fun inAnHourAlarm() {
        val a = sa("set an alarm in an hour", night)
        assertEquals(dec(11, 0, 50), a.at)
        assertEquals(dec(11, 7, 50), sa("wake me up in 8 hours", night).at)
    }

    @Test fun cancelAndList() {
        assertEquals(Intent.CancelAlarms(AlarmKind.REMINDER, all = true), Intents.find("cancel all my reminders", night))
        assertEquals(Intent.CancelAlarms(AlarmKind.TIMER), Intents.find("stop the timer", night))
        assertEquals(Intent.ListAlarms(null), Intents.find("how much time is left", night))
        assertEquals(Intent.ListAlarms(AlarmKind.REMINDER), Intents.find("do I have any reminders", night))
        assertEquals(Intent.ListAlarms(AlarmKind.ALARM), Intents.find("show me my alarms", night))
    }

    @Test fun stopwatchVariants() {
        assertEquals(Intent.StopwatchStart, Intents.find("start a stop watch", night))
        assertEquals(Intent.StopwatchStart, Intents.find("stopwatch start", night))
        assertEquals(Intent.StopwatchStop, Intents.find("pause the stopwatch", night))
        assertEquals(Intent.StopwatchStatus, Intents.find("how long has the stopwatch been running", night))
    }

    @Test fun thingsThatAreNotSkills() {
        for (s in listOf("I'm setting the table", "I played a game yesterday", "play some music",
            "I'm going to sleep", "what time is it", "start")) {
            assertNull(s, Intents.find(s, night))
        }
        assertEquals(Intent.GoToSleep, Intents.find("you can go to sleep now", night))
        assertEquals(Intent.GoToSleep, Intents.find("good night xolo", night))
        assertEquals(Intent.HowAreYou, Intents.find("are you okay", night))
        assertEquals(Intent.PlayGame(GameKind.RPS), Intents.find("let's play stone paper scissors", night))
        assertEquals(Intent.PlayGame(GameKind.TWENTY), Intents.find("play twenty questions", night))
    }

    @Test fun moreFacts() {
        assertEquals("Sanjay parked on level 3", FactText.extract("remember that I parked on level 3", "Sanjay"))
        assertEquals("Sanjay's wife's birthday is March 5th",
            FactText.extract("please remember my wife's birthday is March 5th", "Sanjay"))
        assertNull(FactText.extract("can you remember that", "Sanjay"))
        assertNull(FactText.extract("I don't remember", "Sanjay"))
        assertNull(FactText.extract("remind me to remember my keys in 10 minutes", "Sanjay")) // a reminder, not a fact
    }

    @Test fun guessIgnoresNonNumbersAndCountsGuesses() {
        val g = Games(Random(9)); g.start(GameKind.GUESS, "Sanjay", 0)
        assertTrue(g.move("banana", "Sanjay", 1_000)!!.contains("didn't say a number"))
        val n = g.move("is it fifty five", "Sanjay", 2_000)!!
        assertTrue(n, n.contains("55"))
        assertTrue(n, n.contains("Guess number 1") || n.contains("in 1 tries"))
        if (g.active != null) { // (unless 55 happened to be the secret)
            assertTrue(g.move("I give up", "Sanjay", 3_000)!!.contains("secret number was"))
            assertNull(g.active)
        }
    }

    @Test fun twentyQuestionsEndsAfterTwenty() {
        val g = twentyWith("a robot")
        repeat(20) { i -> assertTrue(g.move("is it big?", "Sanjay", 1_000L * (i + 1))!!.contains("question ${i + 1} of 20")) }
        assertTrue(g.move("is it small?", "Sanjay", 30_000)!!.contains("more than 20 questions"))
        assertNull(g.active)
    }

    @Test fun twentyQuestionsCorrectGuessWins() {
        val g = twentyWith("a car")
        assertTrue(g.move("is it a car?", "Sanjay", 1_000)!!.contains("guessed it"))
        assertNull(g.active)
    }

    @Test fun rpsScoreIsKept() {
        val g = Games(Random(2)); g.start(GameKind.RPS, "Sanjay", 0)
        var t = 0L
        repeat(5) { t += 1_000; assertTrue(g.move("paper", "Sanjay", t)!!.contains("Sanjay chose paper")) }
        val end = g.move("stop", "Sanjay", t + 1_000)!!
        assertTrue(end, Regex("""you \d, Sanjay \d""").containsMatchIn(end))
    }

    // ================= Code review findings =================

    @Test fun setWinsOverCancelAndListWords() {
        val t = sa("set a timer for 20 minutes to turn off the oven", morning)
        assertEquals(AlarmKind.TIMER, t.kind)
        assertEquals(1200L, t.seconds)
        assertEquals(dec(11, 6, 0), sa("set an alarm for 6 so I can show up early", night).at)
        assertEquals(Intent.ListAlarms(AlarmKind.ALARM), Intents.find("when is my alarm set for", night))
        assertNull(Intents.find("my alarm is set for 7", night)) // just saying it
        assertNull(Intents.find("the timer went off twice", night))
    }

    @Test fun greetingsAreNotTimesOfDay() {
        val at23 = dec(10, 23, 0)
        assertEquals(dec(11, 6, 0), sa("set an alarm for 6, good night", at23).at)
        val r = sa("good morning! remind me at 5 to call mom", dec(10, 8, 0))
        assertEquals(dec(10, 17, 0), r.at)
        assertEquals("call mom", r.label)
    }

    @Test fun amPmWithPastAndTo() {
        val at15 = dec(10, 15, 0)
        assertEquals(dec(11, 6, 30), TimeParse.clockTime("alarm for half past 6 am", at15))
        assertEquals(dec(10, 18, 30), TimeParse.clockTime("alarm for half past 6 pm", morning))
        // "quarter to 1" at 12:10 is 12:45 (not 00:45 the next night)
        assertEquals(dec(10, 12, 45), TimeParse.clockTime("quarter to 1", dec(10, 12, 10)))
        assertEquals(dec(11, 0, 45), TimeParse.clockTime("quarter to 1", night))
    }

    @Test fun tomorrowJustAfterMidnight() {
        val halfPastMidnight = dec(12, 0, 30) // Saturday 00:30: "tomorrow at 7" means this morning
        assertEquals(dec(12, 7, 0), sa("wake me up tomorrow at 7", halfPastMidnight).at)
        assertEquals(dec(11, 7, 0), sa("wake me up tomorrow at 7", night).at)
    }

    @Test fun hundreds() {
        assertEquals(7200L, TimeParse.duration("a hundred and twenty minutes"))
        assertEquals(100, TimeParse.firstNumber("one hundred"))
    }

    @Test fun whichOneToCancel() {
        val c = Intents.find("cancel the 7 o'clock alarm", night) as Intent.CancelAlarms
        assertEquals(AlarmKind.ALARM, c.kind)
        assertFalse(c.all)
        assertTrue(Intents.matches(c.which, AlarmKind.ALARM, dec(11, 7, 0), null, "", night))
        assertFalse(Intents.matches(c.which, AlarmKind.ALARM, dec(11, 6, 30), null, "", night))
        val t = Intents.find("cancel the 5 minute timer", night) as Intent.CancelAlarms
        assertTrue(Intents.matches(t.which, AlarmKind.TIMER, night, 300, "", night))
        assertFalse(Intents.matches(t.which, AlarmKind.TIMER, night, 600, "", night))
        val r = Intents.find("delete the reminder about mom", night) as Intent.CancelAlarms
        assertTrue(Intents.matches(r.which, AlarmKind.REMINDER, night, null, "call mom", night))
        assertFalse(Intents.matches(r.which, AlarmKind.REMINDER, night, null, "lock the door", night))
        assertEquals(Intent.CancelAlarms(AlarmKind.TIMER), Intents.find("stop the timer", night))
        assertEquals(Intent.CancelAlarms(AlarmKind.ALARM), Intents.find("turn the alarm off", night))
    }

    @Test fun answerToHowLongOrWhen() {
        assertEquals(300L, Intents.fill(AlarmKind.TIMER, "", "five minutes", night)!!.seconds)
        assertNull(Intents.fill(AlarmKind.TIMER, "", "I don't know", night))
        assertEquals(dec(11, 7, 0), Intents.fill(AlarmKind.ALARM, "wake up", "seven", night)!!.at)
        assertEquals(dec(11, 6, 30), Intents.fill(AlarmKind.ALARM, "wake up", "6 30", night)!!.at)
        assertEquals(dec(10, 18, 0), Intents.fill(AlarmKind.REMINDER, "call mom", "at 6 pm", morning)!!.at)
    }

    @Test fun questionsWhileAGameIsOn() {
        val g = Games(Random(4)); g.start(GameKind.RPS, "Sanjay", 0)
        assertTrue(g.move("what's the score?", "Sanjay", 1_000)!!.contains("score: you 0, Sanjay 0"))
        assertNull(g.activeAt(10 * 60_000)) // idle for 10 minutes: over
    }

    // ---- helpers ----

    /** A 20-questions game whose secret is [thing] (tries seeds; Random(seed) is deterministic). */
    private fun twentyWith(thing: String): Games {
        for (seed in 0 until 10_000) {
            val g = Games(Random(seed))
            if (g.start(GameKind.TWENTY, "Sanjay", 0).contains("thought of: $thing.")) return g
        }
        throw AssertionError("no seed picks $thing")
    }
}
