package app.xolo.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextForSpeechTest {

    @Test fun numbers() {
        assertEquals("zero", TextForSpeech.numberToWords(0))
        assertEquals("fifty four", TextForSpeech.numberToWords(54))
        assertEquals("one hundred five", TextForSpeech.numberToWords(105))
        assertEquals("two thousand twenty six", TextForSpeech.numberToWords(2026))
        assertEquals("one million two hundred thousand", TextForSpeech.numberToWords(1_200_000))
    }

    @Test fun ordinals() {
        assertEquals("first", TextForSpeech.ordinal(1))
        assertEquals("twentieth", TextForSpeech.ordinal(20))
        assertEquals("twenty third", TextForSpeech.ordinal(23))
        assertEquals("tenth", TextForSpeech.ordinal(10))
    }

    @Test fun timesAndDates() {
        assertEquals("It is thirteen fifty four now.", TextForSpeech.prepare("It is 13:54 now."))
        assertEquals("At nine oh five.", TextForSpeech.prepare("At 9:05."))
        assertEquals("At seven o'clock.", TextForSpeech.prepare("At 7:00."))
        assertEquals("the tenth of December", TextForSpeech.prepare("the 10th of December"))
    }

    @Test fun symbolsMarkdownEmoji() {
        assertEquals("fifty percent and more", TextForSpeech.prepare("**50%** & more"))
        assertEquals("three point five degrees", TextForSpeech.prepare("3.5°C"))
        assertEquals("Hi there!", TextForSpeech.prepare("Hi there! 😊"))
        assertEquals("one thousand two hundred apples", TextForSpeech.prepare("1,200 apples"))
    }

    @Test fun sentenceSplitting() {
        val s = SentenceSplitter()
        assertEquals(emptyList<String>(), s.feed("Hello there"))
        assertEquals(listOf("Hello there!"), s.feed("Hello there! How"))
        assertEquals(listOf("How are you today?"), s.feed("Hello there! How are you today? I am"))
        assertEquals("I am fine.", s.finish("Hello there! How are you today? I am fine."))
        assertNull(s.finish("Hello there! How are you today? I am fine."))
    }

    @Test fun veryShortSentencesAreMerged() {
        val s = SentenceSplitter()
        assertEquals(emptyList<String>(), s.feed("Hi! I'm Xolo"))
        assertEquals("Hi! I'm Xolo.", s.finish("Hi! I'm Xolo."))
    }

    @Test fun splitterDoesNotCutDecimals() {
        val s = SentenceSplitter()
        assertEquals(emptyList<String>(), s.feed("The value is 3.5 degrees"))
        assertEquals(listOf("The value is 3.5 degrees today."), s.feed("The value is 3.5 degrees today. Nice"))
    }

    @Test fun hugeNumbersDoNotCrash() {
        // More than a Long can hold: read digit by digit instead of crashing the voice thread.
        val out = TextForSpeech.prepare("It is 1,180,591,620,717,411,303,424.0 exactly")
        assertEquals(true, out.startsWith("It is one one eight zero"))
        assertEquals(true, TextForSpeech.prepare("the 99999999999999999999th time").contains("nine nine nine"))
    }
}
