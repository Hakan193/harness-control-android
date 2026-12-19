package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoWordsTest {
    @Test fun defaultsFollowTheLanguage() {
        assertEquals(AutoWords("Senden", "Start", "Stopp", "Bestätigen"), defaultWords(VoiceLang.DE))
        assertEquals(AutoWords("Send", "Start", "Stop", "Confirm"), defaultWords(VoiceLang.EN))
    }

    @Test fun wordsAreLowerCaseLettersAndDigitsOnly() {
        assertEquals(listOf("hallo", "welt", "senden", "3"), spokenWords("Hallo, Welt!  SENDEN. 3"))
        assertEquals(listOf("bestätigen", "größe"), spokenWords("Bestätigen -- Größe")); assertEquals(emptyList<String>(), spokenWords(" ,. "))
    }

    @Test fun aPhraseAtTheEndIsFoundAcrossPunctuationAndCase() {
        assertTrue(endsWithPhrase(spokenWords("Das ist gut. SENDEN."), spokenWords("senden")))
        assertTrue(endsWithPhrase(spokenWords("gut schick ab"), spokenWords("Schick ab")))
        assertFalse(endsWithPhrase(spokenWords("senden bitte"), spokenWords("senden"))); assertFalse(endsWithPhrase(spokenWords("ab"), spokenWords("schick ab")))
        assertFalse(endsWithPhrase(spokenWords("absenden"), spokenWords("senden"))); assertFalse(endsWithPhrase(spokenWords("x"), emptyList()))
    }

    @Test fun theLastWordsAreCutOffWithoutTouchingTheRest() {
        assertEquals("Das ist ein Test Punkt", stripTrailingPhrase("Das ist ein Test Punkt Senden", "Senden"))
        assertEquals("Hallo", stripTrailingPhrase("Hallo schick ab.", "schick ab")); assertEquals("", stripTrailingPhrase("Senden", "senden"))
        assertEquals("Bitte senden sie", stripTrailingPhrase("Bitte senden sie", "senden")); assertEquals("a b", stripTrailingPhrase("a b", ""))
    }

    @Test fun anUtteranceStandsAloneOnlyIfItIsNothingElse() {
        assertTrue(standsAlone("Start", "Start")); assertTrue(standsAlone("start.", "Start")); assertTrue(standsAlone(" Hey Taps ", "hey taps"))
        assertFalse(standsAlone("Start Start", "Start")); assertFalse(standsAlone("Sag Start", "Start")); assertFalse(standsAlone("", "Start")); assertFalse(standsAlone("Start", ""))
    }

    @Test fun aSequenceIsFoundOnlyAsAWholeRunOfWords() {
        val h = spokenWords("sage start um weiterzumachen")
        assertTrue(containsSequence(h, listOf("start"))); assertTrue(containsSequence(h, listOf("sage", "start"))); assertTrue(containsSequence(h, h))
        assertFalse(containsSequence(h, listOf("sage", "um"))); assertFalse(containsSequence(h, listOf("star"))); assertFalse(containsSequence(h, emptyList())); assertFalse(containsSequence(h, h + "x"))
    }

    @Test fun whatThePhoneSaidCountsAsEchoWhileItSpeaksAndForAWhileAfter() {
        val k = KnownOutput(2_000)
        assertFalse(k.isEcho("start", 0))
        k.begin("Sage Start um weiterzumachen. Danach geht es los.")
        assertTrue(k.isEcho("Start", 500)); assertTrue(k.isEcho("start.", 500)); assertTrue(k.isEcho("danach geht es los", 500)); assertFalse(k.isEcho("hallo start", 500)); assertFalse(k.isEcho("stopp", 500)); assertFalse(k.isEcho("", 500))
        k.endAll(10_000)
        assertTrue(k.isEcho("start", 11_999)); assertFalse(k.isEcho("start", 12_000)); assertFalse(k.isEcho("start", 20_000))
    }

    @Test fun severalOutputsAreRememberedEachWithItsOwnEnd() {
        val k = KnownOutput(2_000)
        k.begin("Erste Nachricht mit Senden."); k.endAll(1_000); k.begin("Zweite Nachricht."); 
        assertTrue(k.isEcho("senden", 1_500)); assertTrue(k.isEcho("zweite nachricht", 99_000)) // the second one is still being spoken
        k.endAll(100_000); assertFalse(k.isEcho("senden", 101_000)); assertTrue(k.isEcho("zweite nachricht", 101_999)); assertFalse(k.isEcho("zweite nachricht", 102_000))
    }
}
