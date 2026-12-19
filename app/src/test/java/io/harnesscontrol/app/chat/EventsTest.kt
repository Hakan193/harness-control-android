package io.harnesscontrol.app.chat

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lines are the recording in server/PROTOKOLL.md section 3 (real output of the service). */
class EventsTest {
    private val snapshot = """{"v": 1, "seq": 0, "type": "snapshot", "server": "0.1.0", "sessions": [], "cards": []}"""
    private val session = """{"v": 1, "seq": 1, "ts": 1797153600.765, "type": "session", "session": "work", "tool": "claude", "tmux": "hc-work", "cwd": null, "state": "idle", "channel": false}"""
    private val choice = """{"v": 1, "seq": 2, "ts": 1797153601.136, "type": "choice", "card": "002b0871bc", "session": "work", "source": "terminal", "kind": "permission", "title": "Do you want to proceed?", "context": ["Bash command", "rm -rf /tmp/build-cache", "Remove the build cache directory"], "options": [{"id": "1", "label": "Yes", "role": "allow", "checked": false}, {"id": "2", "label": "Yes, and don't ask again for rm commands in /home/dev/app", "role": "allow", "checked": false}, {"id": "3", "label": "No, and tell Claude what to do differently (esc)", "role": "deny", "checked": false}], "multi": false, "allow_custom": true, "custom_option": "3"}"""
    private val resolved = """{"v": 1, "seq": 4, "ts": 1797153602.228, "type": "choice_resolved", "card": "002b0871bc", "session": "work", "by": "app", "selected": ["1"], "custom": null}"""
    private val message = """{"v": 1, "seq": 5, "ts": 1797153602.445, "type": "message", "session": "work", "id": "934b7112", "role": "user", "text": "hallo"}"""
    private val state = """{"v": 1, "seq": 6, "ts": 1797153602.445, "type": "state", "session": "work", "state": "working"}"""

    @Test fun snapshotAndSession() {
        assertEquals(0L, (KanalV1.parse(snapshot) as ChannelEvent.Snapshot).seq)
        val i = (KanalV1.parse(session) as ChannelEvent.InstanceChanged).instance
        assertEquals("work", i.name); assertEquals("claude", i.tool); assertEquals(RunState.IDLE, i.state)
        assertTrue(i.hasTerminal); assertFalse(i.channel)
    }

    @Test fun cardWithAllItsParts() {
        val c = (KanalV1.parse(choice) as ChannelEvent.CardOpened).card
        assertEquals("002b0871bc", c.id); assertEquals("Do you want to proceed?", c.title)
        assertEquals(listOf("Bash command", "rm -rf /tmp/build-cache", "Remove the build cache directory"), c.context)
        assertEquals(listOf("1", "2", "3"), c.options.map { it.id })
        assertEquals(listOf(OptionRole.ALLOW, OptionRole.ALLOW, OptionRole.DENY), c.options.map { it.role })
        assertTrue(c.allowCustom); assertFalse(c.multi); assertTrue(c.fromTerminal)
    }

    @Test fun resolvedMessageAndState() {
        val r = KanalV1.parse(resolved) as ChannelEvent.CardResolved
        assertEquals("app", r.resolution.by); assertEquals(listOf("1"), r.resolution.selected); assertNull(r.resolution.custom)
        val m = KanalV1.parse(message) as ChannelEvent.Message
        assertEquals(Sender.USER, m.sender); assertEquals("hallo", m.text)
        assertEquals(RunState.WORKING, (KanalV1.parse(state) as ChannelEvent.StateChanged).state)
    }

    @Test fun unknownThingsAreSkippedNotFatal() {
        assertNull(KanalV1.parse("""{"v":1,"seq":9,"type":"something_new","x":1}"""))
        assertNull(KanalV1.parse("not json"))
        assertNull(KanalV1.parse("""{"v":2,"seq":9,"type":"message","session":"a","id":"1","role":"user","text":"x"}"""))
        assertNull(KanalV1.parse("""{"v":1,"type":"message","session":"a"}""")) // field missing
    }

    @Test fun commandsAreWhatTheServiceAccepts() {
        val m = JSONObject(KanalV1.message("work", "Grüße \"ä\"\nzeile 2", "id1"))
        assertEquals(1, m.getInt("v")); assertEquals("message", m.getString("type")); assertEquals("Grüße \"ä\"\nzeile 2", m.getString("text")); assertEquals("id1", m.getString("id"))
        val c = JSONObject(KanalV1.choose("c1", listOf("1", "2"), null))
        assertEquals(2, c.getJSONArray("selected").length()); assertFalse(c.has("custom"))
        assertEquals("anders", JSONObject(KanalV1.choose("c1", emptyList(), "anders")).getString("custom"))
        assertEquals("work", JSONObject(KanalV1.stop("work")).getString("session"))
    }

    @Test fun senderOfAMessageAndProfileOfAnInstanceAreReadWhenTheServiceSendsThem() {
        val m = KanalV1.parse("""{"v":1,"seq":7,"ts":1.0,"type":"message","session":"w","id":"m","role":"user","text":"hi","sender":"HC-7F3A-91C2"}""") as ChannelEvent.Message
        assertEquals("HC-7F3A-91C2", m.senderId)
        assertNull((KanalV1.parse(message) as ChannelEvent.Message).senderId) // old service: no sender
        val i = (KanalV1.parse("""{"v":1,"seq":1,"type":"session","session":"work","tool":"claude","tmux":"hc-work","state":"idle","channel":true,"title":"Example app","description":"Builds the example","picture":"AQID"}""") as ChannelEvent.InstanceChanged).instance
        assertEquals("Example app", i.title); assertEquals("Builds the example", i.description); assertEquals(listOf<Byte>(1, 2, 3), i.picture!!.toList())
        assertNull((KanalV1.parse(session) as ChannelEvent.InstanceChanged).instance.title)
    }

