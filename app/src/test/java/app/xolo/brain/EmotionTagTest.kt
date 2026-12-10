package app.xolo.brain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmotionTagTest {

    @Test fun normalTag() {
        val p = EmotionTag.parse("[happy] Hey, you're back!")
        assertEquals(Emotion.HAPPY, p.emotion)
        assertEquals("Hey, you're back!", p.text)
        assertTrue(p.tagWasValid)
    }

    @Test fun oddSpacingAndCase() {
        val p = EmotionTag.parse("  [ Excited ]Wow!")
        assertEquals(Emotion.EXCITED, p.emotion)
        assertEquals("Wow!", p.text)
    }

    @Test fun markdownAroundTag() {
        val p = EmotionTag.parse("**[sad]** Oh no.")
        assertEquals(Emotion.SAD, p.emotion)
        assertEquals("Oh no.", p.text)
    }

    @Test fun missingTagMeansNeutral() {
        val p = EmotionTag.parse("Just text.")
        assertEquals(Emotion.NEUTRAL, p.emotion)
        assertEquals("Just text.", p.text)
        assertFalse(p.tagWasValid)
    }

    @Test fun unknownTagMeansNeutralAndIsNotSpoken() {
        val p = EmotionTag.parse("[grumpy] Hmph.")
        assertEquals(Emotion.NEUTRAL, p.emotion)
        assertEquals("Hmph.", p.text)
        assertFalse(p.tagWasValid)
    }

    @Test fun extraTagsAreRemoved() {
        val p = EmotionTag.parse("[love] I like you [happy] a lot.")
        assertEquals(Emotion.LOVE, p.emotion)
        assertEquals("I like you a lot.", p.text)
    }

    // Real output seen from Gemma 4 E2B on the S23 (Phase 2 test):
    @Test fun bareWordWithPeriod() {
        val p = EmotionTag.parse("thinking. Hello there! I wonder what is on your mind?")
        assertEquals(Emotion.THINKING, p.emotion)
        assertEquals("Hello there! I wonder what is on your mind?", p.text)
        assertTrue(p.tagWasValid)
    }

    @Test fun bareWordWithColonOrDash() {
        assertEquals(Emotion.EXCITED, EmotionTag.parse("Excited: yes!").emotion)
        assertEquals("yes!", EmotionTag.parse("Excited: yes!").text)
        assertEquals(Emotion.SAD, EmotionTag.parse("sad - oh no").emotion)
        assertEquals(Emotion.HAPPY, EmotionTag.parse("happy\nHi!").emotion)
        assertEquals("Hi!", EmotionTag.parse("happy\nHi!").text)
    }

    @Test fun parenthesesTag() {
        val p = EmotionTag.parse("(sad) Oh no.")
        assertEquals(Emotion.SAD, p.emotion)
        assertEquals("Oh no.", p.text)
    }

    @Test fun normalSentencesAreNotMistakenForTags() {
        val a = EmotionTag.parse("Happy to help!")
        assertEquals(Emotion.NEUTRAL, a.emotion)
        assertEquals("Happy to help!", a.text)
        val b = EmotionTag.parse("Hi! I'm Xolo.")
        assertEquals(Emotion.NEUTRAL, b.emotion)
        assertEquals("Hi! I'm Xolo.", b.text)
    }

    @Test fun decidedWhileStreaming() {
        assertFalse(EmotionTag.isDecided(""))
        assertFalse(EmotionTag.isDecided("[hap"))
        assertTrue(EmotionTag.isDecided("[happy]"))
        assertFalse(EmotionTag.isDecided("think"))
        assertTrue(EmotionTag.isDecided("thinking."))
        assertTrue(EmotionTag.isDecided("Hello "))
    }

    @Test fun emptyInput() {
        val p = EmotionTag.parse("")
        assertEquals(Emotion.NEUTRAL, p.emotion)
        assertEquals("", p.text)
    }
}
