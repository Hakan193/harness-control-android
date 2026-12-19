package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

class ChatViewTest {
    private val utc = ZoneOffset.UTC
    private fun txt(id: String, ts: Double, from: Sender = Sender.ASSISTANT, text: String = id) = TextItem(id, ts, from, text)
    private fun at(day: Int, hour: Int, min: Int = 0) = LocalDate.of(2026, 12, day).atTime(hour, min).toEpochSecond(utc).toDouble()
    private fun card(kind: String) = Card("c", "s", kind, "t", emptyList(), listOf(CardOption("1", "x")), false, false, false)

    // --- quotes
    @Test fun aReplyBecomesAQuoteLineThenTheAnswer() = assertEquals("> Das war die Frage\n\nMeine Antwort", withReply("Das war die Frage", "Meine Antwort"))
    @Test fun onlyTheFirstLineIsQuotedAndLongOnesAreCut() {
        assertEquals("> erste\n\nx", withReply("erste\nzweite\ndritte", "x")); assertEquals("> " + "a".repeat(120) + "…\n\nx", withReply("a".repeat(500), "x")); assertEquals("x", withReply("  \n ", "x"))
        assertEquals("> schon zitiert\n\nx", withReply("> schon zitiert", "x")); assertEquals("> " + "b".repeat(120) + "\n\nx", withReply("b".repeat(120), "x")); assertEquals("> " + "c".repeat(120) + "…\n\nx", withReply("c".repeat(130), "x"))
    }
    @Test fun aQuoteIsSplitOffAgain() {
        assertEquals("Zitat" to "Antwort", splitQuote("> Zitat\n\nAntwort")); assertEquals("a\nb" to "x\ny", splitQuote("> a\n> b\nx\ny")); assertNull(splitQuote("kein Zitat\n> mitten").first); assertNull(splitQuote(">5 ist groesser").first); assertNull(splitQuote(">>doppelt").first); assertEquals("nur Zitat" to "", splitQuote("> nur Zitat"))
        assertEquals("ohne > Zeichen im Text" , splitQuote("ohne > Zeichen im Text").second); val (q, b) = splitQuote(withReply("Frage?", "Antwort")); assertEquals("Frage?", q); assertEquals("Antwort", b)
    }

    // --- days and times
    @Test fun aSeparatorStartsEveryDayOnce() {
        val items = listOf(txt("a", at(10, 9)), txt("b", at(10, 23, 59)), txt("c", at(11, 0, 1)), txt("d", at(11, 8)), txt("e", at(13, 8)))
        assertEquals(listOf("a", "c", "e"), daySeparators(items, utc).toList())
    }
    @Test fun itemsWithoutATimeNeverStartADayAndDoNotBreakTheOthers() {
        val items = listOf(txt("a", 0.0), txt("b", at(10, 9)), txt("c", 0.0), txt("d", at(10, 10)), txt("e", at(11, 9)))
        assertEquals(listOf("b", "e"), daySeparators(items, utc).toList()); assertTrue(daySeparators(emptyList(), utc).isEmpty())
    }
    @Test fun theDayDependsOnTheTimeZone() {
        val items = listOf(txt("a", at(10, 23)), txt("b", at(11, 1)))
        assertEquals(listOf("a", "b"), daySeparators(items, utc).toList()); assertEquals(listOf("a"), daySeparators(items, ZoneId.of("Asia/Tokyo")).toList()) // both are on the 11th and 12th there? 23:00+9 = next day 08:00 and 10:00: one day
    }
    @Test fun dayNames() { val t = LocalDate.of(2026, 12, 13); assertEquals(DayName.TODAY, dayName(t, t)); assertEquals(DayName.YESTERDAY, dayName(t.minusDays(1), t)); assertEquals(DayName.DATE, dayName(t.minusDays(2), t)); assertEquals(DayName.DATE, dayName(t.plusDays(1), t)) }
    @Test fun theTimeIsShownInTheZone() { assertEquals(clockText(at(10, 9, 5), utc), clockText(at(10, 9, 5), ZoneId.of("UTC"))); assertTrue(clockText(at(10, 9, 5), utc).contains("9")); assertFalse(hasTime(0.0)); assertTrue(hasTime(1.0)) }

