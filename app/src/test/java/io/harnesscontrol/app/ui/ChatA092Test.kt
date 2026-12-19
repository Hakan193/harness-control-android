package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.Way
import io.harnesscontrol.app.chat.splitQuote
import io.harnesscontrol.app.chat.withReply
import io.harnesscontrol.app.core.FunktionSchalterA
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** (Harness Control 0.9.2): the chat view. Every limit is tested on both sides, so that putting it back to another value turns a test red. */
class ChatA092Test {
    private fun t(id: String, text: String, ts: Double = 100.0, sender: Sender = Sender.ASSISTANT) = TextItem(id, ts, sender, text)

    // --- F2: the reversed list
    @Test fun theListIsAtTheEndOnlyOnTheNewestEntryWithinTheRoundingGap() {
        assertTrue(ChatReverse.atEnd(0, 0, 0)); assertTrue(ChatReverse.atEnd(0, 5, 500)) // nothing to show: the end
        assertTrue(ChatReverse.atEnd(10, 0, 0)); assertTrue(ChatReverse.atEnd(10, 0, 2))
        assertFalse(ChatReverse.atEnd(10, 0, 3))
        assertFalse(ChatReverse.atEnd(10, 1, 0)) // the newest is below the screen
        assertFalse(ChatReverse.atEnd(10, 4, 0))
    }

    @Test fun flipMapsTheChatToTheReversedListAndBack() {
        assertEquals(4, ChatReverse.flip(0, 5)); assertEquals(0, ChatReverse.flip(4, 5))
        for (i in 0 until 7) assertEquals(i, ChatReverse.flip(ChatReverse.flip(i, 7), 7))
    }

    @Test fun aNewEntryWhileAtTheEndTakesTheReversedListToItsEndAndAReaderOfTheHistoryIsLeftAlone() {
        val f = ChatFollow()
        f.onLayout(5, true)
        // the new entry is added at the bottom (index 0), the list keeps the entry it showed: now it stands on index 1
        val step = f.onLayout(6, ChatReverse.atEnd(6, 1, 0))
        assertTrue(step.scrollToEnd)
        f.onLayout(6, ChatReverse.atEnd(6, 0, 0))
        val reader = ChatFollow(); reader.onLayout(5, true); reader.onLayout(5, ChatReverse.atEnd(5, 3, 40)) // scrolled up into the history
        val s = reader.onLayout(6, ChatReverse.atEnd(6, 4, 40))
        assertFalse(s.scrollToEnd); assertEquals(1, s.below)
    }

    // --- F5: the slide-in
    @Test fun animationsNeedTheSwitchAndThePhonesAnimationsOn() {
        assertTrue(ChatMotion.animated(true, 1f)); assertTrue(ChatMotion.animated(true, 0.5f))
        assertFalse(ChatMotion.animated(true, 0f)); assertFalse(ChatMotion.animated(false, 1f))
    }

    @Test fun onlyAnEntryThatIsNewToAFilledChatSlidesIn() {
        assertFalse(ChatMotion.isArrival(emptySet(), "a")) // the first fill (history arriving) does not move
        assertTrue(ChatMotion.isArrival(setOf("a", "b"), "c"))
        assertFalse(ChatMotion.isArrival(setOf("a", "b"), "b"))
    }

    // --- W5: quote, pin, day
    @Test fun aTapOnAQuoteFindsTheNewestEarlierMessageWithThatFirstLine() {
        val items = listOf(t("1", "Hallo Welt\nmehr"), t("2", "etwas"), t("3", "Hallo Welt\nanders"), t("4", withReply("Hallo Welt\nmehr", "Antwort"), sender = Sender.USER))
        val quote = splitQuote(items[3].text).first!!
        assertEquals(2, ChatMessages.quoteTarget(items, 3, quote)) // the newest one before the reply
        assertEquals(0, ChatMessages.quoteTarget(items, 2, quote))
        assertNull(ChatMessages.quoteTarget(items, 0, quote)) // nothing before the first one
        assertNull(ChatMessages.quoteTarget(items, 3, "gibt es nicht"))
        assertNull(ChatMessages.quoteTarget(items, 3, "  "))
    }

