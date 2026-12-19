package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Instance
import io.harnesscontrol.app.chat.NoteItem
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.Way
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** the hand-over text (last messages plus goal, cut to a budget) and the wait for the new session. */
@OptIn(ExperimentalCoroutinesApi::class)
class HandoverTest {
    private val labels = HandoverLabels("HEADER", "GOAL:", "ME:", "AGENT:") { n -> "[$n older left out]" }
    private fun chat(n: Int) = (1..n).map { HandoverMsg(it % 2 == 1, "message $it") }

    @Test fun aShortConversationGoesInFullAndInOrder() {
        val t = buildHandover(chat(4), labels)
        assertEquals("HEADER\n\nME: message 1\n\nAGENT: message 2\n\nME: message 3\n\nAGENT: message 4", t)
    }

    @Test fun aLongConversationKeepsTheLastNMessagesTheGoalAndSaysHowManyWereLeftOut() {
        val t = buildHandover(chat(40), labels, lastN = 5)
        assertTrue(t.startsWith("HEADER\n\nGOAL: message 1\n\n[35 older left out]\n\n"))
        for (i in 36..40) assertTrue("message $i missing", "message $i" in t.replace("\n", " "))
        assertFalse("message 35\n" in t + "\n"); assertFalse("message 20" in t)
        assertTrue(t.indexOf("message 36") < t.indexOf("message 40")) // oldest of the kept ones first
        assertEquals(5, Regex("(ME|AGENT):").findAll(t).count())
    }

    @Test fun theGoalIsTheFirstRequestOfTheUserAndNotRepeatedIfItIsInTheKeptMessages() {
        assertFalse("GOAL:" in buildHandover(chat(6), labels, lastN = 6))
        val noUserFirst = listOf(HandoverMsg(false, "hello from the agent")) + chat(10)
        assertTrue("GOAL: message 1" in buildHandover(noUserFirst, labels, lastN = 3))
    }

    @Test fun theTextNeverExceedsTheBudgetAndKeepsTheNewestMessage() {
        val rnd = Random(7)
        repeat(300) {
            val msgs = (1..rnd.nextInt(1, 60)).map { HandoverMsg(rnd.nextBoolean(), "m$it " + "w".repeat(rnd.nextInt(0, 3000)) + " end$it") }
            val budget = rnd.nextInt(60, 6000)
            val t = buildHandover(msgs, labels, rnd.nextInt(1, 30), budget)
            assertTrue("length ${t.length} > $budget", t.length <= budget)
            if (budget >= 400) assertTrue("newest message missing at budget $budget", "m${msgs.size} " in t)
        }
    }

    @Test fun anOversizedNewestMessageIsCutNotDropped() {
        val t = buildHandover(chat(3) + HandoverMsg(true, "HUGE " + "x".repeat(20000)), labels, budget = 1000)
        assertTrue(t.length <= 1000); assertTrue("HUGE" in t); assertTrue(t.endsWith("…"))
    }

    @Test fun aBudgetThatJustFitsKeepsEverythingAndOneLessDropsTheOldestOfTheKeptWithRoomForTheNote() {
        val short = buildHandover(chat(4), labels)
        assertEquals(short, buildHandover(chat(4), labels, budget = short.length))
        val full = buildHandover(chat(10), labels, lastN = 3)
        assertEquals("HEADER\n\nGOAL: message 1\n\n[7 older left out]\n\nAGENT: message 8\n\nME: message 9\n\nAGENT: message 10", full)
        assertEquals(full, buildHandover(chat(10), labels, lastN = 3, budget = full.length))
        val tight = buildHandover(chat(10), labels, lastN = 3, budget = full.length - 1)
        assertEquals("HEADER\n\nGOAL: message 1\n\n[8 older left out]\n\nME: message 9\n\nAGENT: message 10", tight) // the note is not cut and the newest stay whole
    }

    @Test fun anEmptyConversationIsOnlyTheHeader() { assertEquals("HEADER", buildHandover(emptyList(), labels)) }

    @Test fun aSurrogatePairIsNeverCut() {
        assertEquals("😀😀…", clipText("😀".repeat(10), 5)); assertEquals("😀…", clipText("😀".repeat(10), 4)) // 4: the cut would fall between the two halves of the second one
        assertEquals("abc", clipText("abc", 3)); assertEquals("ab…", clipText("abcdef", 3)); assertEquals("", clipText("abc", 0))
    }

    @Test fun oneMessageIsCutAtTheLimitPerMessage() {
        val t = buildHandover(listOf(HandoverMsg(true, "y".repeat(5000))), labels, budget = 8000)
        assertTrue(t.length < 2100 + 20 && t.endsWith("…"))
    }

    @Test fun onlyTheWordsOfTheConversationGoIn() {
        val items = listOf(
            TextItem("1", 1.0, Sender.USER, "build the login"),
            NoteItem("2", 2.0, "file_refused"),
            TextItem("3", 3.0, Sender.ASSISTANT, "   "),
            TextItem("4", 4.0, Sender.ASSISTANT, "done, see plan.pdf", Attachment("plan.pdf", "/x/plan.pdf", 10, Way.DOWN)),
            TextItem("5", 5.0, Sender.USER, "", Attachment("shot.png", "", 10, Way.UP)),
        )
        assertEquals(listOf(HandoverMsg(true, "build the login"), HandoverMsg(false, "done, see plan.pdf"), HandoverMsg(true, "[shot.png]")), handoverMessages(items))
    }

    private fun inst(tool: String, state: RunState, channel: Boolean) = Instance("n", tool, state, channel, true)

    @Test fun aSessionIsReadyWhenItIsThereHasNotEndedAndClaudeHasItsChannel() {
        assertFalse(instanceReady(null))
        assertFalse(instanceReady(inst("claude", RunState.IDLE, false))) // Claude without channel: the message would go nowhere
        assertTrue(instanceReady(inst("claude", RunState.IDLE, true)))
        assertTrue(instanceReady(inst("codex", RunState.IDLE, false)))
        assertFalse(instanceReady(inst("codex", RunState.ENDED, false)))
    }

    @Test fun waitingStopsAtOnceWhenReadyAndGivesUpAfterTheTimeout() = runTest {
        var polls = 0
        assertTrue(awaitReady(100, 10_000) { ++polls >= 3 }); assertEquals(3, polls)
        var n = 0
        assertFalse(awaitReady(100, 1_000) { n++; false })
        assertEquals(11, n) // at 0, 100 ... 1000 ms
    }
}
