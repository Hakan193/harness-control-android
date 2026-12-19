package io.harnesscontrol.app.voice.auto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeGrammarTest {
    @Test fun theGrammarHoldsOnlyTheWantedWordsAndAnUnknownSlot() { assertEquals("[\"start\", \"stopp\", \"[unk]\"]", wakeGrammar(listOf("Start", "Stopp"))) }

    @Test fun aWordWithTwoPartsStaysOnePhraseAndQuotesAreEscaped() { assertEquals("[\"hey taps\", \"[unk]\"]", wakeGrammar(listOf("Hey  Taps"))); assertEquals("[\"ab\", \"[unk]\"]", wakeGrammar(listOf("a\"b"))) }

    @Test fun theTextOfAVoskResultOrPartial() {
        assertEquals("start", voskText("{\"text\" : \"start\"}")); assertEquals("hey taps", voskText("{\"partial\" : \"hey taps\"}")); assertEquals("", voskText("{\"text\" : \"\"}")); assertEquals("", voskText("garbage"))
    }

    @Test fun onlyAGrammarWordIsReportedNeverTheUnknownSlot() {
        val words = listOf("start", "stopp")
        assertEquals("start", spotted("start", words)); assertEquals("stopp", spotted("stopp", words)); assertNull(spotted("[unk]", words)); assertNull(spotted("start stopp", words)); assertNull(spotted("", words)); assertNull(spotted("startet", words))
    }
}
