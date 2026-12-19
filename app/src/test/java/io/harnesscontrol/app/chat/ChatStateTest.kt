package io.harnesscontrol.app.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatStateTest {
    private fun card(id: String, session: String = "work") = Card(id, session, "permission", "Proceed?", listOf("rm -rf x"), listOf(CardOption("1", "Yes", OptionRole.ALLOW), CardOption("2", "No", OptionRole.DENY)), false, true, false)
    private fun inst(name: String = "work", state: RunState = RunState.IDLE) = Instance(name, "claude", state, true, true)
    private fun msg(seq: Long, id: String, who: Sender, text: String, session: String = "work") = ChannelEvent.Message(seq, 100.0 + seq, session, id, who, text)
    private fun run(vararg e: ChannelEvent) = e.fold(ChatState()) { s, ev -> s.apply(ev) }

    @Test fun instancesAndStateFollowTheEvents() {
        val s = run(ChannelEvent.Snapshot(0, emptyList(), emptyList()), ChannelEvent.InstanceChanged(1, inst()), ChannelEvent.StateChanged(2, "work", RunState.WORKING))
        assertEquals(RunState.WORKING, s.instances.getValue("work").state)
        assertEquals(2L, s.lastSeq)
    }

    @Test fun messagesKeepTheirOrderAndTheSameIdTwiceIsOneMessage() {
        val s = run(msg(1, "a", Sender.USER, "hi"), msg(2, "b", Sender.ASSISTANT, "hallo"), msg(2, "b", Sender.ASSISTANT, "hallo"))
        assertEquals(listOf("a", "b"), s.items("work").map { it.id })
    }

    @Test fun cardOpensAndGetsItsAnswerAndStaysVisible() {
        val open = run(ChannelEvent.CardOpened(1, 100.0, card("c1")))
        assertEquals(1, open.openCards("work").size)
        val done = open.apply(ChannelEvent.CardResolved(2, "c1", "work", Resolution("app", listOf("1"), null)))
        assertEquals(0, done.openCards("work").size)
        assertEquals(listOf("1"), (done.items("work").single() as CardItem).resolution!!.selected)
    }

    @Test fun snapshotAfterAReconnectDoesNotDoubleACardAndClosesTheOnesAnsweredMeanwhile() {
        val s = run(ChannelEvent.CardOpened(1, 100.0, card("c1")), ChannelEvent.CardOpened(2, 101.0, card("c2")))
        val after = s.apply(ChannelEvent.Snapshot(9, listOf(inst()), listOf(card("c2"), card("c3"))))
        assertEquals(setOf("c2", "c3"), after.openCards("work").map { it.id }.toSet())
        assertEquals("unknown", ((after.items("work").first { it.id == "c1" }) as CardItem).resolution!!.by)
        assertEquals(3, after.items("work").size)
    }

    @Test fun aServerThatStartedOverTakesTheSequenceFromItsSnapshot() {
        val s = run(msg(40, "a", Sender.USER, "x")).apply(ChannelEvent.Snapshot(0, emptyList(), emptyList()))
        assertEquals(0L, s.lastSeq) // else Last-Event-ID 40 would hide the new server's events 1..40
    }

    @Test fun echoOfOwnTextKeepsTheAttachmentShownLocally() {
        val a = Attachment("plan.pdf", "/home/u/hc-dateien/work/plan.pdf", 10, Way.UP)
        val s = run().withLocal("work", TextItem("m1", 50.0, Sender.USER, "Datei: plan.pdf", a)).apply(msg(3, "m1", Sender.USER, "Datei: plan.pdf"))
        assertEquals(1, s.items("work").size)
        assertNotNull((s.items("work").single() as TextItem).attachment)
        assertEquals(50.0, s.items("work").single().ts, 0.0)
    }

    @Test fun resolvedCardOfUnknownIdChangesNothing() {
        val s = run(ChannelEvent.CardResolved(1, "zzz", "work", Resolution("app", listOf("1"), null)))
        assertTrue(s.items("work").isEmpty())
    }

    @Test fun aSnapshotIsTheWholeTruthAboutTheInstances() {
        val s = run(ChannelEvent.InstanceChanged(1, inst("old")), ChannelEvent.InstanceChanged(2, inst("kept"))).apply(ChannelEvent.Snapshot(5, listOf(inst("kept"), inst("new")), emptyList()))
        assertEquals(setOf("kept", "new"), s.instances.keys)
    }

    @Test fun onlyWhatChangedHasToBeSaved() {
        val a = run(msg(1, "a", Sender.USER, "x"), ChannelEvent.CardOpened(2, 1.0, card("c1")))
        val b = a.apply(msg(3, "b", Sender.ASSISTANT, "y")).apply(ChannelEvent.CardResolved(4, "c1", "work", Resolution("app", listOf("1"), null)))
        assertEquals(listOf("c1", "b"), b.changedSince(a).map { it.second.id })
        assertTrue(b.apply(msg(3, "b", Sender.ASSISTANT, "y")).changedSince(b).isEmpty()) // a replay saves nothing
        assertTrue(a.changedSince(a).isEmpty())
    }

    // --- notifications: only a reply and a new card
    @Test fun onlyReplyAndNewCardNotify() {
        val before = run(msg(1, "known", Sender.ASSISTANT, "alt"), ChannelEvent.CardOpened(2, 1.0, card("c1")))
        assertEquals(NoticeKind.REPLY, noticeFor(before, msg(3, "new", Sender.ASSISTANT, "x"))!!.kind)
        assertEquals(NoticeKind.CHOICE, noticeFor(before, ChannelEvent.CardOpened(4, 1.0, card("c9")))!!.kind)
        assertEquals(NoticeKind.CHOICE, noticeFor(before, ChannelEvent.Snapshot(5, emptyList(), listOf(card("c8"))))!!.kind)
        // never: replay, own echo, state, done, instance, answered card, terminal output (no event exists for it)
        assertNull(noticeFor(before, msg(3, "known", Sender.ASSISTANT, "alt")))
        assertNull(noticeFor(before, msg(3, "n2", Sender.USER, "echo")))
        assertNull(noticeFor(before, ChannelEvent.CardOpened(4, 1.0, card("c1"))))
        assertNull(noticeFor(before, ChannelEvent.Snapshot(5, emptyList(), listOf(card("c1")))))
        assertNull(noticeFor(before, ChannelEvent.StateChanged(6, "work", RunState.DONE)))
        assertNull(noticeFor(before, ChannelEvent.Done(7, "work", "fertig")))
        assertNull(noticeFor(before, ChannelEvent.InstanceChanged(8, inst())))
        assertNull(noticeFor(before, ChannelEvent.CardResolved(9, "c1", "work", Resolution("app", listOf("1"), null))))
    }

    // --- 0.8.3
    private fun inst(state: RunState, known: Boolean) = Instance("work", "claude", state, true, true, approvals = "relay", stateKnown = known)

    @Test fun aStateEventMakesTheStateKnownAndASessionEventDoesNotForgetIt() {
        var s = ChatState().apply(ChannelEvent.InstanceChanged(1, inst(RunState.IDLE, false)))
        assertFalse(s.instances.getValue("work").stateKnown)
        s = s.apply(ChannelEvent.StateChanged(2, "work", RunState.WORKING)); assertTrue(s.instances.getValue("work").stateKnown)
        s = s.apply(ChannelEvent.InstanceChanged(3, inst(RunState.IDLE, false))) // e.g. approvals changed: the session event says "idle" as a new session does
        assertTrue(s.instances.getValue("work").stateKnown); assertEquals("relay", s.instances.getValue("work").approvals)
    }

    @Test fun aNoticeChangesNothingInTheConversation() {
        val s = ChatState().apply(ChannelEvent.InstanceChanged(1, inst(RunState.IDLE, false)))
        val n = s.apply(ChannelEvent.Notice(2, "work", "no_hook_state", "x"))
        assertEquals(s.timeline, n.timeline); assertEquals(s.instances.keys, n.instances.keys); assertEquals(2L, n.lastSeq)
    }

    @Test fun aRefusedFileBecomesAHintInTheConversationOnceEvenWhenTheEventComesAgain() {
        val n = ChannelEvent.Notice(9, "work", "file_refused", "", 100.0, "secret_content")
        var s = ChatState().apply(n).apply(n) // the replay after a dropped connection
        val notes = s.items("work").filterIsInstance<NoteItem>(); assertEquals(1, notes.size); assertEquals("file_refused", notes[0].code); assertEquals("secret_content", notes[0].reason); assertEquals(100.0, notes[0].ts, 0.0)
        s = s.apply(ChannelEvent.Notice(10, "work", "no_hook_state", "x")); assertEquals(1, s.items("work").size) // the other notices are banners
        val back = ItemJson.decode(ItemJson.encode(notes[0])) as NoteItem; assertEquals(notes[0].id, back.id); assertEquals("file_refused", back.code); assertEquals("secret_content", back.reason)
    }

    @Test fun anEndedStateReachesTheInstance() {
        val s = ChatState().apply(ChannelEvent.InstanceChanged(1, inst(RunState.WAITING, true))).apply(ChannelEvent.StateChanged(2, "work", RunState.ENDED))
        assertEquals(RunState.ENDED, s.instances.getValue("work").state); assertEquals("relay", s.instances.getValue("work").approvals)
    }

    @Test fun everyCodeOfTheRefusalEventBecomesAHint() {
        for ((i, code) in listOf("file_refused", "workdir_refused", "quota").withIndex()) assertEquals(code, ChatState().apply(ChannelEvent.Notice(i.toLong(), "w", code, "", 1.0, "x")).items("w").filterIsInstance<NoteItem>().single().code)
    }
}
