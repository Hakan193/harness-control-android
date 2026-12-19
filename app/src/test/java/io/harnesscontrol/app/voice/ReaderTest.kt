package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stand-in voice: it writes down what it is told to say; the test says when it is done. */
class FakeSpeaker : Speaker {
    val said = mutableListOf<Triple<String, String, VoiceLang>>()
    var stops = 0
    override fun speak(utteranceId: String, text: String, lang: VoiceLang) { said += Triple(utteranceId, text, lang) }
    override fun stop() { stops++ }
    val lastId get() = said.last().first
}

class ReaderTest {
    private var t = 0L
    private val speaker = FakeSpeaker()
    private val guard = EchoGuard(0) { t }
    private val states = mutableListOf<ReadState>()
    private var started = 0
    private val reader = Reader(speaker, guard, { states += it }, { started++ })
    private val text = "Erster Satz. Zweiter Satz. Dritter Satz."

    private fun finishCurrent() = reader.onDone(speaker.lastId)

    @Test fun aMessageIsReadSentenceBySentenceAndEnds() {
        assertTrue(reader.play("m1", text, VoiceLang.DE))
        assertEquals(listOf("Erster Satz."), speaker.said.map { it.second }); assertEquals(0, reader.state.index); assertEquals("m1", reader.state.messageId)
        finishCurrent(); assertEquals("Zweiter Satz.", speaker.said.last().second); assertEquals(1, reader.state.index)
        finishCurrent(); finishCurrent()
        assertEquals(listOf("Erster Satz.", "Zweiter Satz.", "Dritter Satz."), speaker.said.map { it.second }); assertFalse(reader.state.active); assertNull(reader.state.messageId)
        assertEquals("the voice is released at the natural end", 1, speaker.stops)
    }

    @Test fun theSpokenLanguageIsPassedOn() { reader.play("m", "Hello there.", VoiceLang.EN); assertEquals(VoiceLang.EN, speaker.said.single().third) }

    @Test fun readingFromATappedPositionStartsAtThatSentenceAndGoesOn() {
        reader.play("m1", text, VoiceLang.DE, text.indexOf("Zweiter") + 3)
        assertEquals("Zweiter Satz.", speaker.said.single().second); assertEquals(1, reader.state.index)
        finishCurrent(); assertEquals("Dritter Satz.", speaker.said.last().second)
    }

    @Test fun theCurrentSentenceIsMarkedInTheText() {
        reader.play("m1", text, VoiceLang.DE)
        assertEquals("Erster Satz.", text.substring(reader.state.range!!.first, reader.state.range!!.last + 1)); finishCurrent()
        assertEquals("Zweiter Satz.", text.substring(reader.state.range!!.first, reader.state.range!!.last + 1))
    }

    @Test fun tappingAnotherPlaceWhileReadingJumpsThere() {
        reader.play("m1", text, VoiceLang.DE); val first = speaker.lastId
        reader.play("m1", text, VoiceLang.DE, text.indexOf("Dritter"))
        assertEquals("Dritter Satz.", speaker.said.last().second); reader.onDone(first); assertEquals(2, reader.state.index) // the old voice finishing late changes nothing
        assertEquals(2, speaker.said.size)
    }

    @Test fun stopSilencesTheVoiceAndForgetsLateAnswers() {
        reader.play("m1", text, VoiceLang.DE); val id = speaker.lastId
        reader.stop(); assertEquals(1, speaker.stops); assertFalse(reader.state.active); assertNull(reader.state.messageId)
        reader.onDone(id); assertEquals(1, speaker.said.size)
    }

    @Test fun stopWithNothingPlayingDoesNothing() { reader.stop(); assertEquals(0, speaker.stops) }

    @Test fun startingAnotherMessageReplacesTheFirst() {
        reader.play("m1", text, VoiceLang.DE); val old = speaker.lastId
        reader.play("m2", "Ganz anders.", VoiceLang.DE)
        assertEquals("the first voice is silenced before the second speaks", 1, speaker.stops)
        assertEquals("m2", reader.state.messageId); reader.onDone(old); assertEquals("m2", reader.state.messageId); assertEquals(2, speaker.said.size)
    }

    @Test fun theToggleStartsAndStops() {
        reader.toggle("m1", text, VoiceLang.DE); assertTrue(reader.state.active)
        reader.toggle("m1", text, VoiceLang.DE); assertFalse(reader.state.active)
        reader.toggle("m1", text, VoiceLang.DE); reader.toggle("m2", "Anderes.", VoiceLang.DE); assertEquals("m2", reader.state.messageId)
    }

    @Test fun aMessageWithNothingToSayIsNotStarted() { assertFalse(reader.play("m", " \n ", VoiceLang.DE)); assertTrue(speaker.said.isEmpty()); assertEquals(0, started) }

    @Test fun anErrorEndsTheReadingAndTellsWhy() {
        reader.play("m1", text, VoiceLang.DE); reader.onError(speaker.lastId, VoiceError.SPEECH_ENGINE)
        assertFalse(reader.state.active); assertEquals(VoiceError.SPEECH_ENGINE, reader.state.error); assertFalse(guard.speaking); assertEquals("the voice is silenced after an error", 1, speaker.stops)
    }

    @Test fun aNewReadingClearsTheOldError() {
        reader.play("m1", text, VoiceLang.DE); reader.onError(speaker.lastId, VoiceError.SPEECH_ENGINE); reader.play("m1", text, VoiceLang.DE); assertNull(reader.state.error)
    }

    // --- echo protection from the reading side
    @Test fun theMicrophoneGuardKnowsWhileReadingAndAfter() {
        reader.play("m1", "Nur einer.", VoiceLang.DE); assertTrue(guard.speaking); assertFalse(guard.mayListen())
        finishCurrent(); assertFalse(guard.speaking); assertTrue(guard.mayListen())
    }

    @Test fun stoppingAlsoFreesTheMicrophone() { reader.play("m1", text, VoiceLang.DE); reader.stop(); assertTrue(guard.mayListen()) }

    @Test fun startingToReadTellsTheListenerSoDictationCanBeCut() { reader.play("m1", text, VoiceLang.DE); assertEquals(1, started); reader.play("m1", text, VoiceLang.DE, 20); assertEquals(2, started) }

    @Test fun everyChangeIsReportedToTheScreen() { reader.play("m1", "Eins. Zwei.", VoiceLang.DE); finishCurrent(); finishCurrent(); assertTrue(states.size >= 3); assertFalse(states.last().active) }
}
