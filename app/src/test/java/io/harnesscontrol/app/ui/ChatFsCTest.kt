package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardItem
import io.harnesscontrol.app.chat.NoteItem
import io.harnesscontrol.app.chat.Resolution
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Feinschliff block C (chat screen): the pure rules behind points 4, 5, 6, 7, 8, 18, 22, 23, 25, 26, 27, 28, 29. */
class ChatFsCTest {
    private fun txt(id: String, from: Sender = Sender.ASSISTANT, text: String = id, att: Attachment? = null) = TextItem(id, 1.0, from, text, att)
    private fun card(id: String, title: String = "Bash ls?", actionable: Boolean = true) = Card(id, "s", "permission", title, emptyList(), emptyList(), false, false, false, actionable)

    // --- 4: the list is not pulled down while reading the history; a counter counts what came below
    @Test fun firstLoadGoesToTheEnd() { val f = ChatFollow(); assertFalse(f.onLayout(0, true).scrollToEnd); assertTrue(f.onLayout(5, false).scrollToEnd) }

    @Test fun atTheEndANewEntryFollows() {
        val f = ChatFollow(); f.onLayout(5, false); f.onLayout(5, true)
        val s = f.onLayout(6, false) // the new entry pushes the end away: measured after, so it says nothing
        assertTrue(s.scrollToEnd); assertEquals(0, s.below)
        assertEquals(0, f.onLayout(6, true).below)
    }

    @Test fun inTheHistoryANewEntryStaysBelowAndIsCounted() {
        val f = ChatFollow(); f.onLayout(10, false); f.onLayout(10, true); f.onLayout(10, false) // the reader scrolled up
        val a = f.onLayout(11, false)
        assertFalse("the reader is not pulled down", a.scrollToEnd); assertEquals(1, a.below); assertFalse(a.atEnd)
        assertEquals(1, f.onLayout(11, false).below) // layouts without news keep the count
        assertEquals(3, f.onLayout(13, false).below)
    }

    @Test fun anEntryOfMineAlwaysGoesToTheEnd() {
        val f = ChatFollow(); f.onLayout(10, true); f.onLayout(10, false)
        f.sentByMe()
        assertTrue(f.onLayout(11, false).scrollToEnd)
        f.onLayout(11, true); f.onLayout(11, false) // up again
        assertFalse("the sign was used up", f.onLayout(12, false).scrollToEnd)
    }

    @Test fun backAtTheEndClearsTheCounter() {
        val f = ChatFollow(); f.onLayout(10, true); f.onLayout(10, false); f.onLayout(12, false)
        val s = f.onLayout(12, true)
        assertEquals(0, s.below); assertTrue(s.atEnd)
        assertTrue("and the next one follows again", f.onLayout(13, false).scrollToEnd)
    }

    @Test fun theCounterOnlyCountsWhatCameAfterLeavingTheEnd() {
        val f = ChatFollow(); f.onLayout(10, true); f.onLayout(10, false); f.onLayout(11, false)
        f.onLayout(11, true); f.onLayout(11, false) // back to the end and up again: 11 are seen
        assertEquals(1, f.onLayout(12, false).below)
    }

    @Test fun clearedHistoryDoesNotLeaveANegativeCount() { val f = ChatFollow(); f.onLayout(10, true); f.onLayout(10, false); f.onLayout(12, false); assertEquals(0, f.onLayout(0, true).below) }

    // --- 5: the draft is kept per chat, but never a secret
    private class Mem : DraftKv { val m = HashMap<String, String>(); override fun get(key: String) = m[key]; override fun put(key: String, value: String?) { if (value == null) m.remove(key) else m[key] = value } }

    @Test fun aDraftComesBack() { val s = DraftStore(Mem()); s.save("a|b", "halb geschrieben"); assertEquals("halb geschrieben", s.load("a|b")); assertEquals("", s.load("a|c")) }
    @Test fun anEmptiedFieldRemovesTheDraft() { val kv = Mem(); val s = DraftStore(kv); s.save("k", "x"); s.save("k", "  "); assertEquals("", s.load("k")); assertTrue(kv.m.isEmpty()) }
    @Test fun aSecretIsNeverKept() {
        val kv = Mem(); val s = DraftStore(kv)
        s.save("k", "vorher ok"); s.save("k", "AKIA" + "IOSFODNN7EXAMPLE")
        assertEquals("the old draft goes too, nothing of the secret stays", "", s.load("k")); assertTrue(kv.m.isEmpty())
        assertNull(draftToKeep("token AKIA" + "IOSFODNN7EXAMPLE"))
        assertEquals("ls -la", draftToKeep("ls -la"))
    }

