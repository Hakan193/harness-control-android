package io.harnesscontrol.app.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderPauseTest {
    private val speaker = FakeSpeaker()
    private val guard = EchoGuard(0) { 0 }
    private var started = 0
    private val reader = Reader(speaker, guard, {}, { started++ })
    private val text = "Erster Satz. Zweiter Satz. Dritter Satz."

    @Test fun pauseKeepsThePlaceAndSilencesTheVoice() {
        reader.play("m1", text, VoiceLang.DE); val first = speaker.lastId; reader.onDone(first)
        val stops = speaker.stops; val old = speaker.lastId
        reader.pause()
        assertTrue(reader.state.paused); assertFalse(reader.state.active); assertEquals(1, reader.state.index); assertEquals("m1", reader.state.messageId)
        assertEquals("the voice was silenced", stops + 1, speaker.stops); assertFalse("the microphone may open while paused", guard.speaking)
        assertEquals("the marked sentence stays", "Zweiter Satz.".length, reader.state.range!!.count())
        reader.onDone(old); assertEquals("a late report of the silenced voice changes nothing", 1, reader.state.index); assertEquals(2, speaker.said.size)
    }

    @Test fun resumeSaysTheSameSentenceAgainAndGoesOn() {
        reader.play("m1", text, VoiceLang.DE); reader.onDone(speaker.lastId); val before = speaker.said.size
        reader.pause(); reader.resume()
        assertEquals(before + 1, speaker.said.size); assertEquals("Zweiter Satz.", speaker.said.last().second)
        assertTrue(reader.state.active); assertFalse(reader.state.paused); assertTrue(guard.speaking); assertEquals(2, started)
        reader.onDone(speaker.lastId); assertEquals("Dritter Satz.", speaker.said.last().second)
    }

    @Test fun thePlayButtonStartsPausesAndGoesOn() {
        reader.toggle("m1", text, VoiceLang.DE); assertTrue(reader.state.active)
        reader.toggle("m1", text, VoiceLang.DE); assertTrue(reader.state.paused)
        reader.toggle("m1", text, VoiceLang.DE); assertTrue(reader.state.active); assertEquals(0, reader.state.index)
        reader.toggle("m1", text, VoiceLang.DE); reader.toggle("m2", "Anderes.", VoiceLang.DE)
        assertEquals("another message starts at once", "m2", reader.state.messageId); assertFalse(reader.state.paused); assertTrue(reader.state.active)
    }

    @Test fun thePlayButtonGoesOnWhereItPaused() {
        reader.toggle("m1", text, VoiceLang.DE); reader.onDone(speaker.lastId)
        reader.toggle("m1", text, VoiceLang.DE); assertTrue(reader.state.paused)
        reader.toggle("m1", text, VoiceLang.DE); assertEquals(1, reader.state.index); assertEquals("Zweiter Satz.", speaker.said.last().second)
    }

    @Test fun stopEndsAPausedReadingForGood() {
        reader.play("m1", text, VoiceLang.DE); reader.pause(); reader.stop()
        assertNull(reader.state.messageId); assertFalse(reader.state.paused); reader.resume(); assertNull("nothing to go on with", reader.state.messageId)
    }

    @Test fun tappingASentenceWhilePausedStartsThere() {
        reader.play("m1", text, VoiceLang.DE); reader.pause()
        reader.play("m1", text, VoiceLang.DE, fromOffset = text.indexOf("Dritter")); assertFalse(reader.state.paused); assertEquals("Dritter Satz.", speaker.said.last().second)
    }

    @Test fun pausingWhenNothingIsReadDoesNothing() { reader.pause(); assertNull(reader.state.messageId); assertFalse(reader.state.paused); reader.resume(); assertTrue(speaker.said.isEmpty()) }

    @Test fun anErrorWhilePausedCannotHappenAndLateErrorsAreIgnored() {
        reader.play("m1", text, VoiceLang.DE); val id = speaker.lastId; reader.pause(); reader.onError(id, VoiceError.SPEECH_ENGINE)
        assertTrue(reader.state.paused); assertNull(reader.state.error)
    }
}
