package io.harnesscontrol.app.chat

import android.app.NotificationManager
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** dismissing, channels per kind, the group line. */
class NotifyRulesTest {
    // --- point 2: one channel per kind
    @Test fun everyKindHasItsOwnChannelAndNoneIsTheOldOne() {
        val ids = NoticeKind.values().map { NotifyRules.channelOf(it) }
        assertEquals(3, ids.toSet().size)
        assertFalse(NotifyRules.CHANNEL_OLD in ids)
    }

    @Test fun anApprovalIsLoudAReplyNormalAndDoneQuiet() {
        assertEquals(NotificationManager.IMPORTANCE_HIGH, NotifyRules.importanceOf(NoticeKind.CHOICE))
        assertEquals(NotificationManager.IMPORTANCE_DEFAULT, NotifyRules.importanceOf(NoticeKind.REPLY))
        assertEquals(NotificationManager.IMPORTANCE_LOW, NotifyRules.importanceOf(NoticeKind.DONE))
    }

    // --- point 1: the ids that a chat opened or a card answered takes away
    @Test fun theIdsOfOneSessionAreThreeAndDifferFromAnotherSession() {
        val a = NotifyRules.idsOf("s1", "work"); val b = NotifyRules.idsOf("s1", "other")
        assertEquals(3, a.toSet().size)
        assertEquals(emptySet<Int>(), a.toSet() intersect b.toSet())
        assertEquals(NotifyRules.idOf("s1", "work", NoticeKind.CHOICE), a[NoticeKind.CHOICE.ordinal])
    }

    @Test fun theIdIsTheOneTheNotifierAlwaysUsed() {
        assertEquals(("s1|work|" + NoticeKind.REPLY).hashCode(), NotifyRules.idOf("s1", "work", NoticeKind.REPLY))
    }

    private fun card(id: String) = CardItem(id, 1.0, Card(id, "work", "permission", "Allow Read?", emptyList(), emptyList(), false, false, false))

    @Test fun aCardStillOpenKeepsTheQuestionNotification() {
        assertTrue(NotifyRules.openCardLeft(listOf(card("a"), CardItem("b", 2.0, card("b").card, Resolution("app", listOf("allow"), null)))))
        assertFalse(NotifyRules.openCardLeft(listOf(CardItem("b", 2.0, card("b").card, Resolution("app", listOf("allow"), null)))))
        assertFalse(NotifyRules.openCardLeft(emptyList()))
    }

    @Test fun answeringTheLastOpenCardOfASessionDismissesItsQuestion() {
        val seen = mutableListOf<String>()
        val chat = chatWith { seen += it }
        chat.handle(ChannelEvent.CardOpened(1, 1.0, card("a").card)); chat.handle(ChannelEvent.CardOpened(2, 2.0, card("b").card))
        chat.handle(ChannelEvent.CardResolved(3, "a", "work", Resolution("app", listOf("allow"), null)))
        assertEquals(emptyList<String>(), seen) // "b" is still open
        chat.handle(ChannelEvent.CardResolved(4, "b", "work", Resolution("terminal", listOf("allow"), null)))
        assertEquals(listOf("work"), seen)
    }

    private val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default)
    @After fun end() { scope.cancel(); ChatHub.dismisser = null; ChatHub.foreground = false; ChatHub.viewing = null }
    private fun chatWith(onResolved: (String) -> Unit): ServerChat {
        val key = javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return ServerChat("x:22:u", "X", scope, HistoryStore(java.nio.file.Files.createTempDirectory("hc-nr").toFile(), AesGcmBox { key }), { io.harnesscontrol.app.ssh.SshConn.Opened(null, io.harnesscontrol.app.ssh.OpenResult.Failed("none")) }, onResolved = onResolved)
    }

    @Test fun openingTheChatInFrontDismissesItsNotificationsAndAChatBehindTheScreenWaits() {
        val got = mutableListOf<Pair<ChatRef, NoticeKind?>>()
        ChatHub.dismisser = { ref, kind -> got += ref to kind }
        val ref = ChatRef("s1", "work")
        ChatHub.viewing = ref                          // app not in front yet
        assertEquals(0, got.size)
        ChatHub.foreground = true                      // the user comes back to the app that still shows the chat
        assertEquals(listOf(ref to null), got)
        ChatHub.viewing = null; ChatHub.viewing = ChatRef("s1", "other")
        assertEquals(2, got.size); assertEquals("other", got[1].first.session)
    }

    @Test fun theListLooksAgainEachTimeTheAppComesToTheFront() {
        val t = ChatHub.frontTick
        ChatHub.foreground = true; assertEquals(t + 1, ChatHub.frontTick)
        ChatHub.foreground = false; assertEquals(t + 1, ChatHub.frontTick) // going away is no reason to look
    }

    // --- point 13: the group line
    @Test fun theSummaryComesFromTwoSessionsOn() {
        assertFalse(NotifyRules.summaryNeeded(0)); assertFalse(NotifyRules.summaryNeeded(1))
        assertTrue(NotifyRules.summaryNeeded(2)); assertTrue(NotifyRules.summaryNeeded(3))
    }

    @Test fun aSessionKeyNamesServerAndSession() {
        assertEquals("s1|work", NotifyRules.sessionKey("s1", "work"))
    }

    @Test fun theNoticeCarriesTheTextAndTheOptionsOfACard() {
        val m = ChannelEvent.Message(1, 1.0, "work", "m1", Sender.ASSISTANT, "Fertig, die Tests laufen")
        assertEquals("Fertig, die Tests laufen", noticeFor(ChatState(), m)!!.text)
        val n = noticeFor(ChatState(), ChannelEvent.CardOpened(2, 2.0, Card("a", "work", "permission", "Allow Read?", listOf("{\"file_path\":\"/a/b.kt\"}"), listOf(CardOption("1", "Ja"), CardOption("2", "Nein")), false, false, false)))!!
        assertEquals("Allow Read? {\"file_path\":\"/a/b.kt\"}", n.text); assertEquals(listOf("Ja", "Nein"), n.options)
        assertEquals("", Notice(NoticeKind.REPLY, "work").text)
    }
}