    // --- 5 and 18: what the row of the list shows
    @Test fun theRowShowsWaitingBeforeDraftBeforeTypingBeforeTheLastMessage() {
        assertEquals(LineKind.WAITING, listLine("Bash ls?", "entwurf", true, "last").kind)
        assertEquals(LineKind.DRAFT, listLine(null, "entwurf", true, "last").kind)
        assertEquals(LineKind.WORKING, listLine(null, null, true, "last").kind)
        assertEquals(LineKind.LAST, listLine(null, null, false, "last").kind)
        assertEquals(LineKind.NONE, listLine(null, null, false, null).kind)
        assertEquals("a blank draft is no draft", LineKind.LAST, listLine(null, "  \n", false, "last").kind)
    }
    @Test fun theDraftIsOneShortLine() { assertEquals("a b", listLine(null, "a\nb", false, null).text); assertEquals(120, listLine(null, "x".repeat(300), false, null).text.length) }
    @Test fun onlyOpenCardsThatCanBeAnsweredWait() {
        val items = listOf(CardItem("1", 1.0, card("1")), CardItem("2", 2.0, card("2"), Resolution("me", listOf("allow"), null)), CardItem("3", 3.0, card("3", actionable = false)), txt("t"), CardItem("4", 4.0, card("4", "Edit x?")))
        assertEquals(listOf("1", "4"), waitingCards(items).map { it.id })
        assertEquals("Bash ls?", waitingTitle(waitingCards(items))); assertNull(waitingTitle(emptyList()))
        assertEquals("one line", "a b", waitingTitle(listOf(card("x", "a\nb"))))
    }
    @Test fun theCounterCountsTheOpenCardsToo() { assertEquals(3, badgeCount(1, 2)); assertEquals(0, badgeCount(0, 0)) }

    // --- 6: search in the chat
    @Test fun searchIgnoresCaseAndAccents() {
        assertEquals("apfel cafe ecole", foldText("Äpfel CAFÉ École"))
        assertEquals(listOf(4..7), matchRanges("Das Café ist da", "CAFE"))
        assertEquals(listOf(0..1, 2..3), matchRanges("aaaa", "aa"))
        assertEquals(listOf(6..11), matchRanges("Datei README.md", " readme "))
    }
    @Test fun foldingKeepsEveryPositionOfTheText() { val t = "Größe Ärger Café ÉCOLE İstanbul"; assertEquals(t.length, foldText(t).length) }
    @Test fun anEmptySearchFindsNothing() { assertTrue(matchRanges("abc", "").isEmpty()); assertTrue(matchRanges("abc", "   ").isEmpty()); assertTrue(searchHits(listOf(txt("a")), "").isEmpty()) }
    @Test fun hitsRunThroughTheMessagesInOrder() {
        val items = listOf(txt("1", text = "foo bar foo"), NoteItem("n", 1.0, "file_refused"), CardItem("c", 1.0, card("c", "foo?")), txt("2", Sender.USER, "nothing"), txt("3", text = "Foo"), txt("4", text = "x", att = Attachment("foo.png", "/p", 1, Way.DOWN, "f", "image/png")))
        assertEquals(listOf("1" to 0..2, "1" to 8..10, "3" to 0..2), searchHits(items, "foo").map { it.itemId to it.range })
    }
    @Test fun hitsMoveWithTheQuoteThatIsCutOff() {
        assertEquals(listOf(0..2, 5..6), shiftRanges(listOf(10..12, 15..16, 2..4), 10, 7))
        assertEquals("cut at the end", listOf(5..6), shiftRanges(listOf(15..30), 10, 7))
        assertEquals("a hit that starts in the quote keeps its part", listOf(0..1), shiftRanges(listOf(8..11), 10, 7))
    }
    @Test fun steppingWrapsAround() {
        assertEquals(-1, stepHit(-1, 0, true))
        assertEquals("the first press goes to the newest", 4, stepHit(-1, 5, true)); assertEquals(0, stepHit(-1, 5, false))
        assertEquals(3, stepHit(4, 5, true)); assertEquals(4, stepHit(0, 5, true)); assertEquals(0, stepHit(4, 5, false)); assertEquals(2, stepHit(1, 5, false))
    }

