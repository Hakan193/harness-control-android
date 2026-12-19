package io.harnesscontrol.app.voice

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardOption
import io.harnesscontrol.app.chat.OptionRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Whole runs of the automatic mode with a stand-in recognizer and a stand-in voice. Nothing here touches a microphone or a speaker. */
class AutoTest {
    private var t = 0L
    private val rec = FakeRecognizer()
    private val speaker = FakeSpeaker()
    private val guard = EchoGuard(1_000) { t }
    private val sent = mutableListOf<String>()
    private var sendOk = true
    private val answers = mutableListOf<Pair<String, String>>()
    private val cues = mutableListOf<Cue>()
    private lateinit var auto: AutoMode
    private val reader = Reader(speaker, guard, { auto.onReadState(it) }, { })
    private val host = object : AutoHost {
        override fun send(text: String, done: (Boolean) -> Unit) { sent += text; done(sendOk) }
        override fun answer(cardId: String, optionId: String) { answers += cardId to optionId }
        override fun cue(c: Cue) { cues += c }
    }

    init { auto = AutoMode(rec, reader, guard, host, { t }) }

    private fun start(words: AutoWords = defaultWords(VoiceLang.DE), lang: VoiceLang = VoiceLang.DE, voiceStop: Boolean = false) = auto.start(lang, words, false, voiceStop)
    private fun say(s: String) = auto.onResult(s)
    private fun pass(ms: Long) { t += ms; auto.tick() }
    private fun starts() = rec.calls.count { it.startsWith("start") }
    private fun micOn() = rec.calls.lastOrNull()?.startsWith("start") == true
    private fun finishReading() { var n = 0; while (reader.state.active && n++ < 50) reader.onDone(speaker.lastId) }
    private fun said() = speaker.said.map { it.second }

    private val yesNo = Card("c1", "alpha", "permission", "Weitermachen?", emptyList(), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, false, false)
    private val choices = Card("c2", "alpha", "ask", "Welche Variante?", emptyList(), listOf(CardOption("x", "Schnell"), CardOption("y", "Gründlich"), CardOption("z", "Beides")), false, true, false)
    private val multi = Card("c3", "alpha", "ask", "Was soll mit?", emptyList(), listOf(CardOption("p", "Tests"), CardOption("q", "Doku")), true, false, false)

    /** Gets the run to the point where the assistant is read to. */
    private fun sendSomething() { start(); say("Hallo Senden"); pass(1_500) }

    // --- listening and sending
    @Test fun startingListensAndTheTextShowsWhileSpeaking() {
        start(); assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals(listOf("start de-DE offline=false"), rec.calls)
        auto.onPartial("Hallo Komma"); assertEquals("Hallo,", auto.text); say("Hallo Komma Welt"); assertEquals("Hallo, Welt", auto.text)
    }

    @Test fun theSendWordAtTheEndAndSilenceSendsTheTextWithoutIt() {
        start(); say("Das ist ein Test Punkt Senden")
        pass(1_499); assertTrue(sent.isEmpty()); assertEquals(AutoPhase.LISTEN, auto.phase)
        pass(1); assertEquals(listOf("Das ist ein Test."), sent); assertEquals(AutoPhase.WAIT_REPLY, auto.phase); assertEquals(listOf(Cue.SENT), cues); assertEquals("", auto.text)
    }

    @Test fun afterSendingTheMicrophoneIsOff() { sendSomething(); assertEquals("cancel", rec.calls.last()); assertFalse(micOn()) }

    @Test fun theTimeLeftIsShown() { start(); say("Hallo Senden"); assertEquals(1_500L, auto.sendInMs); pass(600); assertEquals(900L, auto.sendInMs); say("noch was"); assertNull(auto.sendInMs) }

    @Test fun moreSpeakingInsideTheSilenceCancelsTheSending() {
        start(); say("Das ist gut Senden"); pass(1_000); say("und noch etwas"); pass(2_000)
        assertTrue(sent.isEmpty()); assertEquals("Das ist gut Senden und noch etwas", auto.text); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Senden"); pass(1_500); assertEquals(listOf("Das ist gut Senden und noch etwas"), sent)
    }

    @Test fun theSendWordInTheMiddleNeverSends() { start(); say("Bitte Senden sie mir das"); pass(10_000); assertTrue(sent.isEmpty()); assertEquals("Bitte Senden sie mir das", auto.text) }

