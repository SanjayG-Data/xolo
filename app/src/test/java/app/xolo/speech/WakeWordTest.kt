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
    fun secondWakeCheckLooksForTheChosenNameAtTheStart() {
        val nova = SpeechCatalog.wakePhrase("hi_nova")
        assertEquals(true, nova.startsText("Hi Nova, what time is it?"))
        assertEquals(true, nova.startsText("nova."))
        assertEquals(true, nova.startsText("High nova")) // seen twice in the 17 December log
        assertEquals(true, nova.startsText("Hai Nova, are you there?"))
        assertEquals(false, nova.startsText("High five"))
        assertEquals(false, nova.startsText("I watched a show about a nova"))
        assertEquals(false, nova.startsText("Novak is playing")) // whole word only
        val xolo = SpeechCatalog.wakePhrase("xolo")
        assertEquals(true, xolo.startsText("Zolo what time it is"))
        assertEquals(true, xolo.startsText("Hey, Zoe low."))
        assertEquals(false, xolo.startsText("Hi Nova"))
    }

    @Test
    fun stuckSpeechToTextIsNonsense() {
        assertEquals(true, Ears.looksLikeNonsense("Relax relax relax relax relax relax r"))
        assertEquals(false, Ears.looksLikeNonsense("Sleep sleep"))
        assertEquals(false, Ears.looksLikeNonsense("Hi Nova what is the weather today"))
        assertEquals(false, Ears.looksLikeNonsense(""))
    }

    @Test
    fun micBoostLiftsQuietSoundAndLeavesLoudSoundAlone() {
        val boost = MicBoost(maxGain = 4f)
        fun quiet() = FloatArray(512) { if (it % 2 == 0) 0.05f else -0.05f }
        repeat(100) { boost.process(quiet()) } // the boost rises slowly (~3 s here)
        val q = quiet()
        boost.process(q)
        assertEquals(0.2f, q[0], 0.001f) // x4 (the limit), since 0.05 x 10 would be needed for 0.5

        val loud = FloatArray(512) { if (it % 2 == 0) 0.8f else -0.8f }
        boost.process(loud)
        assertEquals(0.8f, loud[0], 0.001f) // never louder than needed, never clipped
        assertEquals(1f, boost.gain, 0.001f)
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
