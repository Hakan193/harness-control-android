package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.crypto.KeyGenerator

/** The chat engine without any connection (not started): what the screens rely on when the service says nothing or nothing is there. */
class ServerChatNoConnectionTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-nc").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("none")) })
    @After fun end() { scope.cancel() }

    private fun card(actionable: Boolean) = Card("c1", "s", "x", "t", emptyList(), listOf(CardOption("1", "a")), false, false, !actionable, actionable)
    private val answer = CardDraft.Answer(listOf("1"), null)

    @Test fun aDisplayCardIsNeverAnsweredFromTheChatEvenWithAConnectionMissing() = runBlocking {
        assertEquals(CardProblem.TERMINAL_ONLY, chat.answer(card(false), answer)); assertEquals(CardProblem.TERMINAL_ONLY, chat.problems["c1"])
        assertEquals("an answerable card without a connection is just offline", CardProblem.OFFLINE, chat.answer(card(true), answer))
    }

    @Test fun aNoticeStaysUntilTheSessionReportsAStateOrIsDone() {
        chat.handle(ChannelEvent.Notice(1, "s", "no_hook_state", "x")); assertEquals("no_hook_state", chat.notices["s"]!!.code)
        chat.handle(ChannelEvent.Notice(2, "t", "no_hook_state", "x")); chat.handle(ChannelEvent.StateChanged(3, "s", RunState.WORKING))
        assertNull(chat.notices["s"]); assertTrue("the notice of another session stays", chat.notices["t"] != null)
        chat.handle(ChannelEvent.Done(4, "t", "")); assertNull(chat.notices["t"])
    }

    @Test fun aRefusedFileIsAHintInTheChatAndNoBanner() {
        chat.handle(ChannelEvent.Notice(1, "s", "file_refused", "x", 5.0))
        assertNull(chat.notices["s"]); assertEquals(1, chat.state.items("s").filterIsInstance<NoteItem>().size)
        chat.handle(ChannelEvent.Notice(2, "s", "no_hook_state", "x")); assertEquals("no_hook_state", chat.notices["s"]!!.code)
    }
}