    @Test fun aPartialResultCountsBecauseTheRecognizerStopsDeliveringWhenYouStopTalking() { start(); auto.onPartial("Hallo Senden"); pass(1_500); assertEquals(listOf("Hallo"), sent) }

    @Test fun anEmptyRoundDoesNotCancelTheSending() {
        start(); say("Hallo Senden"); pass(800); say(""); auto.onError(VoiceError.NOTHING_HEARD); pass(700)
        assertEquals(listOf("Hallo"), sent); assertTrue(starts() >= 3) // every round is followed by a new one
    }

    @Test fun onlyTheSendWordSendsNothing() { start(); say("Senden"); assertNull(auto.sendInMs); pass(5_000); assertTrue(sent.isEmpty()); assertEquals("", auto.text); assertEquals(AutoPhase.LISTEN, auto.phase) }

    @Test fun theSendWordCanBeSetAndMayHaveTwoWords() {
        start(AutoWords("schick ab", "Start", "Stopp", "Bestätigen")); say("Hallo Welt schick ab."); pass(1_500); assertEquals(listOf("Hallo Welt"), sent)
    }

    @Test fun aFailedSendKeepsTheTextAndGoesOnListening() {
        sendOk = false; start(); say("Wichtiger Text Senden"); pass(1_500)
        assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals(VoiceError.NOT_SENT, auto.error); assertEquals("Wichtiger Text", auto.text); assertTrue(micOn())
        sendOk = true; pass(5_000); assertEquals(1, sent.size) // the text without the send word does not send itself
        say("Senden"); pass(1_500); assertEquals(listOf("Wichtiger Text", "Wichtiger Text"), sent)
    }

