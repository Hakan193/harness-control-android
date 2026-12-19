package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.crypto.KeyGenerator

/**
 * Package B on the app side: the reply of a session without a channel arrives in `done` (Codex), the subagent counter, first-start cards and the
 * secret request card. The JSON lines follow server/PROTOKOLL.md 3, 3.1, 7e to 7g (made by the service's own tests, not recorded from a real Codex).
 */
class PaketBTest {
    private fun inst(name: String = "cx", channel: Boolean = false, tool: String = "codex") = Instance(name, tool, RunState.WORKING, channel, true)
    private fun user(seq: Long, id: String, text: String, s: String = "cx") = ChannelEvent.Message(seq, 100.0 + seq, s, id, Sender.USER, text)
    private fun done(seq: Long, text: String, s: String = "cx") = ChannelEvent.Done(seq, s, text, 200.0 + seq)
    private fun run(vararg e: ChannelEvent) = e.fold(ChatState()) { s, ev -> s.apply(ev) }
    private val texts = { s: ChatState, session: String -> s.items(session).filterIsInstance<TextItem>().map { it.sender to it.text } }

    // --- the answer of Codex is a bubble
    @Test fun doneWithoutAChannelIsTheReplyBubble() {
        val s = run(ChannelEvent.InstanceChanged(1, inst()), user(2, "u1", "hallo"), done(3, "Fertig, Größe 5 ä"))
        assertEquals(listOf(Sender.USER to "hallo", Sender.ASSISTANT to "Fertig, Größe 5 ä"), texts(s, "cx"))
        val b = s.items("cx").last() as TextItem
        assertEquals("d:cx:3", b.id); assertEquals(203.0, b.ts, 0.0)
    }

    @Test fun theReplayAfterAReconnectDoesNotDoubleIt() {
        val s = run(ChannelEvent.InstanceChanged(1, inst()), done(3, "A"), done(3, "A"), ChannelEvent.Snapshot(9, listOf(inst()), emptyList()), done(3, "A"))
        assertEquals(1, s.items("cx").size)
    }

    @Test fun withAChannelDoneIsOnlyASummaryOfTheSameTurn() {
        val s = run(ChannelEvent.InstanceChanged(1, inst(channel = true, tool = "claude")), done(3, "Zusammenfassung"))
        assertTrue(s.items("cx").isEmpty())
    }

    @Test fun noBubbleForAnUnknownSessionAnEmptyTextOrWhatTheChatEndsWith() {
        assertTrue(run(done(1, "x")).items("cx").isEmpty())
        assertTrue(run(ChannelEvent.InstanceChanged(1, inst()), done(2, "  \n")).items("cx").isEmpty())
        val same = run(ChannelEvent.InstanceChanged(1, inst()), ChannelEvent.Message(2, 1.0, "cx", "m1", Sender.ASSISTANT, "OK"), done(3, "OK"))
        assertEquals(1, same.items("cx").size)
    }

    @Test fun theSameAnswerTwiceInTwoTurnsIsTwoBubbles() {
        val s = run(ChannelEvent.InstanceChanged(1, inst()), user(2, "u1", "sag OK"), done(3, "OK"), user(4, "u2", "nochmal"), done(5, "OK"))
        assertEquals(listOf("u1", "d:cx:3", "u2", "d:cx:5"), s.items("cx").map { it.id })
    }

    @Test fun aNewBubbleNotifiesLikeAReplyAndAReplayDoesNot() {
        val before = run(ChannelEvent.InstanceChanged(1, inst()))
        assertEquals(NoticeKind.REPLY, before.doneNotice(done(2, "x"))!!.kind)
        assertNull(before.apply(done(2, "x")).doneNotice(done(2, "x")))
        assertNull(run(ChannelEvent.InstanceChanged(1, inst(channel = true))).doneNotice(done(2, "x")))
        assertNull(before.doneNotice(ChannelEvent.StateChanged(3, "cx", RunState.DONE)))
    }

    private val chat: ServerChat
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val notices = mutableListOf<Notice>()
    init {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-pb").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("none")) }, notify = { notices += it })
    }
    @After fun end() { scope.cancel() }

    @Test fun theChatSavesTheBubbleAndNotifiesOnce() {
        chat.handle(ChannelEvent.InstanceChanged(1, inst()))
        chat.handle(done(2, "Antwort von Codex")); chat.handle(done(2, "Antwort von Codex"))
        assertEquals(listOf(Sender.ASSISTANT to "Antwort von Codex"), texts(chat.state, "cx"))
        assertEquals(1, notices.size); assertEquals(NoticeKind.REPLY, notices[0].kind)
    }

