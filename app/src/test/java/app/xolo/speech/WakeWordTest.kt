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
    fun onlyTheWakeWordGivesEmptyText() {
        assertEquals("", Ears.stripWakeWord("Xolo."))
    }

    @Test
    fun wordsThatOnlyStartLikeTheWakeWordAreKept() {
        assertEquals("Solomon is here", Ears.stripWakeWord("Solomon is here"))
        assertEquals("I like solo trips", Ears.stripWakeWord("I like solo trips"))
    }
}
