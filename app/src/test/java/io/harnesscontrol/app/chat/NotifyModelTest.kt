package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** (Nachtrag): what a chat notification says, as plain data: text, count, lock screen version, summary. */
class NotifyModelTest {
    private val r = "aB3xK9mQ2vL7nR4tY8wZ5cF1dG6hJ0pS"
    private val key = "sk-ant-api03-" + r + "-" + r.take(12)
    private val words = NotifyWords("Reply", "Choice waiting", "Done", { n, b -> "$n messages from $b" }, { m, c -> "$m messages from $c chats" })
    private fun lines(vararg t: String) = t.mapIndexed { i, x -> NotifyLine(x, 1000L * (i + 1)) }
    private fun model(kind: NoticeKind = NoticeKind.REPLY, count: Int = 1, recent: List<NotifyLine> = lines("Hallo"), options: List<String> = emptyList(), content: Boolean = true) =
        notificationModel("Bot", "Server", kind, count, recent, options, content, words)

    // --- (a) the text, (b) the count
    @Test fun withContentTheLastFiveTextsAreShownOldestFirstWithTheCount() {
        val m = model(count = 7, recent = lines("t1", "t2", "t3", "t4", "t5", "t6", "t7"))
        assertEquals(listOf("t3", "t4", "t5", "t6", "t7"), m.lines.map { it.text })
        assertEquals(listOf(3000L, 4000L, 5000L, 6000L, 7000L), m.lines.map { it.whenMs })
        assertEquals("Bot", m.title); assertEquals(7, m.count); assertEquals("t7", m.headline); assertEquals("Reply · Server", m.subText)
        assertEquals(5, model(recent = lines("1", "2", "3", "4", "5")).lines.size) // exactly five: all of them
        assertEquals(5, model(recent = lines("1", "2", "3", "4", "5", "6")).lines.size)
    }

    @Test fun withoutContentThereIsNoTextOnlyKindAndCount() {
        val m = model(count = 3, recent = lines("geheimer Satz"), content = false)
        assertEquals(emptyList<NotifyLine>(), m.lines)
        assertEquals("Bot", m.title); assertEquals("Reply · 3", m.headline); assertEquals(3, m.count)
        assertFalse(listOf(m.title, m.headline, m.subText, m.publicText).any { "geheimer" in it })
    }

    @Test fun theLockScreenVersionNeverHoldsTheText() {
        val on = model(count = 3, recent = lines("geheimer Satz"))
        assertEquals("3 messages from Bot", on.publicText); assertFalse("geheimer" in on.publicText)
        assertEquals("Choice waiting · Bot", model(NoticeKind.CHOICE, recent = lines("Allow Bash? rm x")).publicText)
        assertEquals("Reply", model(content = false).publicText)
        assertEquals("Done", model(NoticeKind.DONE, content = false).publicText)
    }

    @Test fun aLineIsCutAtTwoHundredCharactersAndMarked() {
        val two = "x".repeat(200)
        assertEquals(two, notifySafeText(two))
        assertEquals(two + "\u2026", notifySafeText(two + "y"))
        assertEquals("x".repeat(199), notifySafeText("x".repeat(199)))
    }

    @Test fun whitespaceIsFlattenedAndBlankLinesLeftOut() {
        val m = model(recent = lines("Zeile eins\n\nZeile   zwei", "  \n ", "drei"))
        assertEquals(listOf("Zeile eins Zeile zwei", "drei"), m.lines.map { it.text })
    }

    @Test fun aSecretIsMaskedAndTheRestStays() {
        assertEquals("Der Schlüssel \u2022\u2022\u2022 ist neu", notifySafeText("Der Schlüssel $key ist neu"))
        assertFalse(key.take(12) in model(recent = lines("Nimm $key bitte")).lines.single().text)
        val straddle = "x".repeat(190) + " " + key // the key starts before the cut and ends after it
        assertFalse(r.take(8) in notifySafeText(straddle))
        val word = r + "a".repeat(100); val head = "x".repeat(167) + " " // the whole text is fine, but the cut keeps only the key-like start of the word
        assertTrue(SecretGuard.find(head + word).isEmpty() && SecretGuard.find((head + word).take(NOTIFY_LINE_MAX)).isNotEmpty())
        assertFalse(r.take(8) in notifySafeText(head + word))
    }