    // --- the wire format
    @Test fun doneCarriesItsTimeAndTheSummary() {
        val d = KanalV1.parse("""{"v":1,"seq":4,"ts":1797153603.5,"type":"done","session":"cx","summary":"ganze Antwort"}""") as ChannelEvent.Done
        assertEquals("ganze Antwort", d.summary); assertEquals(1797153603.5, d.ts, 0.0)
    }

    @Test fun theSubagentCounterComesInSessionAndStateEvents() {
        val i = (KanalV1.parse("""{"v":1,"seq":1,"type":"session","session":"cx","tool":"codex","tmux":"hc-cx","cwd":null,"state":"done","channel":false,"approvals":"terminal","subagents":2}""") as ChannelEvent.InstanceChanged).instance
        assertEquals(2, i.subagents)
        val st = KanalV1.parse("""{"v":1,"seq":2,"type":"state","session":"cx","state":"done","subagents":3}""") as ChannelEvent.StateChanged
        assertEquals(3, st.subagents)
        val s = run(ChannelEvent.InstanceChanged(1, i), st)
        assertEquals(3, s.instances.getValue("cx").subagents)
        assertEquals(Why.WAITS_FOR_SUBAGENTS, trafficOf(ChatStatus.Online, s.instances["cx"], 0).why)
        val none = s.apply(KanalV1.parse("""{"v":1,"seq":3,"type":"state","session":"cx","state":"done","subagents":0}""")!!)
        assertEquals(Why.WAITS_FOR_YOU, trafficOf(ChatStatus.Online, none.instances["cx"], 0).why)
    }

    @Test fun aFirstStartCardIsDisplayOnly() {
        val c = (KanalV1.parse("""{"v":1,"seq":5,"ts":1.0,"type":"choice","card":"f1","session":"cx","source":"terminal","kind":"first_start","title":"WARNING: Loading development channels","context":["x"],"options":[{"id":"1","label":"I am using this for local development","role":"","checked":false}],"multi":false,"allow_custom":false,"actionable":false,"custom_option":""}""") as ChannelEvent.CardOpened).card
        assertEquals("first_start", c.kind); assertFalse(c.actionable); assertTrue(c.fromTerminal); assertNull(c.secret)
    }

    @Test fun aSecretRequestCardCarriesWhatToWriteWhere() {
        val line = """{"v":1,"seq":6,"ts":1.0,"type":"choice","card":"s1","session":"s","source":"secret","kind":"secret","title":"Write STRIPE_KEY to .env?","context":["Zahlungen","Datei: /srv/app/.env"],"options":[{"id":"allow","label":"Erlauben","role":"allow","checked":false},{"id":"deny","label":"Ablehnen","role":"deny","checked":false}],"multi":false,"allow_custom":false,"actionable":true,"custom_option":"","secret":{"request":"r1","name":"STRIPE_KEY","target":"/srv/app/.env"}}"""
        val c = (KanalV1.parse(line) as ChannelEvent.CardOpened).card
        assertTrue(c.actionable); assertFalse(c.fromTerminal)
        assertEquals("r1", c.secret!!.request); assertEquals("STRIPE_KEY", c.secret!!.name); assertEquals("/srv/app/.env", c.secret!!.target)
        assertEquals(listOf("allow", "deny"), c.options.map { it.id })
        // a secret object that is not whole is no secret card data
        assertNull((KanalV1.parse(line.replace("\"target\":\"/srv/app/.env\"", "\"x\":1")) as ChannelEvent.CardOpened).card.secret)
    }

    @Test fun theSecretResultCommandNamesTheCardAndTheOutcomeOnly() {
        val o = JSONObject(KanalV1.secretResult("s1", "ok"))
        assertEquals(setOf("v", "type", "card", "status"), o.keys().asSequence().toSet())
        assertEquals("secret_result", o.getString("type")); assertEquals("s1", o.getString("card")); assertEquals("ok", o.getString("status"))
        for (st in SECRET_STATUSES) assertNotNull(KanalV1.secretResult("c", st))
        for (bad in listOf("denied", "timeout", "", "ok\",\"value\":\"x")) assertTrue(bad, runCatching { KanalV1.secretResult("c", bad) }.isFailure)
    }

    @Test fun withoutAConnectionTheSecretResultIsOffline() = kotlinx.coroutines.runBlocking {
        val c = Card("s1", "s", "secret", "t", emptyList(), emptyList(), false, false, false, true, SecretAsk("r", "A", "/x/.env"))
        assertEquals(CardProblem.OFFLINE, chat.reportSecret(c, "ok"))
    }
}
