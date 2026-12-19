package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.crypto.KeyGenerator

/**
 * 0.9.5 "honest status", part 2: without a connection the chat, the list, the status bar and the widget never show "working" or "connected" as the current state, only
 * "disconnected, last state HH:MM"; a short gap does not flicker; after a long absence the state counts as unchecked until the service answered; an ended session says so, with the time if known.
 * The numbers (8 s, 25 s) are the app's own choice and are held here in literals: a test that took them from the constants would stay green when someone changes them.
 */
class Verbindung095Test {
    private fun inst(state: RunState, name: String = "s") = Instance(name, "claude", state, true, true, stateKnown = true)

    // ---- LinkTracker: what the screens may claim
    @Test fun aLinkProvenJustNowIsLive() {
        val t = LinkTracker(); t.heard(100_000)
        assertEquals(Link.Live, t.view(true, false, 101_000))
    }

    @Test fun anOpenStreamThatWasSilentTooLongIsUncheckedUntilTheServiceAnswers() { // the phone froze the app: the status said Online for 3.5 hours (journal 18.12.: app_closed 20:28, app_connected 23:57)
        val t = LinkTracker(); t.heard(0)
        assertEquals("a keepalive is due every 15 s: 25 s is still fine", Link.Live, t.view(true, false, 25_000))
        assertEquals(Link.Unchecked(0), t.view(true, false, 25_001))
        assertEquals(Link.Unchecked(0), t.view(true, false, 3 * 3_600_000L))
        t.heard(3 * 3_600_000L + 300) // the answer of the service (checkAlive) or any event or keepalive line
        assertEquals(Link.Live, t.view(true, false, 3 * 3_600_000L + 400))
    }

    @Test fun aShortGapIsHeldBackSoTheDisplayDoesNotFlicker() {
        val t = LinkTracker(); t.heard(100_000)
        assertEquals(Link.Live, t.view(false, false, 100_500)) // the stream broke
        assertEquals(Link.Live, t.view(false, false, 100_500 + 7_999))
        assertEquals("after 8 s the gap is not short any more", Link.Lost(100_000), t.view(false, false, 100_500 + 8_000))
    }

    @Test fun aBreakAfterALongSilenceIsLostAtOnce() { // thawed after hours: the old state must not be held for another 8 s
        val t = LinkTracker(); t.heard(0)
        assertEquals(Link.Lost(0), t.view(false, false, 3_600_000))
    }

    @Test fun aServiceThatIsMissingOrALoginThatWasRefusedHasNoGrace() {
        val t = LinkTracker(); t.heard(1_000)
        assertEquals(Link.Lost(1_000), t.view(false, true, 1_500))
    }

    @Test fun neverHeardMeansLostWithoutATime() {
        assertEquals(Link.Lost(null), LinkTracker().view(false, false, 5))
    }

    @Test fun theGraceStartsAgainAfterTheLinkWasBack() {
        val t = LinkTracker(); t.heard(0)
        assertEquals(Link.Live, t.view(false, false, 1_000))
        assertEquals(Link.Lost(0), t.view(false, false, 9_000))
        t.heard(20_000); assertEquals(Link.Live, t.view(true, false, 20_100))
        assertEquals("a new break holds again, counted from its own start (25 s)", Link.Live, t.view(false, false, 25_000))
        assertEquals(Link.Live, t.view(false, false, 25_000 + 7_999))
        assertEquals(Link.Lost(20_000), t.view(false, false, 25_000 + 8_000))
    }

    // ---- the light of the chat
    @Test fun aLostLinkNeverShowsWorkingEvenWhenTheStatusStillSaysOnline() {
        val t = trafficOf(ChatStatus.Online, inst(RunState.WORKING), 1, Link.Lost(1_000), null)
        assertEquals(Traffic(Light.RED, Why.DISCONNECTED, atMs = 1_000), t)
    }

