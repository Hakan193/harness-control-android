package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stand-in recognizer: it only writes down what it was asked, the test plays the recognizer's answers. */
class FakeRecognizer : Recognizer {
    val calls = mutableListOf<String>()
    override fun start(lang: VoiceLang, offline: Boolean) { calls += "start ${lang.tag} offline=$offline" }
    override fun stop() { calls += "stop" }
    override fun cancel() { calls += "cancel" }
}

class DictationTest {
    private var t = 0L
    private val rec = FakeRecognizer()
    private val guard = EchoGuard(1_000) { t }
    private val session = DictationSession(rec, guard, { t })
    private var field = ""

    private fun start(text: String = "", lang: VoiceLang = VoiceLang.DE, offline: Boolean = false) = session.start(text, lang, offline) { field = it }

    @Test fun startingAsksTheRecognizerForTheLanguageAndOfflineWish() {
        assertTrue(start("x", VoiceLang.EN, true)); assertEquals(DictState.LISTENING, session.state); assertEquals(listOf("start en-US offline=true"), rec.calls)
    }

    @Test fun partialResultsShowLiveInTheFieldAndTheFinalOneStays() {
        start("Hallo")
        session.onPartial("wie"); assertEquals("Hallo wie", field)
        session.onPartial("wie geht Komma"); assertEquals("Hallo wie geht,", field)
        session.onResult("wie geht es Fragezeichen"); assertEquals("Hallo wie geht es?", field)
    }

    @Test fun listeningGoesOnAfterEachResultUntilStopped() {
        start()
        session.onResult("eins Punkt"); session.onResult("zwei Punkt")
        assertEquals("Eins. Zwei.", field); assertEquals(DictState.LISTENING, session.state)
        assertEquals(listOf("start de-DE offline=false", "start de-DE offline=false", "start de-DE offline=false"), rec.calls)
    }

    @Test fun stopWaitsForTheLastResultAndKeepsIt() {
        start(); session.onPartial("fast fertig"); session.stop()
        assertEquals(DictState.STOPPING, session.state); assertEquals("stop", rec.calls.last())
        session.onResult("fast fertig Punkt"); assertEquals(DictState.IDLE, session.state); assertEquals("Fast fertig.", field); assertEquals(1, rec.calls.count { it.startsWith("start") })
    }

    @Test fun stopWithoutAnswerIsForcedAfterAShortWhileAndTheTextStays() {
        start(); session.onPartial("halb"); session.stop()
        t = 2_999; session.tick(); assertEquals(DictState.STOPPING, session.state)
        t = 3_001; session.tick(); assertEquals(DictState.IDLE, session.state); assertEquals("cancel", rec.calls.last()); assertEquals("Halb", field)
    }

    @Test fun twoSilentRoundsInARowEndTheListening() {
        start(); session.onError(VoiceError.NOTHING_HEARD); assertEquals(DictState.LISTENING, session.state)
        session.onError(VoiceError.NOTHING_HEARD); assertEquals(DictState.IDLE, session.state); assertEquals(VoiceError.NOTHING_HEARD, session.error)
    }

    @Test fun speechBetweenSilentRoundsStartsTheCountAgain() {
        start(); session.onError(VoiceError.NOTHING_HEARD); session.onResult("da"); session.onError(VoiceError.NOTHING_HEARD)
        assertEquals(DictState.LISTENING, session.state)
    }

    @Test fun anEmptyResultCountsAsSilence() { start(); session.onResult(""); session.onResult("  "); assertEquals(DictState.IDLE, session.state) }

    @Test fun aRealErrorEndsItAndTellsWhat() {
        start(); session.onPartial("abc"); session.onError(VoiceError.NETWORK)
        assertEquals(DictState.IDLE, session.state); assertEquals(VoiceError.NETWORK, session.error); assertEquals("Abc", field)
    }

    @Test fun anErrorWhileStoppingJustEnds() { start(); session.stop(); session.onError(VoiceError.NOTHING_HEARD); assertEquals(DictState.IDLE, session.state); assertNull(session.error) }

    @Test fun aSecondStartWhileRunningIsIgnored() { start(); assertFalse(start("other")); assertEquals(1, rec.calls.size) }

    @Test fun startingClearsAnOldError() { start(); session.onError(VoiceError.NETWORK); start(); assertNull(session.error) }

    @Test fun answersAfterTheEndAreIgnored() { start(); session.cancel(); session.onPartial("spät"); session.onResult("spät"); assertEquals("", field); assertEquals(DictState.IDLE, session.state) }

    @Test fun cancelStopsTheRecognizerAndKeepsTheText() { start(); session.onPartial("bleibt"); session.cancel(); assertEquals("cancel", rec.calls.last()); assertEquals("Bleibt", field); assertEquals(DictState.IDLE, session.state) }

    // --- echo protection: the microphone stays shut while the phone talks
    @Test fun nothingIsRecordedWhileSomethingIsReadAloud() {
        guard.speechStarted()
        assertFalse(start()); assertEquals(VoiceError.READING, session.error); assertEquals(DictState.IDLE, session.state); assertTrue(rec.calls.isEmpty())
    }

    @Test fun theRoomRingsOnForAShortWhileAfterReading() {
        guard.speechStarted(); t = 10_000; guard.speechEnded()
        t = 10_500; assertFalse(guard.mayListen()); assertFalse(start()); assertTrue(rec.calls.isEmpty())
        t = 11_000; assertTrue(guard.mayListen()); assertTrue(start())
    }

    @Test fun aGuardThatNeverSpokeAllowsListening() { assertTrue(guard.mayListen()); assertFalse(guard.speaking) }

    @Test fun readingThatStartsWhileListeningCutsTheMicrophone() {
        start(); session.onPartial("mitten drin"); session.cancel()
        assertEquals(DictState.IDLE, session.state); assertEquals("cancel", rec.calls.last())
    }

    @Test fun androidErrorCodesAreMapped() {
        assertEquals(VoiceError.NOTHING_HEARD, mapRecognizerError(7)); assertEquals(VoiceError.NOTHING_HEARD, mapRecognizerError(6))
        for (c in listOf(1, 2, 4, 10)) assertEquals("code $c", VoiceError.NETWORK, mapRecognizerError(c))
        assertEquals(VoiceError.AUDIO, mapRecognizerError(3)); assertEquals(VoiceError.PERMISSION, mapRecognizerError(9)); assertEquals(VoiceError.BUSY, mapRecognizerError(8))
        assertEquals(VoiceError.LANGUAGE_UNSUPPORTED, mapRecognizerError(12)); assertEquals(VoiceError.LANGUAGE_MISSING, mapRecognizerError(13))
        assertEquals(VoiceError.OTHER, mapRecognizerError(5)); assertEquals(VoiceError.OTHER, mapRecognizerError(99))
    }
}
