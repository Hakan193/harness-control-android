package io.harnesscontrol.app

import io.harnesscontrol.app.chat.ChannelClient
import io.harnesscontrol.app.chat.ChannelEvent
import io.harnesscontrol.app.chat.ChatState
import io.harnesscontrol.app.chat.Instance
import io.harnesscontrol.app.chat.KanalV1
import io.harnesscontrol.app.chat.NoticeKind
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.noChannelBannerShown
import io.harnesscontrol.app.chat.noticeFor
import io.harnesscontrol.app.core.SmartPaste
import io.harnesscontrol.app.overview.SessionState
import io.harnesscontrol.app.overview.lineState
import io.harnesscontrol.app.quick.COMPACT
import io.harnesscontrol.app.quick.sendCommand
import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.parseResumeList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import kotlin.concurrent.thread

/** the app side of the findings of the end-to-end run on the emulator (emulator run). */
class F21612Test {
    private val main = File("src/main")
    private fun src(rel: String) = File(main, "java/io/harnesscontrol/app/$rel").readText()
    private fun res(rel: String) = File(main, "res/$rel").readText()
    private fun str(dir: String, file: String, name: String) = Regex("""<string name="$name"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).find(res("$dir/$file"))!!.groupValues[1]

    // ---- "/compact senden" in the context dialog goes the way of the commands list (typed into the terminal), not as a chat message
    @Test fun theContextDialogTypesCompactIntoTheTerminalLikeTheCommandsList() {
        val bar = src("ui/ContextBar.kt")
        assertFalse("a chat message: Claude only reads it as text", bar.contains("sendText(ref, \"/compact\")"))
        assertTrue(bar.contains("vm.sendQuick(ref, COMPACT)"))
        assertEquals("/compact", COMPACT.text); assertTrue(COMPACT.enter)
        val cmd = sendCommand("hc", "hc-work", COMPACT.text, COMPACT.enter, "q1")
        assertTrue(cmd.contains("paste-buffer -p") && cmd.contains("send-keys") && cmd.contains("Enter") && cmd.contains("/compact"))
    }

    // ---- a pre-command typed but not switched on does nothing: the field says so (grey) instead of looking active
    @Test fun theFieldOfThePreCommandIsOnlyEditableWhileItsSwitchIsOn() {
        assertTrue(Regex("""OutlinedTextField\(o\.pre, \{ o = o\.copy\(pre = it\) \}, enabled = o\.preOn,""").containsMatchIn(src("ui/StartDialog.kt")))
    }

    // ---- a text of the app reaches Claude Code as <channel ...>text</channel> in a meta line: that is the title of the conversation
    private fun line(json: String) = "U\t$json\n"
    private val meta = """{"type":"user","message":{"role":"user","content":"<system-reminder>\n<tools-used-before-summary>mcp__harness-control__channel</tools-used-before-summary>\n</system-reminder>"},"isMeta":true}"""
    private fun channel(text: String) = """{"type":"user","message":{"role":"user","content":"<channel source=\"harness-control\" chat_id=\"claude-a\" kind=\"message\" msg_id=\"adc6f7a6c1ce041\">\n$text\n</channel>"},"isMeta":true,"origin":{"kind":"channel","server":"harness-control"}}"""
    private val claude = HARNESSES.first { it.id == "claude" }
    private fun titleOf(vararg lines: String) = parseResumeList(claude, "S\tabcdef0123456789\t1797388912\t3000\t4\n" + lines.joinToString("") { line(it) }).single().first

    @Test fun theTitleOfAConversationThatRanThroughTheChannelIsTheTextOfTheApp() {
        assertEquals("Antworte nur mit dem Wort Pong", titleOf(meta, channel("Antworte nur mit dem Wort Pong")))
    }

    @Test fun aFileWithoutTextIsNoTitleAndTheNextMessageIs() {
        val file = """{"type":"user","message":{"role":"user","content":"<channel source=\"harness-control\" chat_id=\"claude-a\" kind=\"message\" attachment_name=\"a.txt\">\n(file)\n</channel>"},"isMeta":true,"origin":{"kind":"channel"}}"""
        assertEquals("Danach kam Text", titleOf(meta, file, channel("Danach kam Text")))
    }

    @Test fun aMetaLineThatIsNotFromTheChannelStaysNoTitle() {
        assertNull(titleOf(meta))
        assertEquals("Hallo", titleOf(meta, """{"type":"user","message":{"role":"user","content":"Hallo"},"origin":{"kind":"human"}}"""))
    }

    // ---- E12
    @Test fun theBannerWithoutChannelWaitsForTheFirstStartDialogsOfClaude() {
        val noChan = Instance("s", "claude", RunState.WAITING, channel = false, hasTerminal = true)
        assertTrue(noChannelBannerShown(true, false, false, true, noChan, openCards = 0))
        assertFalse("a dialog (login, trust this folder) is open: the channel is not loaded yet", noChannelBannerShown(true, false, false, true, noChan, openCards = 1))
        assertFalse(noChannelBannerShown(true, false, false, false, noChan, 0)) // grace time
        assertFalse(noChannelBannerShown(true, false, false, true, Instance("s", "claude", RunState.WAITING, channel = true, hasTerminal = true), 0))
        assertFalse(noChannelBannerShown(true, false, false, true, Instance("s", "codex", RunState.WAITING, channel = false, hasTerminal = true), 0))
    }

    @Test fun aRefusedWaitingMessageDoesNotSayNotSentTwice() {
        // the reason text (chat_not_sent_*) already begins with "Not sent." / "Nicht gesendet."
        assertEquals("%1${'$'}s", str("values", "strings_e.xml", "e_wait_refused")); assertEquals("%1${'$'}s", str("values-de", "strings_e.xml", "e_wait_refused"))
        assertTrue(str("values-de", "strings.xml", "chat_not_sent_refused").startsWith("Nicht gesendet"))
    }

    @Test fun anAddressTypedAsUserAtHostDoesNotMakeTheLoginUserAtUser() {
        assertEquals("203.0.113.7" to "dev", SmartPaste.addressAndUser("dev@203.0.113.7", "dev"))
        assertEquals("203.0.113.7" to "dev", SmartPaste.addressAndUser("dev@203.0.113.7", ""))
        assertEquals("host" to "me", SmartPaste.addressAndUser("me@host", "other"))
        assertEquals("host" to "dev", SmartPaste.addressAndUser("host", "dev"))
        assertEquals("dev@" to "x", SmartPaste.addressAndUser("dev@", "x"))
        assertEquals("@host" to "x", SmartPaste.addressAndUser("@host", "x"))
    }

    @Test fun theThirdWayOfAServerIsNotCalledTheSecondAddress() {
        assertFalse(str("values", "strings.xml", "reach_up_second").contains("second")); assertFalse(str("values-de", "strings.xml", "reach_up_second").contains("zweite"))
    }

    @Test fun theSessionListTakesTheStateFromTheChannelWhenItHasOne() {
        fun inst(state: RunState, known: Boolean) = Instance("s", "claude", state, channel = true, hasTerminal = true, stateKnown = known)
        assertEquals(SessionState.WAITING to true, lineState(inst(RunState.WAITING, true), null)) // was: "state unknown (estimated)"
        assertEquals(SessionState.WAITING to true, lineState(inst(RunState.IDLE, true), SessionState.UNKNOWN))
        assertEquals(SessionState.WAITING to true, lineState(inst(RunState.DONE, true), SessionState.WORKING))
        assertEquals(SessionState.WORKING to true, lineState(inst(RunState.WORKING, true), SessionState.UNKNOWN))
        assertEquals("no report yet: the guess, marked as one", SessionState.DONE to false, lineState(inst(RunState.WAITING, false), SessionState.DONE))
        assertEquals(SessionState.UNKNOWN to false, lineState(null, SessionState.UNKNOWN))
        assertEquals("an ended session is not 'waiting for you'", SessionState.DONE to false, lineState(inst(RunState.ENDED, true), SessionState.DONE))
    }

    // ---- coming back to the front, a link that died quietly is found at once (the service answers within the time or the connection is cut and replayed)
    @Test fun theServiceAnsweringThroughTheTunnelIsAlive() {
        val s = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) { s.accept().use { c -> val i = c.getInputStream(); val b = StringBuilder(); while (!b.endsWith("\r\n\r\n")) b.append(i.read().toChar()); c.getOutputStream().apply { write("HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray()); flush() } } }
        assertTrue(ChannelClient(s.localPort, "t").alive(2_000)); s.close()
    }

    @Test fun aServiceThatSaysNothingOrIsNotThereIsNotAlive() {
        val silent = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        val kept = mutableListOf<java.net.Socket>()
        thread(isDaemon = true) { kept += silent.accept() } // accepts, never answers: the tunnel is dead behind the door
        val t0 = System.nanoTime()
        assertFalse(ChannelClient(silent.localPort, "t").alive(400))
        assertTrue("it gave up at its time limit", (System.nanoTime() - t0) / 1_000_000 < 3_000)
        val gone = ServerSocket(0).use { it.localPort } // a port nobody listens on any more
        assertFalse(ChannelClient(gone, "t").alive(400))
        silent.close(); kept.forEach { it.close() }
    }

    @Test fun anAnswerOtherThan200IsNotAlive() {
        val s = ServerSocket(0, 1, java.net.InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) { s.accept().use { c -> val i = c.getInputStream(); val b = StringBuilder(); while (!b.endsWith("\r\n\r\n")) b.append(i.read().toChar()); c.getOutputStream().apply { write("HTTP/1.1 401 Unauthorized\r\nContent-Length: 0\r\n\r\n".toByteArray()); flush() } } }
        assertFalse(ChannelClient(s.localPort, "t").alive(2_000)); s.close()
    }

    // ---- the card of the screenshot (Read /etc/hostname) as the service sends it, handled while the app is in the background, gives a notification with buttons
    @Test fun aWaitingApprovalGivesANotificationWithYesAndNo() {
        val line = """{"v": 1, "seq": 12, "ts": 1797390754.2, "type": "choice", "card": "c-hostname", "session": "claude-a", "source": "permission", "kind": "permission", "title": "Allow Read?", "context": ["Read: /etc/hostname", "Read a file from the local filesystem."], "options": [{"id": "allow", "label": "Erlauben", "role": "allow", "checked": false}, {"id": "deny", "label": "Ablehnen", "role": "deny", "checked": false}], "multi": false, "allow_custom": false}"""
        val n = noticeFor(ChatState(), KanalV1.parse(line)!!)
        assertNotNull(n); assertEquals(NoticeKind.CHOICE, n!!.kind); assertEquals("claude-a", n.session); assertEquals("c-hostname", n.act?.cardId)
        // the replay of the same card after a reconnect is no second notification
        val after = ChatState().apply(KanalV1.parse(line)!!)
        assertNull(noticeFor(after, KanalV1.parse(line)!!))
    }
}