    // --- 7, 26: the long press menu and the arrow of the swipe
    @Test fun theMenuOffersWhatFitsTheMessage() {
        assertEquals(listOf(MsgAction.COPY, MsgAction.REPLY, MsgAction.FORWARD, MsgAction.READ_FROM, MsgAction.MARK), msgActions("Hallo", false, true))
        assertEquals("no reply without the right to write", listOf(MsgAction.COPY, MsgAction.FORWARD, MsgAction.READ_FROM, MsgAction.MARK), msgActions("Hallo", false, false))
        assertEquals("a picture or file can only be forwarded", listOf(MsgAction.FORWARD), msgActions("bild.png", true, true))
        assertTrue(msgActions("  ", false, true).isEmpty())
    }
    @Test fun theSwipeArrowArmsAboveTheThresholdOnly() { assertFalse(replyArmed(120f)); assertTrue(replyArmed(120.5f)); assertFalse(replyArmed(0f)) }
    @Test fun theFeedbackComesOnceWhenTheThresholdIsCrossed() {
        assertTrue(crossedReply(100f, 130f)); assertFalse("already over", crossedReply(130f, 150f)); assertFalse("going back", crossedReply(130f, 100f)); assertTrue(crossedReply(120f, 121f)); assertFalse(crossedReply(0f, 120f))
    }

    // --- 22: Back closes the topmost thing first
    @Test fun backClosesOneLayerAtATimeAndLeavesLast() {
        assertEquals(BackStep.LEAVE, backStep(BackState()))
        assertEquals(BackStep.CLOSE_VIEWER, backStep(BackState(viewer = true, attachMenu = true, search = true, selecting = true, replying = true)))
        assertEquals(BackStep.CLOSE_ATTACH, backStep(BackState(attachMenu = true, search = true, selecting = true, replying = true)))
        assertEquals(BackStep.CLOSE_SEARCH, backStep(BackState(search = true, selecting = true, replying = true)))
        assertEquals(BackStep.END_SELECTION, backStep(BackState(selecting = true, replying = true)))
        assertEquals(BackStep.DROP_REPLY, backStep(BackState(replying = true)))
    }
    @Test fun theTerminalOfTheServerListGoesBackToTheList() { assertEquals(TerminalBack.TO_LIST, terminalBack(false)); assertEquals(TerminalBack.TO_CHAT, terminalBack(true)) }

    // --- 25: hardware keyboard
    private fun key(down: Boolean = true, enter: Boolean = true, shift: Boolean = false, ctrl: Boolean = false, hw: Boolean = true) = keyAction(KeyInfo(down, enter, shift, ctrl, hw))
    @Test fun enterSendsAndShiftEnterIsANewLine() {
        assertEquals(KeyAct.SEND, key()); assertEquals(KeyAct.SEND, key(ctrl = true)); assertEquals(KeyAct.PASS, key(shift = true)); assertEquals(KeyAct.PASS, key(shift = true, ctrl = true))
    }
    @Test fun onlyAHardwareEnterThatIsPressedCounts() { assertEquals(KeyAct.PASS, key(hw = false)); assertEquals(KeyAct.PASS, key(down = false)); assertEquals(KeyAct.PASS, key(enter = false)) }

    // --- 28 / 29
    @Test fun noMessagesIsOnlyShownWhenTheConnectionStandsAndTheListIsReallyEmpty() {
        assertEquals(EmptyView.EMPTY, emptyView(true, online = true, synced = true, connecting = false))
        assertEquals(EmptyView.LOADING, emptyView(true, online = true, synced = false, connecting = false))
        assertEquals(EmptyView.LOADING, emptyView(true, online = false, synced = false, connecting = true))
        assertEquals("the banner says it", EmptyView.NONE, emptyView(true, online = false, synced = false, connecting = false))
        assertEquals(EmptyView.NONE, emptyView(false, online = false, synced = false, connecting = true))
    }
    @Test fun bubblesFollowTheWindowWidth() {
        assertEquals(320, bubbleMaxWidth(360)); assertEquals(320, bubbleMaxWidth(400)); assertEquals(328, bubbleMaxWidth(411)); assertEquals(560, bubbleMaxWidth(700)); assertEquals(560, bubbleMaxWidth(1280)); assertEquals(320, bubbleMaxWidth(200))
    }

