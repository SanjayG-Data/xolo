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

    @Test fun emptyInput() {
        val p = EmotionTag.parse("")
        assertEquals(Emotion.NEUTRAL, p.emotion)
        assertEquals("", p.text)
    }
}
