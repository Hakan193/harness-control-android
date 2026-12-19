package io.harnesscontrol.app.voice

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudAudioTest {
    private val n = SAMPLE_RATE * Utterances.FRAME_MS / 1000
    private fun quiet(level: Int = 40) = ShortArray(n) { if (it % 2 == 0) level.toShort() else (-level).toShort() }
    private fun loud(level: Int = 6000) = ShortArray(n) { if (it % 2 == 0) level.toShort() else (-level).toShort() }
    private fun ms(m: Int) = m / Utterances.FRAME_MS

    @Test fun aWavFileHasTheHeaderTheServicesExpect() {
        val b = ByteBuffer.wrap(wavOf(shortArrayOf(1, -2, 3))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("RIFF", String(b.array(), 0, 4)); assertEquals(36 + 6, b.getInt(4)); assertEquals("WAVEfmt ", String(b.array(), 8, 8)); assertEquals(16, b.getInt(16))
        assertEquals(1, b.getShort(20).toInt()); assertEquals(1, b.getShort(22).toInt()); assertEquals(SAMPLE_RATE, b.getInt(24)); assertEquals(SAMPLE_RATE * 2, b.getInt(28)); assertEquals(2, b.getShort(32).toInt()); assertEquals(16, b.getShort(34).toInt())
        assertEquals("data", String(b.array(), 36, 4)); assertEquals(6, b.getInt(40)); assertEquals(1, b.getShort(44).toInt()); assertEquals(-2, b.getShort(46).toInt()); assertEquals(44 + 6, b.array().size)
    }

    @Test fun anUtteranceEndsAfterThePauseAndKeepsALittleBeforeTheSpeech() {
        val u = Utterances(); val events = mutableListOf<Utterances.Event>()
        repeat(ms(1000)) { u.feed(quiet())?.let { events += it } }
        repeat(ms(1000)) { u.feed(loud())?.let { events += it } }
        repeat(ms(2000)) { u.feed(quiet())?.let { events += it } }
        val e = events.single() as Utterances.Event.Utterance
        val speechFrames = ms(1000); val frames = e.pcm.size / n
        assertTrue("speech + pre-roll + pause: $frames", frames > speechFrames + 3 && frames <= speechFrames + 8 + ms(Utterances.END_SILENCE_MS) + 1)
        assertTrue("starts with the quiet frames before the speech", e.pcm[0].toInt() in -60..60)
    }

    @Test fun twoUtterancesAreTwoEventsAndNoSilenceBetweenIsSent() {
        val u = Utterances(); var got = 0
        repeat(2) { repeat(ms(600)) { u.feed(loud()) }; repeat(ms(1500)) { if (u.feed(quiet()) is Utterances.Event.Utterance) got++ } }
        assertEquals(2, got)
    }

    @Test fun noSpeechForALongTimeIsNothingHeard() {
        val u = Utterances(); var event: Utterances.Event? = null
        repeat(ms(Utterances.NO_SPEECH_MS) + 2) { u.feed(quiet())?.let { event = it } }
        assertTrue(event is Utterances.Event.NothingHeard)
    }

    @Test fun aSingleClickIsNoSpeech() {
        val u = Utterances(); var event: Utterances.Event? = null
        u.feed(quiet()); u.feed(loud()); repeat(2 * ms(Utterances.NO_SPEECH_MS)) { u.feed(quiet())?.let { event = it } }
        assertTrue(event is Utterances.Event.NothingHeard); assertNull(u.flush())
    }

    @Test fun aBackgroundHumIsNotSpeechButSpeechOverItIs() {
        val u = Utterances(); var event: Utterances.Event? = null
        repeat(ms(2000)) { u.feed(quiet(300)) }
        repeat(ms(500)) { u.feed(loud(5000)) }
        repeat(ms(1500)) { u.feed(quiet(300))?.let { event = it } }
        assertNotNull((event as? Utterances.Event.Utterance))
    }

    @Test fun veryLongSpeechIsCutAtTheLimit() {
        val u = Utterances(); var got = 0
        repeat(ms(Utterances.MAX_UTTERANCE_MS) + ms(2000)) { if (u.feed(loud()) is Utterances.Event.Utterance) got++ }
        assertTrue(got >= 1)
    }

    @Test fun flushGivesWhatWasSaidSoFarOnce() {
        val u = Utterances(); repeat(ms(1000)) { u.feed(loud()) }
        val f = u.flush(); assertNotNull(f); assertTrue(f!!.size >= ms(1000) * n); assertNull(u.flush())
    }
}

class CloudCoreTest {
    class Sink : AndroidRecognizer.Sink {
        val log = mutableListOf<String>()
        override fun onPartial(text: String) { log += "partial:$text" }
        override fun onResult(text: String) { log += "result:$text" }
        override fun onError(e: VoiceError) { log += "error:$e" }
    }
    private val sink = Sink()
    private val uploads = mutableListOf<Pair<Int, ShortArray>>()
    private val core = CloudCore(sink) { run, pcm -> uploads += run to pcm }
    private val n = SAMPLE_RATE * Utterances.FRAME_MS / 1000
    private fun quiet() = ShortArray(n) { if (it % 2 == 0) 40 else -40 }
    private fun loud() = ShortArray(n) { if (it % 2 == 0) 6000 else -6000 }
    private fun say(ms: Int) = repeat(ms / Utterances.FRAME_MS) { core.frame(loud()) }
    private fun pause(ms: Int) = repeat(ms / Utterances.FRAME_MS) { core.frame(quiet()) }

    @Test fun theMicrophoneStaysOpenWhileTheFirstUtteranceIsUploaded() {
        core.start(); say(1000); pause(1500)
        assertEquals(1, uploads.size); assertTrue("still recording", core.capturing)
        say(1000); pause(1500); assertEquals(2, uploads.size)
        core.start() // the dictation asks for the next round after the first result: no new start, nothing lost
        assertEquals(2, uploads.size); assertTrue(core.capturing)
    }

    @Test fun answersGoToTheSinkInOrderAsTheyCome() {
        core.start(); say(1000); pause(1500); core.uploaded(uploads[0].first, ApiResult.Ok("Erster Teil"))
        assertEquals(listOf("result:Erster Teil"), sink.log)
    }

    @Test fun afterStopEverythingOnItsWayIsDeliveredAsOneText() {
        core.start(); say(1000); pause(1500); say(800) // one is on its way, one is being said
        core.stop(); assertEquals(false, core.capturing); assertEquals(2, uploads.size)
        core.uploaded(uploads[0].first, ApiResult.Ok("Eins")); assertTrue("not yet: one is missing", sink.log.isEmpty())
        core.uploaded(uploads[1].first, ApiResult.Ok("zwei")); assertEquals(listOf("result:Eins zwei"), sink.log)
    }

    @Test fun stopWithNothingSaidAnswersAtOnceWithAnEmptyResult() { core.start(); pause(500); core.stop(); assertEquals(listOf("result:"), sink.log) }

    @Test fun cancelDropsLateAnswers() {
        core.start(); say(1000); pause(1500); val first = uploads[0].first
        core.cancel(); core.uploaded(first, ApiResult.Ok("late")); assertTrue(sink.log.isEmpty()); assertEquals(false, core.capturing)
        core.start(); core.uploaded(first, ApiResult.Ok("late again")); assertTrue("an answer of the earlier run stays dropped", sink.log.isEmpty())
    }

    @Test fun anAnswerOfAnEarlierRunDoesNotCountForTheNextOne() {
        core.start(); say(1000); pause(1500); val old = uploads[0].first; core.cancel()
        core.start(); say(1000); pause(1500); assertEquals(2, uploads.size)
        core.uploaded(old, ApiResult.Ok("late")); assertTrue("the old answer is dropped", sink.log.isEmpty())
        core.uploaded(uploads[1].first, ApiResult.Ok("new")); assertEquals(listOf("result:new"), sink.log)
    }

    @Test fun aFailedUploadIsReportedAndTheProviderErrorSurvives() {
        core.start(); say(1000); pause(1500); core.uploaded(uploads[0].first, ApiResult.Fail(VoiceError.KEY_REJECTED)); assertEquals(listOf("error:KEY_REJECTED"), sink.log)
    }

    @Test fun aFailureAfterStopStillDeliversWhatWasUnderstood() {
        core.start(); say(1000); pause(1500); say(800); core.stop()
        core.uploaded(uploads[0].first, ApiResult.Ok("Eins")); core.uploaded(uploads[1].first, ApiResult.Fail(VoiceError.NETWORK)); assertEquals(listOf("result:Eins"), sink.log)
    }

    @Test fun longSilenceEndsTheRoundWithNothingHeardOnceNothingIsOnItsWay() {
        core.start(); pause(Utterances.NO_SPEECH_MS + 200); assertEquals(listOf("error:NOTHING_HEARD"), sink.log); assertEquals(false, core.capturing)
        core.start(); assertTrue(core.capturing)
    }

    @Test fun silenceAfterAnUtteranceStillOnItsWayWaitsForTheAnswerFirst() {
        core.start(); say(1000); pause(1500); pause(Utterances.NO_SPEECH_MS + 200)
        assertTrue("the answer is not here yet: nothing reported", sink.log.isEmpty())
        core.uploaded(uploads[0].first, ApiResult.Ok("Text")); assertEquals("result:Text", sink.log.first())
    }

    @Test fun framesWhileNotRecordingAreIgnored() { say(1000); pause(1500); assertTrue(uploads.isEmpty()) }

    @Test fun readerAsksTheVoiceToPrepareTheNextSentence() {
        val seen = mutableListOf<String>()
        val sp = object : Speaker { override fun speak(utteranceId: String, text: String, lang: VoiceLang) {}; override fun stop() {}; override fun prefetch(text: String, lang: VoiceLang) { seen += text } }
        val r = Reader(sp, EchoGuard(0) { 0 }, {}, {})
        r.play("m", "Erster Satz. Zweiter Satz. Dritter Satz.", VoiceLang.DE); assertEquals(listOf("Zweiter Satz."), seen)
        r.onDone("r1:0"); assertEquals(listOf("Zweiter Satz.", "Dritter Satz."), seen)
        r.onDone("r1:1"); assertEquals("the last sentence has no next one", 2, seen.size)
    }
}
