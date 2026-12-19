package io.harnesscontrol.app.c092

import io.harnesscontrol.app.chat.ChannelEvent
import io.harnesscontrol.app.chat.KanalV1
import io.harnesscontrol.app.chat.LiveModel
import io.harnesscontrol.app.chat.LivePhase
import io.harnesscontrol.app.chat.LiveWords
import io.harnesscontrol.app.chat.ToolActivity
import io.harnesscontrol.app.chat.ToolActivityRules
import io.harnesscontrol.app.chat.ToolKind
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.LiveUpdate
import io.harnesscontrol.app.chat.liveText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.2 C, W1 and W2: the tool event, what the screens keep of it, and the live display's phases. */
class ToolAndLiveTest {
    private fun tool(session: String = "s", t: String = "Edit", target: String = "app.py") = ChannelEvent.ToolStarted(1, session, t, target)
    private fun st(s: RunState, outcome: String? = null, session: String = "s") = ChannelEvent.StateChanged(2, session, s, null, outcome)

    // ---- the wire
    @Test fun theToolEventOfTheServiceIsParsed() {
        val e = KanalV1.parse("""{"v":1,"seq":9,"ts":1.5,"type":"tool","session":"work","tool":"Bash","target":"Run the tests"}""") as ChannelEvent.ToolStarted
        assertEquals(listOf("work", "Bash", "Run the tests", 9L), listOf(e.session, e.tool, e.target, e.seq))
    }

    @Test fun aToolEventWithoutTargetHasAnEmptyOne() {
        assertEquals("", (KanalV1.parse("""{"v":1,"type":"tool","session":"w","tool":"mcp__x__y"}""") as ChannelEvent.ToolStarted).target)
    }

    @Test fun theOutcomeOfAStateEventIsReadAndAnythingElseIsIgnored() {
        fun outcome(j: String) = (KanalV1.parse(j) as ChannelEvent.StateChanged).outcome
        assertEquals("failed", outcome("""{"v":1,"type":"state","session":"s","state":"waiting","outcome":"failed"}"""))
        assertEquals("aborted", outcome("""{"v":1,"type":"state","session":"s","state":"waiting","outcome":"aborted"}"""))
        assertNull(outcome("""{"v":1,"type":"state","session":"s","state":"waiting"}"""))
        assertNull(outcome("""{"v":1,"type":"state","session":"s","state":"waiting","outcome":"exploded"}"""))
    }

    @Test fun anOldServiceStateEventStillParsesWithTheNewFieldsMissing() {
        val e = KanalV1.parse("""{"v":1,"seq":3,"type":"state","session":"s","state":"working","subagents":0}""") as ChannelEvent.StateChanged
        assertEquals(RunState.WORKING, e.state)
    }

    // ---- what the chat keeps
    @Test fun aToolEventSetsTheLineAndEveryEndOfWorkClearsIt() {
        val m = HashMap<String, ToolActivity>()
        ToolActivityRules.apply(m, tool(), 100)
        assertEquals("app.py", m["s"]!!.target)
        ToolActivityRules.apply(m, st(RunState.WORKING), 101); assertTrue("working keeps it", "s" in m)
        ToolActivityRules.apply(m, st(RunState.WAITING), 102); assertTrue("s" !in m)
        ToolActivityRules.apply(m, tool(), 103); ToolActivityRules.apply(m, ChannelEvent.Done(3, "s", ""), 104); assertTrue("s" !in m)
        ToolActivityRules.apply(m, tool(), 105); ToolActivityRules.apply(m, ChannelEvent.SessionRemoved(4, "s"), 106); assertTrue("s" !in m)
    }

    @Test fun aToolEventOfOneSessionLeavesTheOtherAlone() {
        val m = HashMap<String, ToolActivity>()
        ToolActivityRules.apply(m, tool("a"), 1); ToolActivityRules.apply(m, tool("b", "Read", "x"), 2); ToolActivityRules.apply(m, st(RunState.DONE, session = "a"), 3)
        assertEquals(setOf("b"), m.keys)
    }

    @Test fun aToolEventWithoutNameChangesNothing() {
        val m = HashMap<String, ToolActivity>()
        ToolActivityRules.apply(m, tool(t = " "), 1)
        assertTrue(m.isEmpty())
    }

    @Test fun theLineIsOnlyShownWhileTheSessionWorks() {
        val a = ToolActivity("Bash", "x", 1)
        assertEquals(a, ToolActivityRules.shown(a, true)); assertNull(ToolActivityRules.shown(a, false)); assertNull(ToolActivityRules.shown(null, true))
    }

    @Test fun toolKinds() {
        assertEquals(ToolKind.EDIT, ToolActivityRules.kindOf("MultiEdit")); assertEquals(ToolKind.RUN, ToolActivityRules.kindOf("Bash"))
        assertEquals(ToolKind.SEARCH, ToolActivityRules.kindOf("Glob")); assertEquals(ToolKind.OTHER, ToolActivityRules.kindOf("mcp__a__b"))
    }

    // ---- the live display
    private fun phases(us: List<LiveUpdate>) = us.map { it.phase }