    // --- 27: screen reader
    @Test fun aBubbleIsOneSentenceWithWhoWhenWhat() {
        assertEquals("Anna, 14:05. Hallo", bubbleDescription("Anna", "14:05", "Hallo", null)); assertEquals("Anna. Hallo", bubbleDescription("Anna", null, "Hallo", null)); assertEquals("Anna, 14:05. bild.png", bubbleDescription("Anna", "14:05", "ignored", "bild.png"))
    }
    @Test fun aNewAnswerIsAnnouncedOnce() {
        val a = txt("a", text = "Fertig"); val me = txt("m", Sender.USER, "Danke")
        assertEquals("Bot. Fertig", announcement(listOf(a), "x", "Bot")); assertNull("already announced", announcement(listOf(a), "a", "Bot")); assertNull("my own message", announcement(listOf(a, me), "a", "Bot")); assertNull(announcement(emptyList(), null, "Bot"))
        assertNull(announcement(listOf(NoteItem("n", 1.0, "quota")), null, "Bot"))
    }

    // --- 8: picture viewer (the zoom maths is the library's since 0.9.2, see ImageViewerLogicTest)
    @Test fun theViewerPagesThroughThePicturesOfTheChat() {
        fun img(id: String, fid: String? = "f$id", mime: String = "image/png") = txt(id, att = Attachment("$id.png", "/p", 1, Way.DOWN, fid, mime))
        val items = listOf(img("1"), txt("t"), img("2", mime = "application/pdf"), img("3", fid = null), img("4"))
        assertEquals(listOf("f1", "f4"), imagesOf(items).map { it.fileId })
    }

    // --- 7 (card): a card is text like any message: question, options, the answer; secrets are masked
    private fun choice(vararg labels: String) = Card("q", "s", "choice", "Welche Variante?", emptyList(), labels.mapIndexed { i, l -> io.harnesscontrol.app.chat.CardOption("o$i", l) }, false, false, false)
    @Test fun anOpenChoiceCardIsQuestionAndLetteredOptions() {
        val t = cardShareText(choice("Klein", "Mittel", "Gross"), null)
        assertEquals("Welche Variante?\nA) Klein\nB) Mittel\nC) Gross", t)
    }
    @Test fun anAnsweredCardAlsoSaysWhatWasChosen() {
        val t = cardShareText(choice("Klein", "Mittel"), Resolution("app", listOf("o1"), null))
        assertEquals("Welche Variante?\nA) Klein\nB) Mittel\nAntwort: B) Mittel", t)
        assertTrue(cardShareText(choice("Klein", "Mittel"), Resolution("app", emptyList(), "ganz anders")).endsWith("Antwort: ganz anders"))
        assertEquals("Frage?\nA) a\nB) b\nC) c\nAntwort: A) a, C) c", cardShareText(Card("q", "s", "choice", "Frage?", emptyList(), listOf("a", "b", "c").mapIndexed { i, l -> io.harnesscontrol.app.chat.CardOption("o$i", l) }, true, false, false), Resolution("app", listOf("o0", "o2"), null)))
    }
    @Test fun anApprovalCardNamesToolCommandAndTheOutcome() {
        val c = Card("p", "s", "permission", "Allow Bash?", listOf("{\"command\":\"ls -la\"}"), listOf(io.harnesscontrol.app.chat.CardOption("allow", "Yes", io.harnesscontrol.app.chat.OptionRole.ALLOW), io.harnesscontrol.app.chat.CardOption("deny", "No", io.harnesscontrol.app.chat.OptionRole.DENY)), false, false, false)
        val open = cardShareText(c, null); assertTrue(open, open.startsWith("Allow Bash?") && open.contains("ls -la")); assertFalse(open.contains("Antwort"))
        assertTrue(cardShareText(c, Resolution("app", listOf("allow"), null)).endsWith("Antwort: erlaubt")); assertTrue(cardShareText(c, Resolution("app", listOf("deny"), null), denied = "denied", answer = "Answer").endsWith("Answer: denied"))
    }
    @Test fun aSecretInACardIsMaskedBeforeItIsShared() {
        val key = "AKIA" + "IOSFODNN7EXAMPLE"
        val t = cardShareText(choice("Nimm $key", "Nein"), Resolution("app", listOf("o0"), null))
        assertFalse(t, t.contains(key)); assertTrue(t, t.contains("Nein"))
    }
}
