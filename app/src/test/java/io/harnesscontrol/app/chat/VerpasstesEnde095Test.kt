package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.9.5 "honest status", part 1 (Claude Code was left with /exit, the chat still said "working" and showed the tool line): the end of a turn or of a session may come while the app is not
 * connected. After the reconnect the snapshot (and the session event) is the truth; the tool line and the live display of the status bar follow it, without a "done" that nobody saw happen.
 * The service journal of 18.12.: app_closed 20:28:00, session_ended 23:03:17, app_connected 23:57:17.
 */
class VerpasstesEnde095Test {
    private fun inst(name: String, state: RunState) = Instance(name, "claude", state, true, true, stateKnown = true)
    private fun snap(vararg i: Instance) = ChannelEvent.Snapshot(50, i.toList(), emptyList())
    private fun tool(session: String = "s") = ChannelEvent.ToolStarted(1, session, "Bash", "npm test")
    private fun working(session: String = "s") = ChannelEvent.StateChanged(2, session, RunState.WORKING)
    private fun phases(us: List<LiveUpdate>) = us.map { it.phase }

    // ---- the tool line under the chat (ToolActivityRules, used by ServerChat.activity)
    private fun lineOf(vararg sessions: String) = HashMap<String, ToolActivity>().also { m -> sessions.forEach { m[it] = ToolActivity("Bash", "npm test", 1) } }

    @Test fun aSnapshotThatSaysTheSessionEndedTakesTheToolLineAway() {
        val m = lineOf("s")
        ToolActivityRules.apply(m, snap(inst("s", RunState.ENDED)), 100)
        assertTrue("the line of an ended session must not stay", "s" !in m)
    }

    @Test fun aSnapshotWithoutTheSessionTakesTheToolLineAway() {
        val m = lineOf("s")
        ToolActivityRules.apply(m, snap(inst("other", RunState.WORKING)), 100)
        assertTrue("s" !in m)
    }

    @Test fun aSnapshotThatSaysWaitingTakesTheToolLineAway() {
        val m = lineOf("s")
        ToolActivityRules.apply(m, snap(inst("s", RunState.WAITING)), 100)
        assertTrue("s" !in m)
    }

    @Test fun aSessionThatStillWorksKeepsItsToolLineAndOthersLoseTheirs() {
        val m = lineOf("a", "b")
        ToolActivityRules.apply(m, snap(inst("a", RunState.WORKING), inst("b", RunState.DONE)), 100)
        assertEquals(setOf("a"), m.keys)
        assertEquals("tool events are not replayed: the line stays as it was", "npm test", m["a"]!!.target)
    }

    @Test fun aSessionEventThatIsNotWorkingTakesTheLineAwayAndWorkingKeepsIt() {
        val m = lineOf("s")
        ToolActivityRules.apply(m, ChannelEvent.InstanceChanged(51, inst("s", RunState.WORKING)), 100); assertTrue("s" in m)
        ToolActivityRules.apply(m, ChannelEvent.InstanceChanged(52, inst("s", RunState.ENDED)), 101); assertTrue("s" !in m)
    }

    // ---- the live display of the status bar (LiveModel)
    @Test fun aSnapshotThatSaysTheTurnEndedTakesTheDisplayAwayAndDoesNotCallItDone() {
        val m = LiveModel(); m.apply("S", working(), 1000)
        val ups = m.apply("S", snap(inst("s", RunState.ENDED)), 2000)
        assertEquals("away, not 'done': nobody saw it end", listOf(LivePhase.NONE), phases(ups))
        assertFalse(m.busy)
    }

    @Test fun aSnapshotWithoutTheSessionTakesTheDisplayAway() {
        val m = LiveModel(); m.apply("S", tool(), 1000)
        assertEquals(listOf(LivePhase.NONE), phases(m.apply("S", snap(inst("other", RunState.WAITING)), 2000)))
        assertTrue(m.workingKeys().isEmpty())
    }

    @Test fun aSnapshotThatStillSaysWorkingChangesNothing() {
        val m = LiveModel(); m.apply("S", working(), 1000)
        assertTrue(m.apply("S", snap(inst("s", RunState.WORKING)), 2000).isEmpty())
        assertEquals(listOf("S|s"), m.workingKeys())
    }

    @Test fun aSnapshotOfOneServerLeavesTheDisplayOfAnotherAlone() {
        val m = LiveModel(); m.apply("A", working(), 1000); m.apply("B", working(), 1000)
        assertEquals(listOf(LivePhase.NONE), phases(m.apply("B", snap(), 2000)))
        assertEquals(listOf("A|s"), m.workingKeys())
    }

    @Test fun aTurnThatWasToldAsFinishedStaysTold() {
        val m = LiveModel(); m.apply("S", working(), 1000); m.apply("S", ChannelEvent.StateChanged(3, "s", RunState.DONE), 1500)
        assertTrue("no second message for a display that is over", m.apply("S", snap(), 2000).isEmpty())
    }

    @Test fun aSessionEventThatIsNotWorkingTakesTheDisplayAwayAndWorkingKeepsIt() {
        val m = LiveModel(); m.apply("S", working(), 1000)
        assertTrue(m.apply("S", ChannelEvent.InstanceChanged(51, inst("s", RunState.WORKING)), 1500).isEmpty())
        assertEquals(listOf(LivePhase.NONE), phases(m.apply("S", ChannelEvent.InstanceChanged(52, inst("s", RunState.ENDED)), 2000)))
    }

    @Test fun anUnknownSessionInASnapshotStartsNothing() {
        assertTrue("the display starts with a sign of work, not with a list", LiveModel().apply("S", snap(inst("s", RunState.WORKING)), 1000).isEmpty())
    }

    // ---- what the chat screen already did right: the state of the instance
    @Test fun theChatStateTakesTheEndFromTheSnapshot() {
        val s = ChatState().apply(ChannelEvent.InstanceChanged(1, inst("s", RunState.WORKING))).apply(snap(inst("s", RunState.ENDED)))
        assertEquals(RunState.ENDED, s.instances["s"]!!.state)
        assertNull(ToolActivityRules.shown(ToolActivity("Bash", "x", 1), s.instances["s"]!!.state == RunState.WORKING))
    }
}