    @Test fun aWorkingTurnShowsAndTheRealEndFinishesIt() {
        val m = LiveModel()
        assertEquals(listOf(LivePhase.WORKING), phases(m.apply("S", st(RunState.WORKING), 1000)))
        assertTrue("the same state again says nothing new", m.apply("S", st(RunState.WORKING), 2000).isEmpty())
        assertEquals(listOf(LivePhase.DONE), phases(m.apply("S", st(RunState.DONE), 3000)))
        assertTrue("the done event after the state: told already", m.apply("S", ChannelEvent.Done(5, "s", ""), 3001).isEmpty())
    }

    @Test fun theTurnCountsFromItsFirstWorkingNotFromTheLastTool() {
        val m = LiveModel()
        m.apply("S", st(RunState.WORKING), 1000)
        val u = m.apply("S", tool(), 9000).single()
        assertEquals(1000L, u.sinceMs); assertEquals("app.py", u.tool!!.target)
    }

    @Test fun aNewToolIsAnUpdateAndTheSameToolAgainIsNot() {
        val m = LiveModel()
        m.apply("S", tool(), 1)
        assertTrue(m.apply("S", tool(), 2).isEmpty())
        assertEquals(1, m.apply("S", tool(target = "b.py"), 3).size)
        assertEquals(1, m.apply("S", tool(t = "Read", target = "b.py"), 4).size)
    }

    @Test fun failedAndAbortedAreTheirOwnPhasesEvenWithoutAnEarlierWorking() {
        assertEquals(listOf(LivePhase.FAILED), phases(LiveModel().apply("S", st(RunState.WAITING, "failed"), 5)))
        val m = LiveModel(); m.apply("S", st(RunState.WORKING), 1)
        assertEquals(listOf(LivePhase.ABORTED), phases(m.apply("S", st(RunState.WAITING, "aborted"), 2)))
    }

    @Test fun aReplyInTheMiddleOfATurnIsNotItsEnd() {
        val m = LiveModel(15_000)
        m.apply("S", st(RunState.WORKING), 0)
        assertTrue(m.apply("S", st(RunState.WAITING), 1000).isEmpty())
        assertTrue(m.tick(1000 + 14_999).isEmpty())            // the grace is 15 s: not yet
        m.apply("S", tool(), 10_000)                            // the agent goes on: the wait is forgotten
        assertTrue(m.tick(10_000 + 14_999).isEmpty())
        assertTrue(m.tick(60_000).isEmpty())
        assertTrue(m.busy)
    }

    @Test fun aTurnThatStaysWaitingForTheGraceIsDone() {
        val m = LiveModel(15_000)
        m.apply("S", st(RunState.WORKING), 0); m.apply("S", st(RunState.WAITING), 1000)
        assertEquals(listOf(LivePhase.DONE), phases(m.tick(1000 + 15_000)))
        assertTrue(!m.busy)
        assertTrue("told once", m.tick(99_000).isEmpty())
    }

    @Test fun aNewTurnAfterTheEndStartsANewDisplay() {
        val m = LiveModel(); m.apply("S", st(RunState.WORKING), 1); m.apply("S", st(RunState.DONE), 2)
        val u = m.apply("S", st(RunState.WORKING), 50).single()
        assertEquals(LivePhase.WORKING, u.phase); assertEquals(50L, u.sinceMs)
    }

    @Test fun endedOrRemovedTakesTheDisplayAway() {
        val m = LiveModel(); m.apply("S", st(RunState.WORKING), 1)
        assertEquals(listOf(LivePhase.NONE), phases(m.apply("S", st(RunState.ENDED), 2)))
        m.apply("S", st(RunState.WORKING), 3)
        assertEquals(listOf(LivePhase.NONE), phases(m.apply("S", ChannelEvent.SessionRemoved(7, "s"), 4)))
        assertTrue("nothing there: nothing to take away", m.apply("S", ChannelEvent.SessionRemoved(8, "s"), 5).isEmpty())
    }

    @Test fun twoServersWithTheSameSessionNameDoNotMix() {
        val m = LiveModel(); m.apply("A", st(RunState.WORKING), 1); m.apply("B", st(RunState.WORKING), 1)
        assertEquals(listOf(LivePhase.DONE), phases(m.apply("A", st(RunState.DONE), 2)))
        assertEquals(listOf("B|s"), m.workingKeys())
    }

    private val words = LiveWords("Arbeitet", "Fertig", "Fehlgeschlagen", "Abgebrochen", "aktiv") { k -> if (k == ToolKind.EDIT) "Ändert" else null }

    @Test fun theTextsOfTheDisplay() {
        val w = LiveUpdate("S", "s", LivePhase.WORKING, ToolActivity("Edit", "app.py", 1), 1)
        val t = liveText(w, "Bot", words)
        assertEquals(listOf("Bot", "Arbeitet", "Ändert · app.py", "aktiv"), listOf(t.title, t.state, t.line, t.shortText))
        assertEquals("mcp__x", liveText(LiveUpdate("S", "s", LivePhase.WORKING, ToolActivity("mcp__x", "", 1), 1), "Bot", words).line)
        val f = liveText(LiveUpdate("S", "s", LivePhase.FAILED, ToolActivity("Edit", "app.py", 1), 1), "Bot", words)
        assertNull("a finished display carries no tool line", f.line); assertEquals("Fehlges", f.shortText) // the status bar chip holds 7 characters
    }
}