    // --- cards: the question and, for a choice, the options
    @Test fun aChoiceShowsTheQuestionAndItsOptionsButAReplyDoesNot() {
        val m = model(NoticeKind.CHOICE, recent = lines("Welche Variante?"), options = listOf("Schnell", "Sicher"))
        assertEquals("Welche Variante?\nSchnell / Sicher", m.lines.single().text)
        assertEquals("Welche Variante?", model(NoticeKind.REPLY, recent = lines("Welche Variante?"), options = listOf("Schnell", "Sicher")).lines.single().text)
        assertEquals("Welche Variante?", model(NoticeKind.CHOICE, recent = lines("Welche Variante?")).lines.single().text)
        assertEquals(emptyList<NotifyLine>(), model(NoticeKind.CHOICE, recent = lines("Welche Variante?"), options = listOf("a"), content = false).lines)
    }

    @Test fun theQuestionIsCutAtTwoHundredAndTheOptionsLineApartFromIt() {
        val m = model(NoticeKind.CHOICE, recent = lines("q".repeat(201)), options = listOf("o".repeat(201)))
        assertEquals("q".repeat(200) + "\u2026" + "\n" + "o".repeat(200) + "\u2026", m.lines.single().text)
    }

    @Test fun theQuestionOfACardIsItsTitleAndItsContext() {
        val c = Card("a", "work", "permission", "Allow Bash?", listOf("{\"command\":\"ls\"}"), emptyList(), false, false, false)
        assertEquals("Allow Bash? {\"command\":\"ls\"}", questionText(c))
        assertEquals("Allow Bash?", questionText(Card("a", "work", "permission", "Allow Bash?", emptyList(), emptyList(), false, false, false)))
    }

    @Test fun theCountGrowsByOneFromWhatTheNotificationHeld() {
        assertEquals(1, nextCount(null)); assertEquals(1, nextCount(0)); assertEquals(2, nextCount(1)); assertEquals(5, nextCount(4))
    }

    @Test fun theRecentTextsAreTheLastAssistantBubblesOnly() {
        val items: List<Item> = listOf(
            TextItem("1", 1.0, Sender.ASSISTANT, "a1"), TextItem("2", 2.0, Sender.USER, "u"), TextItem("3", 3.5, Sender.ASSISTANT, "a2"),
            CardItem("c", 4.0, Card("c", "work", "permission", "Allow?", emptyList(), emptyList(), false, false, false)), TextItem("5", 5.0, Sender.ASSISTANT, "a3"),
        )
        assertEquals(listOf("a2", "a3"), recentTexts(items, 2).map { it.text })
        assertEquals(listOf(3500L, 5000L), recentTexts(items, 2).map { it.whenMs })
        assertEquals(listOf("a3"), recentTexts(items, 1).map { it.text })
        assertEquals(3, recentTexts(items, 99).size)
        assertEquals(5, recentTexts((1..9).map { TextItem("$it", it.toDouble(), Sender.ASSISTANT, "t$it") }, 99).size)
    }

    // --- (2) the summary over all chats
    @Test fun theSummaryCountsMessagesAndChatsAndNamesEachChat() {
        val active = listOf(Posted(1, "s|a", "Alpha", 2), Posted(2, "s|a", "Alpha", 1), Posted(3, "s|b", "Beta", 3))
        val s = summaryModel(active, null, emptyList(), words)
        assertEquals(6, s.messages); assertEquals(2, s.chats)
        assertEquals(listOf("Alpha (3)", "Beta (3)"), s.lines); assertEquals("6 messages from 2 chats", s.text)
    }

    @Test fun aNewNotificationReplacesItsOwnListedOneAndADismissedOneIsLeftOut() {
        val active = listOf(Posted(1, "s|a", "Alpha", 2), Posted(3, "s|b", "Beta", 3))
        val s = summaryModel(active, Posted(1, "s|a", "Alpha", 4), emptyList(), words)
        assertEquals(7, s.messages) // not 2 + 4 + 3
        val g = summaryModel(active, null, listOf(3), words)
        assertEquals(2, g.messages); assertEquals(1, g.chats)
        assertEquals(3, summaryModel(emptyList(), Posted(9, "s|c", "Gamma", 3), emptyList(), words).messages)
    }
}