    // --- 0.8.3: protocol 7b and 3.1
    private fun cardJson(extra: String) = """{"v":1,"type":"choice","seq":1,"card":"c","session":"s","kind":"x","title":"t","options":[{"id":"1","label":"a"}],"multi":false,"allow_custom":false$extra}"""

    @Test fun aCardIsActionableUnlessTheServiceSaysNotOrItCameOffTheScreen() {
        fun act(extra: String) = (KanalV1.parse(cardJson(extra)) as ChannelEvent.CardOpened).card.actionable
        assertTrue(act(",\"source\":\"permission\",\"actionable\":true")); assertTrue(act(",\"source\":\"hook\"")); assertTrue(act(",\"source\":\"channel\""))
        assertFalse(act(",\"source\":\"terminal\""))                       // an older service says nothing: a screen-read card only shows
        assertFalse(act(",\"source\":\"terminal\",\"actionable\":false")); assertFalse(act(",\"source\":\"hook\",\"actionable\":false"))
    }

    @Test fun approvalsAndTheStateReportCome() {
        fun inst(extra: String) = (KanalV1.parse("{\"v\":1,\"seq\":1,\"type\":\"session\",\"session\":\"s\",\"tool\":\"claude\",\"tmux\":\"hc-s\",\"state\":\"idle\",\"channel\":true$extra}") as ChannelEvent.InstanceChanged).instance
        assertEquals("relay", inst(",\"approvals\":\"relay\"").approvals); assertEquals("terminal", inst(",\"approvals\":\"terminal\"").approvals); assertNull(inst("").approvals); assertNull(inst(",\"approvals\":\"nonsense\"").approvals)
        assertFalse(inst("").stateKnown) // "idle" is how a session starts: nothing reported yet
        val w = (KanalV1.parse("""{"v":1,"type":"snapshot","seq":0,"sessions":[{"session":"s","tool":"claude","state":"waiting"}],"cards":[]}""") as ChannelEvent.Snapshot).instances.single()
        assertTrue(w.stateKnown)
    }

    @Test fun aNoticeEventIsParsed() {
        val n = KanalV1.parse("""{"v":1,"seq":9,"ts":1.0,"type":"notice","session":"s","code":"no_hook_state","text":"Claude meldet noch keinen Status"}""") as ChannelEvent.Notice
        assertEquals("s", n.session); assertEquals("no_hook_state", n.code); assertEquals("Claude meldet noch keinen Status", n.text); assertEquals(9L, n.seq)
    }

    @Test fun keysAreBuiltOnlyForTheTerminalViewAndOnlyFromTheAllowedList() {
        val o = JSONObject(KanalV1.key("work", listOf("Up", "Enter", "y", "3")))
        assertEquals("key", o.getString("type")); assertEquals("work", o.getString("session")); assertTrue(o.getBoolean("terminal_view")); assertEquals(4, o.getJSONArray("keys").length())
        for (bad in listOf(emptyList(), listOf("F5"), listOf("rm"), List(11) { "Up" }, listOf("Up", "ctrl-d"))) try { KanalV1.key("work", bad); org.junit.Assert.fail("accepted $bad") } catch (_: IllegalArgumentException) { }
    }

    @Test fun theBodiesOfMessageChooseAndStopNeverCarryKeys() { for (b in listOf(KanalV1.message("s", "hi", "1"), KanalV1.choose("c", listOf("1"), null), KanalV1.stop("s"))) { assertFalse(b, JSONObject(b).has("keys")); assertFalse(b, JSONObject(b).has("terminal_view")) } }

    // --- 0.8.3 e2e findings
    @Test fun anEndedSessionIsToldByItsStateInASessionEventAndInAStateEvent() {
        val i = (KanalV1.parse("""{"v":1,"seq":1,"type":"session","session":"s","tool":"claude","state":"ended","channel":false,"cwd":"/home/u/bot"}""") as ChannelEvent.InstanceChanged).instance
        assertEquals(RunState.ENDED, i.state); assertEquals("/home/u/bot", i.cwd); assertTrue(i.stateKnown)
        assertEquals(RunState.ENDED, (KanalV1.parse("""{"v":1,"seq":2,"type":"state","session":"s","state":"ended"}""") as ChannelEvent.StateChanged).state)
        assertNull((KanalV1.parse("""{"v":1,"seq":3,"type":"session","session":"s","tool":"claude","state":"idle","cwd":"relativ"}""") as ChannelEvent.InstanceChanged).instance.cwd) // only an absolute folder
    }

    @Test fun aRefusedFileComesAsANoticeOrAsAnEventOfItsOwn() {
        val a = KanalV1.parse("""{"v":1,"seq":4,"ts":7.5,"type":"notice","session":"s","code":"file_refused","text":"x"}""") as ChannelEvent.Notice
        assertEquals("file_refused", a.code); assertEquals(7.5, a.ts, 0.0)
        // PROTOKOLL.md 3: an event of its own with session, code and reason (never a path)
        val b = KanalV1.parse("""{"v":1,"seq":5,"ts":8.0,"type":"file_refused","session":"s","code":"workdir_refused","reason":"workdir_secret_folder"}""") as ChannelEvent.Notice
        assertEquals("workdir_refused", b.code); assertEquals("workdir_secret_folder", b.reason); assertEquals("s", b.session); assertEquals(8.0, b.ts, 0.0)
        assertEquals("file_refused", (KanalV1.parse("""{"v":1,"seq":6,"type":"file_refused","session":"s","reason":"secret_name"}""") as ChannelEvent.Notice).code) // an older line without a code
    }
}
