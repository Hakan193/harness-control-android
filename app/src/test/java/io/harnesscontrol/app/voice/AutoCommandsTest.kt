package io.harnesscontrol.app.voice

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardOption
import io.harnesscontrol.app.chat.OptionRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import io.harnesscontrol.app.voice.auto.KeyAction
import io.harnesscontrol.app.voice.auto.press

/** Package C2: spoken commands, taps and media keys, the offline wake recognizer, dangerous questions. Stand-ins only, no microphone. */
class AutoCommandsTest {
    private var t = 0L
    private val rec = FakeRecognizer()
    private val wakeRec = FakeRecognizer()
    private val speaker = FakeSpeaker()
    private val guard = EchoGuard(1_000) { t }
    private val sent = mutableListOf<String>()
    private val answers = mutableListOf<Pair<String, String>>()
    private val customAnswers = mutableListOf<Pair<String, String>>()
    private val offs = mutableListOf<String>()
    private val cues = mutableListOf<Cue>()
    private var withWake = false
    private lateinit var auto: AutoMode
    private val reader = Reader(speaker, guard, { auto.onReadState(it) }, { })
    private val host = object : AutoHost {
        override fun send(text: String, done: (Boolean) -> Unit) { sent += text; done(true) }
        override fun answer(cardId: String, optionId: String) { answers += cardId to optionId }
        override fun answerText(cardId: String, text: String, done: (Boolean) -> Unit) { customAnswers += cardId to text; done(true) }
        override fun cue(c: Cue) { cues += c }
        override fun autoOff(leftover: String) { offs += leftover }
    }

    private fun build(wake: Boolean = false) { withWake = wake; auto = AutoMode(rec, reader, guard, host, { t }, wake = { if (withWake) wakeRec else null }) }
    init { build() }