    // --- the answer is read, then only the wake word counts
    @Test fun theAnswerIsReadAloudAndTheMicrophoneStaysOff() {
        sendSomething(); auto.onReply("m1", "Das ist die Antwort. Und noch ein Satz.")
        assertEquals(AutoPhase.READ, auto.phase); assertEquals(listOf("Das ist die Antwort."), said()); assertFalse(micOn())
        finishReading(); assertEquals(listOf("Das ist die Antwort.", "Und noch ein Satz."), said()); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun afterTheReadingTheMicrophoneWaitsForTheTailThenListensForTheWakeWordOnly() {
        sendSomething(); auto.onReply("m1", "Antwort."); t = 10_000; finishReading(); val before = starts()
        pass(500); assertEquals(before, starts()); assertEquals(AutoPhase.WAKE, auto.phase)
        pass(500); assertEquals(before + 1, starts()); assertEquals("start de-DE offline=true", rec.calls.last()) // waiting is asked to stay on the phone
    }

    @Test fun onlyTheWakeWordStartsDictationAgain() {
        sendSomething(); auto.onReply("m1", "Antwort."); finishReading(); pass(1_000)
        say("Ich will Start sagen"); say("Hallo Welt"); say("Start Start"); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals("", auto.text)
        say("Start."); assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals(Cue.WAKE, cues.last()); assertEquals("start de-DE offline=false", rec.calls.last())
        say("Weiter geht es Senden"); pass(1_500); assertEquals(listOf("Hallo", "Weiter geht es"), sent)
    }

    @Test fun theWakeWordCanBeSet() {
        start(AutoWords("Senden", "Hey Taps", "Stopp", "Bestätigen")); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Antwort."); finishReading(); pass(1_000)
        say("Start"); assertEquals(AutoPhase.WAKE, auto.phase); say("hey taps"); assertEquals(AutoPhase.LISTEN, auto.phase)
    }

    @Test fun repliesThatArriveWhileReadingAreReadOneAfterTheOther() {
        sendSomething(); auto.onReply("m1", "Eins."); auto.onReply("m2", "Zwei."); assertEquals(listOf("Eins."), said())
        reader.onDone(speaker.lastId); assertEquals(listOf("Eins.", "Zwei."), said()); assertEquals(AutoPhase.READ, auto.phase); reader.onDone(speaker.lastId); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun aReplyWhileYouDictateIsNotReadOverYouNorLaterOnceYouHaveSent() {
        start(); say("Ich diktiere gerade"); auto.onReply("m1", "Störung."); assertTrue(said().isEmpty()); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Senden"); pass(1_500); auto.onReply("m2", "Antwort."); assertEquals(listOf("Antwort."), said()) // the old one was dropped, not queued
    }

    @Test fun aReplyInTheWakeWaitIsRead() {
        sendSomething(); auto.onReply("m1", "Eins."); finishReading(); pass(1_000); auto.onReply("m2", "Später."); assertEquals(AutoPhase.READ, auto.phase); assertEquals("Später.", said().last())
        assertEquals("cancel", rec.calls.last())
    }

    // --- stop
    @Test fun theStopSquareEndsTheReadingForGoodAndWaitsForTheWakeWord() {
        sendSomething(); auto.onReply("m1", "Eins. Zwei."); auto.onReply("m2", "Drei."); auto.halt()
        assertFalse(reader.state.active); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals(1, speaker.stops); pass(1_000)
        assertEquals(listOf("Eins."), said()) // the rest and the queued message are dropped
        auto.onReply("m3", "Neu."); assertEquals("Neu.", said().last()) // and the dropped one does not come back before the new one
    }

    @Test fun stopAloneEndsTheRecordingButKeepsTheText() {
        start(); say("Das schreibe ich noch"); say("Stopp"); assertEquals(listOf("start de-DE offline=false", "start de-DE offline=true"), rec.calls.takeLast(2)); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals("Das schreibe ich noch", auto.text); assertEquals("start de-DE offline=true", rec.calls.last()) // now only the wake word is listened for
        pass(2_000); say("Start"); say("weiter Senden"); pass(1_500); assertEquals(listOf("Das schreibe ich noch weiter"), sent)
    }

    @Test fun stopInsideASentenceIsJustText() { start(); say("Bitte nicht stopp sagen"); assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals("Bitte nicht stopp sagen", auto.text) }

    @Test fun theStopSquareWhileRecordingActsLikeTheWord() {
        start(); say("Halber Text"); auto.halt(); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals("Halber Text", auto.text)
        assertEquals(listOf("start de-DE offline=false", "start de-DE offline=false", "cancel", "start de-DE offline=true"), rec.calls) // the running round is ended, then the wake word is listened for
    }

    @Test fun switchingOffStopsEverything() {
        sendSomething(); auto.onReply("m1", "Eins."); auto.stop()
        assertEquals(AutoPhase.OFF, auto.phase); assertFalse(reader.state.active); assertFalse(guard.speaking); say("Hallo Senden"); pass(2_000); assertEquals(1, sent.size)
    }

    // --- echo: the phone must never hear itself
    @Test fun theWakeWordInItsOwnReadingDoesNotWakeItEvenOverTheCarSpeaker() {
        sendSomething(); auto.onReply("m1", "Sage Start um weiterzumachen."); t = 10_000; finishReading()
        pass(1_500); say("Start"); assertEquals(AutoPhase.WAKE, auto.phase) // heard 1.5 s after the end: that is the phone itself
        pass(1_000); say("Start"); assertEquals(AutoPhase.LISTEN, auto.phase) // 2.5 s after the end: that is the user
    }

    @Test fun theWakeWordHeardWhileTheAnswerIsStillSpokenIsEchoToo() {
        sendSomething(); auto.onReply("m1", "Sage Start um weiterzumachen. Danach geht es los."); auto.onResult("Start"); assertEquals(AutoPhase.READ, auto.phase)
    }

    @Test fun aWakeWordThatIsNotInTheTextWakesAtOnceAfterTheTail() {
        sendSomething(); auto.onReply("m1", "Nur eine Antwort."); t = 10_000; finishReading(); pass(1_000); say("Start"); assertEquals(AutoPhase.LISTEN, auto.phase)
    }

    @Test fun theSendWordInTheEndOfTheReadingCannotSendAnything() {
        sendSomething(); auto.onReply("m1", "Dann sage Senden."); t = 10_000; finishReading(); pass(1_200); say("Start"); assertEquals(AutoPhase.LISTEN, auto.phase)
        pass(300); say("Senden"); pass(5_000); assertTrue("only the first message was sent", sent.size == 1); assertEquals("", auto.text) // the phone heard its own "Senden"
        pass(2_000); say("Hallo Senden"); pass(1_500); assertEquals(listOf("Hallo", "Hallo"), sent) // later, the user's own words count
    }

    @Test fun aSendWordHeardAsEchoRightAfterTheUsersOwnWordsSendsNothing() {
        sendSomething(); auto.onReply("m1", "Dann sage Senden."); t = 10_000; finishReading(); pass(1_200); say("Start"); t = 11_300; say("Mein Text")
        t = 11_500; say("Senden"); assertNull(auto.sendInMs); pass(5_000); assertEquals(1, sent.size); assertEquals("Mein Text", auto.text)
    }

    @Test fun aSentenceOfTheUserThatOnlyPartlyMatchesTheTextIsNotEcho() {
        sendSomething(); auto.onReply("m1", "Dann sage Senden."); t = 10_000; finishReading(); pass(1_200); say("Start"); say("Hallo sage Senden"); pass(1_500); assertEquals(listOf("Hallo", "Hallo sage"), sent)
    }

    @Test fun withoutVoiceStopNothingIsListenedToWhileReading() {
        sendSomething(); auto.onReply("m1", "Eins. Zwei."); assertFalse(micOn()); say("Stopp"); assertTrue(reader.state.active); assertEquals(AutoPhase.READ, auto.phase)
    }

    @Test fun withVoiceStopTheMicrophoneListensWhileReadingAndStopAloneStops() {
        start(voiceStop = true); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Eins. Zwei."); assertTrue(micOn()); say("Stopp")
        assertFalse(reader.state.active); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun withVoiceStopAStopWordInTheOwnTextIsIgnored() {
        start(voiceStop = true); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Sage Stopp zum Anhalten. Danach nichts."); say("Stopp"); assertTrue(reader.state.active)
        say("Hallo Welt"); assertTrue(reader.state.active) // other talk does not stop it
    }

    @Test fun withVoiceStopOtherSpeechDuringReadingIsNeverDictated() {
        start(voiceStop = true); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Eins."); say("Das Auto fährt vorbei Senden"); pass(5_000); assertEquals(1, sent.size); assertEquals("", auto.text)
    }

    // --- choice cards
    private fun toCardAnswer(c: Card) { sendSomething(); auto.onCard(c); finishReading(); t += 5_000; auto.tick() }

    @Test fun aYesNoCardIsReadAloudAndAnsweredOnlyAfterAConfirmation() {
        sendSomething(); auto.onCard(yesNo)
        assertEquals(AutoPhase.READ, auto.phase); assertTrue(said().first().contains("Weitermachen")); finishReading(); assertTrue(said().last().contains("Ja oder Nein"))
        t += 5_000; pass(0); assertEquals(AutoPhase.CARD_ANSWER, auto.phase); assertTrue(micOn())
        say("Ja"); assertEquals(AutoPhase.READ, auto.phase); assertEquals("Ich wähle Ja – sagen Sie Bestätigen.", said().last()); assertTrue(answers.isEmpty())
        finishReading(); t += 5_000; pass(0); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase)
        say("Bestätigen"); assertEquals(listOf("c1" to "1"), answers); assertEquals(Cue.CONFIRMED, cues.last()); assertEquals(AutoPhase.WAIT_REPLY, auto.phase)
    }

    @Test fun noAnsweredWithoutTheConfirmWord() {
        toCardAnswer(yesNo); say("Nein"); finishReading(); t += 5_000; pass(0); say("Ja"); say("Hallo"); say("Bestätigung"); assertTrue(answers.isEmpty())
        assertTrue(said().last().contains("Ja")) // "Ja" in the confirmation changes the choice and asks again
        assertEquals(AutoPhase.READ, auto.phase)
    }

    @Test fun theConfirmWordInsideASentenceDoesNotConfirm() {
        toCardAnswer(yesNo); say("Ja"); finishReading(); t += 5_000; pass(0); say("Nicht bestätigen"); say("Bestätigen bitte"); assertTrue(answers.isEmpty()); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase)
    }

    @Test fun anAnswerThatIsNotWhatTheCardOffersIsIgnored() { toCardAnswer(yesNo); say("Vielleicht"); say("C"); say("Ja Nein"); assertEquals(AutoPhase.CARD_ANSWER, auto.phase); assertTrue(said().none { it.startsWith("Ich wähle") }) }

    @Test fun lettersAnswerAChoiceCard() {
        toCardAnswer(choices); say("Option B"); assertEquals("Ich wähle B – sagen Sie Bestätigen.", said().last()); finishReading(); t += 5_000; pass(0)
        say("Bestätigen"); assertEquals(listOf("c2" to "y"), answers)
    }

    @Test fun aChoiceCardReadsItsLettersAndLabels() {
        sendSomething(); auto.onCard(choices); finishReading()
        val all = said().joinToString(" "); assertTrue(all, all.contains("Option A: Schnell") && all.contains("Option B: Gründlich") && all.contains("Option C: Beides") && all.contains("Welche Variante"))
    }

    @Test fun theConfirmationWordInThePhonesOwnPromptIsNeverTakenAsTheUsers() {
        toCardAnswer(yesNo); say("Ja"); t = 50_000; finishReading()
        pass(1_000); say("Bestätigen"); assertTrue("heard 1 s after the prompt ended: the phone itself", answers.isEmpty()); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase)
        pass(1_100); say("Bestätigen"); assertEquals(listOf("c1" to "1"), answers)
    }