    @Test fun aQuoteThatWasCutAtTheLimitStillFindsItsMessage() {
        val long = "x".repeat(300)
        val items = listOf(t("1", long), t("2", withReply(long, "ja"), sender = Sender.USER))
        val quote = splitQuote(items[1].text).first!!
        assertTrue(quote.endsWith("…")); assertEquals(0, ChatMessages.quoteTarget(items, 1, quote))
        assertNull(ChatMessages.quoteTarget(listOf(t("1", "y".repeat(300)), items[1]), 1, quote))
    }

    @Test fun aPictureIsNotWhatAQuoteMeans() {
        val pic = TextItem("f:1", 1.0, Sender.USER, "Hallo", Attachment("Hallo", "", 3, Way.UP, "00000000000000a1", "image/png"))
        assertNull(ChatMessages.quoteTarget(listOf(pic, t("2", "> Hallo\n\nx")), 1, "Hallo"))
    }

    @Test fun pinningTogglesAndAClearedHistoryLeavesNothingToShow() {
        assertEquals("a", ChatMessages.togglePin(null, "a")); assertNull(ChatMessages.togglePin("a", "a")); assertEquals("b", ChatMessages.togglePin("a", "b"))
        val items = listOf(t("a", "eins"), t("b", "zwei"))
        assertEquals("zwei", ChatMessages.pinned(items, "b")!!.text); assertNull(ChatMessages.pinned(items, "weg")); assertNull(ChatMessages.pinned(items, null)); assertNull(ChatMessages.pinned(emptyList(), "a"))
    }

    @Test fun theLineOfThePinIsTheFirstLineCutAtTheLimit() {
        assertEquals("erste", ChatMessages.pinLine(t("a", "\n erste \nzweite")))
        assertEquals("a".repeat(80), ChatMessages.pinLine(t("a", "a".repeat(80))))
        assertEquals("a".repeat(80) + "…", ChatMessages.pinLine(t("a", "a".repeat(81))))
    }

    @Test fun theFloatingDayIsTheDayOfTheOldestVisibleEntryOrTheNextOneBeforeIt() {
        val zone = java.time.ZoneOffset.UTC
        val day1 = 1_700_000_000.0; val day2 = day1 + 2 * 86_400
        val items = listOf(t("1", "a", day1), t("2", "b", 0.0), t("3", "c", day2))
        assertEquals(io.harnesscontrol.app.chat.dayOf(day2, zone), ChatMessages.floatingDay(items, 2, zone))
        assertEquals(io.harnesscontrol.app.chat.dayOf(day1, zone), ChatMessages.floatingDay(items, 1, zone)) // no time: the entry before
        assertNull(ChatMessages.floatingDay(listOf(t("1", "a", 0.0)), 0, zone)); assertNull(ChatMessages.floatingDay(emptyList(), 0, zone))
    }

    // --- W6: the press on the microphone
    private fun mic() = HoldMic(lockPx = 100f, cancelPx = 150f)

    @Test fun slidingLeftByTheLimitCancelsAndLessDoesNot() {
        val m = mic(); m.down()
        assertNull(m.move(-149f, 0f)); assertEquals(HoldMic.Phase.HOLDING, m.phase)
        assertEquals(HoldMic.Phase.CANCELLED, m.move(-150f, 0f))
        assertNull(m.move(0f, -500f)) // it is over
        assertEquals(HoldMic.Up.NOTHING, m.up(5_000))
    }

    @Test fun slidingUpByTheLimitLocksAndTheFingerMayGo() {
        val m = mic(); m.down()
        assertNull(m.move(0f, -99f)); assertEquals(HoldMic.Phase.LOCKED, m.move(0f, -100f))
        assertEquals(HoldMic.Up.KEEP, m.up(5_000))
        assertEquals(HoldMic.Phase.IDLE, m.phase)
    }