    @Test fun anUncheckedLinkIsAGreyRingNotWorkingNorWaiting() {
        assertEquals(Traffic(Light.GREY, Why.UNCHECKED, atMs = 7), trafficOf(ChatStatus.Online, inst(RunState.WORKING), 0, Link.Unchecked(7)))
        assertEquals(Traffic(Light.GREY, Why.UNCHECKED, atMs = 7), trafficOf(ChatStatus.Online, inst(RunState.WAITING), 2, Link.Unchecked(7)))
    }

    @Test fun whileTheLinkCountsAsLiveAShortBreakOfTheStatusKeepsTheState() {
        assertEquals(Traffic(Light.GREEN, Why.WORKING), trafficOf(ChatStatus.Reconnecting(1), inst(RunState.WORKING), 0, Link.Live))
        assertEquals("without a link the status alone decides, as before", Why.DISCONNECTED, trafficOf(ChatStatus.Reconnecting(1), inst(RunState.WORKING), 0).why)
    }

    @Test fun anEndedSessionCarriesItsTimeAndANoConnectionBeatsIt() {
        assertEquals(Traffic(Light.RED, Why.ENDED, atMs = 99), trafficOf(ChatStatus.Online, inst(RunState.ENDED), 0, Link.Live, 99))
        assertEquals(Traffic(Light.RED, Why.ENDED), trafficOf(ChatStatus.Online, inst(RunState.ENDED), 0, Link.Live))
        assertEquals(Why.DISCONNECTED, trafficOf(ChatStatus.Online, inst(RunState.ENDED), 0, Link.Lost(5), 99).why)
    }

    @Test fun theFirstConnectionShowsNothingUntilSomethingIsLoaded() {
        assertEquals(Traffic(Light.GREY, Why.UNKNOWN), trafficOf(ChatStatus.Connecting, null, 0, Link.Lost(null)))
    }

    @Test fun aSnapshotAfterAMissedEndGivesAnEndedLightAndNoWorkingOne() { // the journal's case: the end came while the app was not connected
        val s = ChatState().apply(ChannelEvent.Snapshot(1, listOf(inst(RunState.WORKING)), emptyList())).apply(ChannelEvent.Snapshot(9, listOf(inst(RunState.ENDED)), emptyList()))
        assertEquals(Why.ENDED, trafficOf(ChatStatus.Online, s.instances["s"], 0, Link.Live).why)
    }

    // ---- when a session ended
    private fun ended(ts: Double, session: String = "s") = ChannelEvent.StateChanged(5, session, RunState.ENDED, null, null, ts)

    @Test fun theServicesTimeOfTheEndIsKeptAndAReplayKeepsTheSameTime() {
        val m = HashMap<String, Long>()
        EndedRules.apply(m, ended(1_766_098_997.5))
        assertEquals(1_766_098_997_500L, m["s"])
        EndedRules.apply(m, ended(1_766_098_997.5)); assertEquals(1, m.size)
    }

    @Test fun anEndWithoutATimeHasNoEntryAndANewTurnClearsIt() {
        val m = HashMap<String, Long>()
        EndedRules.apply(m, ended(0.0)); assertTrue(m.isEmpty())
        EndedRules.apply(m, ended(10.0)); assertEquals(10_000L, m["s"])
        EndedRules.apply(m, ChannelEvent.StateChanged(6, "s", RunState.WORKING)); assertTrue(m.isEmpty())
    }

    @Test fun aSnapshotKeepsTheTimeOfWhatIsStillEndedAndDropsTheRest() {
        val m = hashMapOf("a" to 1L, "b" to 2L)
        EndedRules.apply(m, ChannelEvent.Snapshot(9, listOf(inst(RunState.ENDED, "a"), inst(RunState.WORKING, "b")), emptyList()))
        assertEquals(mapOf("a" to 1L), m)
        EndedRules.apply(m, ChannelEvent.InstanceChanged(10, inst(RunState.IDLE, "a"))); assertTrue(m.isEmpty())
    }