    // --- ticks
    @Test fun oneTickUntilTheAssistantHasAnswered() {
        val items = listOf(txt("m1", 1.0, Sender.USER), txt("a1", 2.0), txt("m2", 3.0, Sender.USER))
        assertEquals(2, ticks(items, 0)); assertEquals(1, ticks(items, 2))
    }
    @Test fun anotherUsersMessageIsNoAnswer() = assertEquals(1, ticks(listOf(txt("m1", 1.0, Sender.USER), txt("m2", 2.0, Sender.USER)), 0))
    @Test fun aCardIsNoAnswerEither() = assertEquals(1, ticks(listOf(txt("m1", 1.0, Sender.USER), CardItem("c", 2.0, card("ask"))), 0))

    // --- unread
    @Test fun onlyNewMessagesOfTheAssistantCount() {
        val items = listOf(txt("a", 10.0), txt("b", 20.0), txt("c", 20.0, Sender.USER), txt("d", 30.0), txt("e", 0.0))
        assertEquals(2, unreadCount(items, 15.0)); assertEquals(0, unreadCount(items, 30.0)); assertEquals(3, unreadCount(items, 0.0)); assertEquals(0, unreadCount(emptyList(), 0.0))
    }

    // --- order, pins, search
    @Test fun pinnedChatsComeFirstThenNewestFirst() {
        val rows = listOf(ChatRow("a", 10.0), ChatRow("b", 30.0), ChatRow("c", 20.0), ChatRow("d", 5.0))
        assertEquals(listOf("b", "c", "a", "d"), orderChats(rows, emptySet()).map { it.key }); assertEquals(listOf("a", "d", "b", "c"), orderChats(rows, setOf("d", "a")).map { it.key })
        assertEquals(listOf("a", "b"), orderChats(listOf(ChatRow("a", 1.0), ChatRow("b", 1.0)), emptySet()).map { it.key }) // ties keep their order
    }
    @Test fun searchLooksAtNameAndLastMessageWithAllWords() {
        assertTrue(matchesSearch("", "Alpha", null)); assertTrue(matchesSearch("alp", "Alpha-Assistent", null)); assertTrue(matchesSearch("tests laufen", "Beta", "Alle Tests laufen")); assertFalse(matchesSearch("tests gamma", "Beta", "Alle Tests laufen"))
        assertTrue(matchesSearch("  ALPHA ", "alpha", null)); assertFalse(matchesSearch("x", "alpha", null))
    }

    // --- bot picture, display-only cards
    @Test fun harnessSymbols() { assertEquals(HarnessMark.CLAUDE, harnessSymbol("claude")); assertEquals(HarnessMark.CLAUDE, harnessSymbol(" Claude ")); assertEquals(HarnessMark.CODEX, harnessSymbol("codex")); assertEquals(HarnessMark.GEMINI, harnessSymbol("gemini")); assertEquals(HarnessMark.AIDER, harnessSymbol("aider")); assertNull(harnessSymbol("sh")); assertNull(harnessSymbol("")) }
    @Test fun onlyCardsThatAreNotActionableOnlyShow() {
        for (k in listOf("limit", "model", "login", "ask", "permission", "")) assertTrue(k, displayOnly(Card("c", "s", k, "t", emptyList(), listOf(CardOption("1", "x")), false, false, true, actionable = false)))
        for (k in listOf("limit", "model", "login", "ask", "permission", "plan", "")) assertFalse(k, displayOnly(card(k))) // what the service lets us answer is answered, whatever its kind
    }
    @Test fun aRefusedSendIsToldByItsReason() { assertEquals(SendNote.BUSY, sendNote("refused:busy")); assertEquals(SendNote.HOOKS, sendNote("refused:no_hook_state")); for (r in listOf("network", "refused:no_route", "nofiles", "file:x")) assertEquals(r, SendNote.OTHER, sendNote(r)) }
    @Test fun approvalsAreShownForClaudeOnlyAndOnlyOnceTheyRunOnThePhone() {
        fun i(tool: String, a: String?) = Instance("s", tool, RunState.IDLE, true, true, approvals = a)
        assertEquals("relay", approvalsOf(i("claude", "relay"))); assertNull(approvalsOf(i("claude", "terminal"))) /* "terminal" also means "no request yet", so nothing is claimed */; assertNull(approvalsOf(i("claude", null)))
        assertNull(approvalsOf(i("aider", "terminal"))); assertNull(approvalsOf(i("codex", "relay"))); assertNull(approvalsOf(null))
    }