    @Test fun slidingFarLeftAndUpCancelsRatherThanLocks() {
        val m = mic(); m.down()
        assertEquals(HoldMic.Phase.CANCELLED, m.move(-200f, -200f))
    }

    @Test fun aQuickTapGoesOnRecordingAndALongPressEndsItOnRelease() {
        val a = mic(); a.down(); assertEquals(HoldMic.Up.KEEP, a.up(HoldMic.TAP_MS - 1))
        val b = mic(); b.down(); assertEquals(HoldMic.Up.STOP, b.up(HoldMic.TAP_MS))
        assertEquals(350L, HoldMic.TAP_MS)
    }

    @Test fun theLimitsOfThePressAreWhatTheScreenUses() {
        assertEquals(64f, HoldMic.LOCK_DP); assertEquals(88f, HoldMic.CANCEL_DP)
        assertTrue(HoldMic.CANCEL_DP > HoldMic.LOCK_DP) // a small slip up must not cancel
    }

    // --- W10: a line of the changes as a quote
    private val diff = listOf(
        "diff --git a/src/a.kt b/src/a.kt", "index 1..2 100644", "--- a/src/a.kt", "+++ b/src/a.kt", "@@ -1,3 +1,3 @@", " alt", "-fun eins()", "+fun zwei()", "",
        "diff --git a/neu.txt b/neu.txt", "new file mode 100644", "--- /dev/null", "+++ b/neu.txt", "@@ -0,0 +1 @@", "+hallo",
    )

    @Test fun onlyLinesOfCodeCanBeQuoted() {
        assertEquals(listOf(5, 6, 7, 14), diff.indices.filter { DiffQuote.quotable(diff[it]) })
    }

    @Test fun theQuoteNamesTheFileOfItsLine() {
        assertEquals("src/a.kt: +fun zwei()", DiffQuote.quote(diff, 7)); assertEquals("src/a.kt:  alt", DiffQuote.quote(diff, 5))
        assertEquals("neu.txt: +hallo", DiffQuote.quote(diff, 14))
        assertNull(DiffQuote.quote(diff, 4)); assertNull(DiffQuote.quote(diff, 99))
        assertEquals("+x", DiffQuote.quote(listOf("+x"), 0)) // no file line above: the line alone
    }

    @Test fun aLongLineIsCutAtTheLimit() {
        assertEquals("+" + "a".repeat(159), DiffQuote.quote(listOf("+" + "a".repeat(159)), 0))
        assertEquals("+" + "a".repeat(159) + "…", DiffQuote.quote(listOf("+" + "a".repeat(160)), 0))
    }

    // --- the switches
    @Test fun everyExtraFunctionHasASwitchThatIsOnFromTheFactory() {
        assertEquals(setOf("a_f5_animationen", "a_w5_nachrichten", "a_w6_sprachnachricht", "a_w10_diff_zitat"), FunktionSchalterA.alle.map { it.first }.toSet())
        assertTrue(FunktionSchalterA.alle.all { it.third && it.second.isNotBlank() })
        assertEquals("fn_a_w5_nachrichten", FunktionSchalterA.prefKey(FunktionSchalterA.NACHRICHTEN))
    }

    // F4: several pictures wait for their text; the next edit must not delete the finished file of the one before (found on the emulator: "The file did not go through (read)")
    @Test fun aFinishedPictureOfAnEarlierEditSurvivesTheNextEdit() {
        val now = 100_000_000_000L
        val files = mapOf("bild-1.jpg" to now - 5_000, "bild-2.jpg" to now, "IMG_original.jpg" to now - 9_000, "bild-alt.jpg" to now - 25 * 3_600_000L)
        assertEquals(setOf("IMG_original.jpg", "bild-alt.jpg"), ImageFiles.staleNames(files, "bild-2.jpg", now).toSet())
    }

    @Test fun twoEditsOneMillisecondApartGetTwoNames() {
        val a = java.time.LocalDateTime.of(2026, 12, 18, 3, 14, 5, 100_000_000)
        assertTrue(ImageFiles.pictureName(a, false) != ImageFiles.pictureName(a.plusNanos(1_000_000), false))
    }
}