    @Test fun theTimeOfAStateEventIsReadFromTheWire() {
        val e = KanalV1.parse("""{"v":1,"seq":3,"ts":1766098997.5,"type":"state","session":"s","state":"ended"}""") as ChannelEvent.StateChanged
        assertEquals(1766098997.5, e.ts, 0.0)
        assertEquals(0.0, (KanalV1.parse("""{"v":1,"seq":4,"type":"state","session":"s","state":"working"}""") as ChannelEvent.StateChanged).ts, 0.0)
    }

    // ---- the status bar: "disconnected" instead of "working"
    private fun working() = ChannelEvent.StateChanged(2, "s", RunState.WORKING)
    private fun tool() = ChannelEvent.ToolStarted(1, "s", "Bash", "npm test")
    private fun phases(us: List<LiveUpdate>) = us.map { it.phase }

    @Test fun aLostLinkTurnsTheWorkingDisplayIntoDisconnectedWithoutToolLineOrBusy() {
        val m = LiveModel(); m.apply("S", tool(), 1_000)
        val u = m.hold("S", LivePhase.LOST, 5_000).single()
        assertEquals(LivePhase.LOST, u.phase); assertEquals(5_000L, u.atMs); assertEquals(1_000L, u.sinceMs); assertNull(u.tool)
        assertFalse("the clock of the turn stops", m.busy); assertTrue(m.workingKeys().isEmpty())
        assertTrue("told once", m.hold("S", LivePhase.LOST, 5_000).isEmpty())
    }

    @Test fun nothingWorkingMeansNothingToHold() {
        assertTrue(LiveModel().hold("S", LivePhase.LOST, 1).isEmpty())
        val m = LiveModel(); m.apply("S", working(), 1); m.apply("S", ChannelEvent.StateChanged(3, "s", RunState.DONE), 2)
        assertTrue("a finished display is not touched", m.hold("S", LivePhase.UNCHECKED, 3).isEmpty())
    }

    @Test fun theLinkComingBackWithoutNewsRestoresTheTurnWithItsToolAndItsStart() {
        val m = LiveModel(); m.apply("S", tool(), 1_000); m.hold("S", LivePhase.UNCHECKED, 4_000)
        val u = m.restore("S").single()
        assertEquals(LivePhase.WORKING, u.phase); assertEquals(1_000L, u.sinceMs); assertEquals("npm test", u.tool!!.target)
        assertTrue(m.busy)
        assertTrue(m.restore("S").isEmpty())
    }

    @Test fun uncheckedBecomingLostChangesTheTextOnceAndASnapshotDecidesWhatSurvives() {
        val m = LiveModel(); m.apply("S", working(), 1_000); m.apply("S2", working(), 1_000)
        assertEquals(listOf(LivePhase.UNCHECKED), phases(m.hold("S", LivePhase.UNCHECKED, 10)))
        assertEquals(listOf(LivePhase.LOST), phases(m.hold("S", LivePhase.LOST, 10)))
        m.hold("S2", LivePhase.LOST, 10)
        assertTrue("the snapshot says it still works: the display stays disconnected until the link is proven", m.apply("S", ChannelEvent.Snapshot(9, listOf(inst(RunState.WORKING)), emptyList()), 20).isEmpty())
        assertEquals("and a turn it no longer lists goes away, not 'done'", listOf(LivePhase.NONE), phases(m.apply("S2", ChannelEvent.Snapshot(9, emptyList(), emptyList()), 20)))
        assertEquals(listOf(LivePhase.WORKING), phases(m.restore("S")))
    }

    @Test fun aSignOfWorkWhileHeldBringsTheTurnBackWithoutRestartingItsClock() {
        val m = LiveModel(); m.apply("S", working(), 1_000); m.hold("S", LivePhase.LOST, 5)
        val u = m.apply("S", tool(), 9_000).single()
        assertEquals(LivePhase.WORKING, u.phase); assertEquals(1_000L, u.sinceMs)
    }