    @Test fun refusalsOfAFileAreToldByTheirCode() {
        assertEquals(FileRefusal.NO_CHANNEL, fileRefusal("refused:no_channel")); assertEquals(FileRefusal.TOO_LARGE, fileRefusal("refused:too_large")); assertEquals(FileRefusal.QUOTA, fileRefusal("refused:quota"))
        assertEquals(FileRefusal.UNSAFE, fileRefusal("refused:files_unsafe")); assertEquals(FileRefusal.SESSION_GONE, fileRefusal("refused:unknown_session")); assertEquals(FileRefusal.OTHER, fileRefusal("refused:bad_field")); assertEquals(FileRefusal.EMPTY, fileRefusal("refused:empty")); assertEquals(FileRefusal.FILE, fileRefusal("refused:file_refused")); assertEquals(FileRefusal.WORKDIR, fileRefusal("refused:workdir_refused"))
        for (r in listOf("network", "nofiles", "file:read", "error:X")) assertNull(r, fileRefusal(r))
    }

    @Test fun theBannerForServersWithoutAChatConnectsOnlyWhenThereIsOne() { assertTrue(awayTapConnects(1)); assertFalse(awayTapConnects(0)); assertFalse(awayTapConnects(2)) }

    @Test fun aRefusedFileIsToldByItsReasonAndFallsBackToItsCode() {
        val want = mapOf("secret_name" to RefusedWhy.SECRET, "secret_content" to RefusedWhy.SECRET, "outside_workdir" to RefusedWhy.OUTSIDE, "service_state" to RefusedWhy.SERVICE, "not_found" to RefusedWhy.MISSING,
            "not_absolute" to RefusedWhy.NOT_ABSOLUTE, "not_regular" to RefusedWhy.NOT_REGULAR, "hardlink" to RefusedWhy.HARDLINK, "empty" to RefusedWhy.EMPTY, "too_large" to RefusedWhy.TOO_LARGE,
            "changed" to RefusedWhy.CHANGED, "grew" to RefusedWhy.CHANGED, "scan_timeout" to RefusedWhy.SCAN_TIMEOUT, "unreadable" to RefusedWhy.UNREADABLE, "workdir_secret_folder" to RefusedWhy.WORKDIR_SECRET,
            "workdir_service_folder" to RefusedWhy.WORKDIR_SERVICE, "quota" to RefusedWhy.QUOTA)
        for ((r, w) in want) assertEquals(r, w, refusedWhy("file_refused", r))
        assertEquals(RefusedWhy.FILE, refusedWhy("file_refused", "")); assertEquals(RefusedWhy.WORKDIR, refusedWhy("workdir_refused", "neu")); assertEquals(RefusedWhy.QUOTA, refusedWhy("quota", ""))
    }

    @Test fun aTextToAnEndedSessionIsAQuietHintWithTheRestartInTheBanner() { assertEquals(SendNote.ENDED, sendNote("refused:session_ended")) }
}