    private fun start(lang: VoiceLang = VoiceLang.DE, voiceStop: Boolean = false) = auto.start(lang, defaultWords(lang), false, voiceStop)
    private fun say(s: String) = auto.onResult(s)
    private fun pass(ms: Long) { t += ms; auto.tick() }
    private fun said() = speaker.said.map { it.second }
    private fun allSaid() = said().joinToString(" ")
    private fun finishReading() { var n = 0; while (reader.state.active && n++ < 50) reader.onDone(speaker.lastId) }
    private fun toWake() { start(); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Antwort."); finishReading(); pass(1_000) }

    private val yesNo = Card("c1", "alpha", "permission", "Datei löschen?", emptyList(), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, false, false)
    private val harmless = Card("c4", "alpha", "permission", "Weitermachen?", emptyList(), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, false, false)
    private val choices = Card("c2", "alpha", "ask", "Welche Variante?", emptyList(), listOf(CardOption("x", "Schnell"), CardOption("y", "Gründlich")), false, true, false)
    private val screenOnly = Card("c5", "alpha", "permission", "Im Terminal bestätigen", emptyList(), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, false, true, actionable = false)

    private fun toCard(c: Card) { toWake(); auto.onCard(c); finishReading() }

    // --- spoken commands while dictating
    @Test fun deleteThatRemovesTheLastSentenceOnly() {
        start(); say("Erster Satz Punkt Zweiter Satz"); say("lösch das"); assertEquals("Erster Satz.", auto.text); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Lösche das."); assertEquals("", auto.text)
        say("Neuer Satz Senden"); pass(1_500); assertEquals(listOf("Neuer Satz"), sent)
    }

    @Test fun deleteThatKeepsTheRestWhenTheLastSentenceIsEnded() {
        start(); say("Eins Punkt Zwei Punkt"); say("lösch das"); assertEquals("Eins.", auto.text); say("weiter Senden"); pass(1_500); assertEquals(listOf("Eins. Weiter"), sent)
    }

    @Test fun deleteThatInsideASentenceIsJustText() { start(); say("bitte lösch das nicht"); assertEquals("Bitte lösch das nicht", auto.text) }

    @Test fun deleteThatCancelsASendThatWasAboutToGo() {
        start(); say("Hallo Punkt Falsch Senden"); pass(600); say("lösch das"); pass(3_000); assertTrue(sent.isEmpty()); assertEquals("Hallo.", auto.text)
    }

    @Test fun fromScratchClearsEverythingAndTheSending() {
        start(); say("Das ist falsch Senden"); say("von vorn"); pass(3_000); assertTrue(sent.isEmpty()); assertEquals("", auto.text); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Von vorne."); assertEquals("", auto.text)
    }

    @Test fun autoOffSwitchesOffAndHandsOverWhatWasNotSent() {
        start(); say("Halber Text"); say("Auto aus"); assertEquals(AutoPhase.OFF, auto.phase); assertEquals(listOf("Halber Text"), offs)
    }

    @Test fun autoOffInsideASentenceIsJustText() { start(); say("mach Auto aus bitte"); assertEquals(AutoPhase.LISTEN, auto.phase) }

    @Test fun helpReadsTheCommandsAndKeepsTheText() {
        start(); say("Mein Text"); say("Hilfe"); assertEquals(AutoPhase.READ, auto.phase); finishReading()
        assertTrue(allSaid().contains("lösch das")); assertTrue(allSaid().contains("Senden")); assertTrue(allSaid().contains("Stopp")); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals("Mein Text", auto.text)
    }

    @Test fun commandsWorkInEnglishToo() {
        start(VoiceLang.EN); say("One period Two period"); say("delete that"); assertEquals("One.", auto.text); say("start over"); assertEquals("", auto.text)
        say("help"); finishReading(); assertTrue(allSaid().contains("delete that")); pass(2_500); say("Start"); say("auto off"); assertEquals(AutoPhase.OFF, auto.phase)
    }

    @Test fun inTheWakeWaitCommandsDoNothingOnlyTheWakeWordCounts() { toWake(); say("Hilfe"); say("Auto aus"); say("lösch das"); assertEquals(AutoPhase.WAKE, auto.phase); assertTrue(offs.isEmpty()) }

    // --- taps and media keys
    @Test fun sendNowSendsWhatIsThereWithoutTheSendWord() { start(); say("Dringend"); auto.sendNow(); assertEquals(listOf("Dringend"), sent); assertEquals(AutoPhase.WAIT_REPLY, auto.phase) }

    @Test fun sendNowWithNothingSaidSendsNothing() { start(); auto.sendNow(); assertTrue(sent.isEmpty()); assertEquals(AutoPhase.LISTEN, auto.phase) }

    @Test fun sendNowOutsideDictationDoesNothing() { toWake(); auto.sendNow(); assertEquals(1, sent.size); assertEquals(AutoPhase.WAKE, auto.phase) }

    @Test fun sendNowWhileWaitingDoesNotSendTheTextThatWasKept() { start(); say("Halb"); auto.halt(); assertEquals("Halb", auto.text); auto.sendNow(); assertTrue(sent.isEmpty()); assertEquals(AutoPhase.WAKE, auto.phase) }

    @Test fun tapWhileReadingStopsAndWaits() { start(); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Eins. Zwei."); auto.tap(); assertFalse(reader.state.active); assertEquals(AutoPhase.WAKE, auto.phase) }

    @Test fun tapInTheWakeWaitIsTheWakeWord() { toWake(); auto.tap(); assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals(Cue.WAKE, cues.last()); assertEquals("start de-DE offline=false", rec.calls.last()) } // dictation, not the offline wait

    @Test fun pointsBetweenDigitsAreNoEndOfASentence() { assertEquals("Version 3.5 ist da.", dropLastSentence("Version 3.5 ist da. Und 4.2 auch")); assertEquals("", dropLastSentence("Nur ein Satz")); assertEquals("Eins!", dropLastSentence("Eins! Zwei?")) }

    @Test fun theMediaKeysReachTheRightPartOfTheMode() {
        start(); say("Eins Punkt Zwei"); auto.press(KeyAction.DELETE); assertEquals("Eins.", auto.text); auto.press(KeyAction.SEND); assertEquals(listOf("Eins."), sent)
        toWake(); auto.press(KeyAction.TAP); assertEquals(AutoPhase.LISTEN, auto.phase); auto.press(KeyAction.HALT); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    @Test fun tapWhileDictatingEndsTheRecordingAndKeepsTheText() { start(); say("Halb"); auto.tap(); assertEquals(AutoPhase.WAKE, auto.phase); assertEquals("Halb", auto.text) }

    @Test fun deleteLastIsTheSameAsTheWordAndNeedsNoWordFromTheMicrophone() { start(); say("Eins Punkt Zwei"); auto.deleteLast(); assertEquals("Eins.", auto.text) }

    // --- the wake recognizer
    @Test fun withAWakeRecognizerTheWaitUsesItAndTheDictationUsesThePhoneRecognizer() {
        build(wake = true); start(); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Antwort."); finishReading(); pass(1_000)
        assertEquals("start de-DE offline=true", wakeRec.calls.last()); assertTrue(rec.calls.none { it.endsWith("offline=true") }); assertEquals("cancel", rec.calls.last())
        say("Start"); assertEquals(AutoPhase.LISTEN, auto.phase); assertEquals("cancel", wakeRec.calls.last()); assertEquals("start de-DE offline=false", rec.calls.last())
    }

    @Test fun theWakeRecognizerIsToldWhichWordsToListenFor() {
        val spot = object : io.harnesscontrol.app.voice.auto.WordSpotter {
            val calls = mutableListOf<String>(); var heard = emptyList<String>()
            override fun setWords(words: List<String>) { heard = words }
            override fun start(lang: VoiceLang, offline: Boolean) { calls += "start" }
            override fun stop() {}
            override fun cancel() { calls += "cancel" }
        }
        auto = AutoMode(rec, reader, guard, host, { t }, wake = { spot })
        auto.start(VoiceLang.DE, AutoWords("Senden", "Hey Taps", "Stopp", "Bestätigen"), false, false); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "A."); finishReading(); pass(1_000)
        assertEquals(listOf("hey taps", "stopp"), spot.heard); assertEquals("start", spot.calls.last())
    }

    @Test fun withVoiceStopAndAWakeRecognizerTheReadingIsListenedToByIt() {
        build(wake = true); start(voiceStop = true); say("Hallo Senden"); pass(1_500); auto.onReply("m1", "Eins. Zwei."); assertEquals("start de-DE offline=true", wakeRec.calls.last()); say("Stopp"); assertEquals(AutoPhase.WAKE, auto.phase)
    }

    // --- dangerous questions
    @Test fun aDangerousYesNeedsAnotherConfirmationBeforeAnythingIsAnswered() {
        toCard(yesNo); assertTrue(allSaid().contains("Datei löschen?")); assertTrue(allSaid().contains("später")); assertEquals(AutoPhase.CARD_ANSWER, auto.phase)
        pass(2_000); say("Ja"); finishReading(); assertEquals(AutoPhase.CARD_CONFIRM, auto.phase)
        pass(2_000); say("Bestätigen"); assertTrue("first confirm only asks again", answers.isEmpty()); assertEquals(AutoPhase.READ, auto.phase); finishReading(); assertTrue(allSaid().contains("Wirklich")); pass(2_000)
        say("Bestätigen"); assertEquals(listOf("c1" to "1"), answers); assertEquals(Cue.CONFIRMED, cues.last())
    }

    @Test fun aDangerousNoNeedsOnlyTheNormalConfirmation() {
        toCard(yesNo); pass(2_000); say("Nein"); finishReading(); pass(2_000); say("Bestätigen"); assertEquals(listOf("c1" to "2"), answers)
    }

    @Test fun aHarmlessYesNeedsOnlyTheNormalConfirmation() {
        toCard(harmless); pass(2_000); say("Ja"); finishReading(); pass(2_000); say("Bestätigen"); assertEquals(listOf("c4" to "1"), answers)
    }

    @Test fun laterLeavesTheQuestionOnTheScreenUnanswered() {
        toCard(yesNo); pass(2_000); say("später"); assertEquals(AutoPhase.WAKE, auto.phase); assertTrue(answers.isEmpty())
    }

    @Test fun laterAlsoWorksWhileConfirming() {
        toCard(yesNo); pass(2_000); say("Ja"); finishReading(); pass(2_000); say("Später"); assertEquals(AutoPhase.WAKE, auto.phase); assertTrue(answers.isEmpty())
    }

    @Test fun aCardThatOnlyShowsTheTerminalIsReadButNeverAnsweredByVoice() {
        toWake(); auto.onCard(screenOnly); finishReading(); assertTrue(allSaid().contains("Bildschirm")); assertEquals(AutoPhase.WAKE, auto.phase)
        pass(2_000); say("Ja"); say("Bestätigen"); assertTrue(answers.isEmpty())
    }

    @Test fun ownAnswerTurnsToDictationAndTheTextGoesBackAsTheAnswer() {
        toCard(choices); pass(2_000); say("eigene Antwort"); assertEquals(AutoPhase.LISTEN, auto.phase)
        say("Mach beides Senden"); pass(1_500); assertEquals(listOf("c2" to "Mach beides"), customAnswers); assertEquals(1, sent.size) // only the first message went out as a message
    }

    @Test fun ownAnswerOnACardThatTakesNoOwnAnswerIsIgnored() { toCard(harmless); pass(2_000); say("eigene Antwort"); assertEquals(AutoPhase.CARD_ANSWER, auto.phase) }
}