    @Test fun theRealEndWhileHeldStillFinishesTheDisplay() {
        val m = LiveModel(); m.apply("S", working(), 1_000); m.hold("S", LivePhase.LOST, 5)
        assertEquals(listOf(LivePhase.DONE), phases(m.apply("S", ChannelEvent.StateChanged(3, "s", RunState.DONE), 2_000)))
    }

    @Test fun theTextOfADisconnectedDisplayHasNoToolLineAndNoStopChip() {
        val w = LiveWords("Arbeitet", "Fertig", "Fehlgeschlagen", "Abgebrochen", "aktiv", lost = { at -> "getrennt, letzter Stand $at" }, unchecked = { at -> "ungeprüft, letzter Stand $at" }) { null }
        val t = liveText(LiveUpdate("S", "s", LivePhase.LOST, null, 1, 77), "Bot", w)
        assertEquals(listOf("Bot", "getrennt, letzter Stand 77"), listOf(t.title, t.state)); assertNull(t.line); assertEquals("getrenn", t.shortText)
        assertEquals("ungeprüft, letzter Stand 5", liveText(LiveUpdate("S", "s", LivePhase.UNCHECKED, ToolActivity("Edit", "a.py", 1), 1, 5), "Bot", w).state)
    }

    // ---- the widget
    private val busy = listOf(RunState.WORKING to 0, RunState.WAITING to 1)

    @Test fun theWidgetCountsOnlyServersWhoseLinkIsLive() {
        val s = WidgetSummary.ofLinks(listOf(Link.Live to busy, Link.Lost(10L) to busy))
        assertEquals(listOf(1, 1), listOf(s.working, s.waiting)); assertEquals(Link.Lost(10L), s.note); assertTrue(s.showCounts)
    }

    @Test fun theWidgetShowsNoNumbersWhenNoServerIsLive() {
        val s = WidgetSummary.ofLinks(listOf(Link.Unchecked(5L) to busy, Link.Lost(null) to busy))
        assertFalse(s.showCounts); assertEquals("a lost link is worse than an unchecked one", Link.Lost(null), s.note); assertEquals(0, s.working)
        assertEquals(Link.Unchecked(5L), WidgetSummary.ofLinks(listOf(Link.Unchecked(5L) to busy)).note)
    }

    @Test fun theWidgetWithAllLinksLiveOrNoServerAtAllSaysNothingExtra() {
        assertNull(WidgetSummary.ofLinks(listOf(Link.Live to busy)).note)
        val none = WidgetSummary.ofLinks(emptyList()); assertNull(none.note); assertTrue(none.showCounts)
    }

    // ---- ServerChat: the events reach the rules
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val chat: ServerChat
    init {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-v095").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("none")) })
    }
    @After fun end() { scope.cancel() }

    @Test fun aSnapshotThroughTheChatTakesToolLineAndKeepsOnlyTheEndTimeOfEndedSessions() {
        chat.handle(ChannelEvent.InstanceChanged(1, inst(RunState.WORKING)))
        chat.handle(tool()); assertTrue("s" in chat.activity)
        chat.handle(ChannelEvent.StateChanged(7, "s", RunState.ENDED, null, null, 1_766_098_997.5)); assertEquals(1_766_098_997_500L, chat.endedAt["s"])
        chat.handle(tool()); chat.handle(ChannelEvent.Snapshot(9, listOf(inst(RunState.ENDED)), emptyList()))
        assertTrue("the line of the ended session is gone", chat.activity.isEmpty())
        assertEquals("the time of the end survives the snapshot", 1_766_098_997_500L, chat.endedAt["s"])
    }

    @Test fun beforeAnythingWasHeardTheLinkIsLostWithoutATime() {
        chat.refreshLink()
        assertEquals(Link.Lost(null), chat.link)
    }
}
