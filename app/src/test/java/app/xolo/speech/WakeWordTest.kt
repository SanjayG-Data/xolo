package app.xolo.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class WakeWordTest {
    @Test
    fun wakeWordIsRemovedFromTheStart() {
        assertEquals("What time is it?", Ears.stripWakeWord("Xolo, what time is it?"))
        assertEquals("How are you", Ears.stripWakeWord("zolo how are you"))
        assertEquals("Tell me a joke.", Ears.stripWakeWord("Hey Solo. Tell me a joke."))
    }

    @Test
    fun otherWakePhrasesAreRemovedToo() {
        assertEquals("What time is it?", Ears.stripWakeWord("Hey buddy, what time is it?"))
        assertEquals("Tell me a joke", Ears.stripWakeWord("Hello, robot. Tell me a joke"))
        assertEquals("How are you?", Ears.stripWakeWord("Hi Nova how are you?"))
        assertEquals(true, Ears.isOnlyWakeWord("Hey Sparky!"))
        // A greeting without a wake name is a real message and must stay.
        assertEquals("Hello there", Ears.stripWakeWord("Hello there"))
        assertEquals(false, Ears.isOnlyWakeWord("Hello"))
    }

    @Test
    fun onlyTheWakeWordGivesEmptyText() {
        assertEquals("", Ears.stripWakeWord("Xolo."))
    }

    @Test
    fun onlyTheWakeWordIsRecognized() {
        assertEquals(true, Ears.isOnlyWakeWord("Xolo."))
        assertEquals(true, Ears.isOnlyWakeWord("Hey Zolo!"))
        assertEquals(false, Ears.isOnlyWakeWord("Xolo, what time is it?"))
        assertEquals(false, Ears.isOnlyWakeWord(""))
        assertEquals(false, Ears.isOnlyWakeWord("Hello"))
    }

    @Test
    fun wordsThatOnlyStartLikeTheWakeWordAreKept() {
        assertEquals("Solomon is here", Ears.stripWakeWord("Solomon is here"))
        assertEquals("I like solo trips", Ears.stripWakeWord("I like solo trips"))
    }
}