    @Test fun theLettersInThePhonesOwnPromptAreEchoToo() {
        sendSomething(); auto.onCard(choices); t = 20_000; finishReading(); pass(1_000); say("B"); assertEquals(AutoPhase.CARD_ANSWER, auto.phase); assertFalse(said().any { it.startsWith("Ich wähle") })
        pass(1_100); say("B"); assertTrue(said().last().startsWith("Ich wähle B"))
    }

    @Test fun anotherChoiceInTheConfirmationChangesTheCandidate() {
        toCardAnswer(choices); say("A"); finishReading(); t += 5_000; pass(0); say("C"); assertEquals("Ich wähle C – sagen Sie Bestätigen.", said().last()); finishReading(); t += 5_000; pass(0); say("Bestätigen"); assertEquals(listOf("c2" to "z"), answers)
    }

    @Test fun stopInTheConfirmationDropsTheAnswerAndWaitsForTheWakeWord() {
        toCardAnswer(yesNo); say("Ja"); finishReading(); t += 5_000; pass(0); say("Stopp"); assertTrue(answers.isEmpty()); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun withoutAConfirmationInTimeTheChoiceIsDropped() {
        toCardAnswer(yesNo); say("Ja"); finishReading(); t += 5_000; pass(0); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase)
        pass(11_999); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase); pass(2); assertEquals(AutoPhase.CARD_ANSWER, auto.phase); assertNull(auto.candidate); assertTrue(answers.isEmpty())
    }

    @Test fun aManyChoiceCardIsReadButHasToBeAnsweredOnTheScreen() {
        sendSomething(); auto.onCard(multi); finishReading(); assertTrue(said().joinToString(" ").contains("Bildschirm")); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun aCardThatComesWhileYouDictateWaitsForTheScreenAndIsNotAskedLater() {
        start(); say("Ich diktiere"); auto.onCard(yesNo); assertTrue(said().isEmpty()); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Senden"); pass(1_500); auto.onReply("m2", "Antwort."); assertEquals(listOf("Antwort."), said())
    }

    @Test fun afterTheAnswerTheNextReplyIsReadAgain() {
        toCardAnswer(yesNo); say("Ja"); finishReading(); t += 5_000; pass(0); say("Bestätigen"); auto.onReply("m9", "Fertig."); assertEquals(AutoPhase.READ, auto.phase); assertEquals("Fertig.", said().last())
    }

    // --- English
    @Test fun englishWordsAndPhrasesWork() {
        start(defaultWords(VoiceLang.EN), VoiceLang.EN); say("Hello comma world send"); pass(1_500); assertEquals(listOf("Hello, world"), sent)
        auto.onCard(yesNo); finishReading(); assertEquals("Say Yes or No.", said().last()); t += 5_000; pass(0); say("yes"); assertEquals("I choose Yes – say Confirm.", said().last())
    }

    // --- errors
    @Test fun aRealRecognizerErrorSwitchesTheModeOffAndSaysWhy() { start(); say("Hallo"); auto.onError(VoiceError.NETWORK); assertEquals(AutoPhase.OFF, auto.phase); assertEquals(VoiceError.NETWORK, auto.error); assertEquals("cancel", rec.calls.last()) }

    @Test fun aSpeechEngineErrorWhileReadingGoesOnToTheWakeWait() { sendSomething(); auto.onReply("m1", "Eins."); reader.onError(speaker.lastId, VoiceError.SPEECH_ENGINE); assertEquals(AutoPhase.WAKE, auto.phase) }
}
