package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import javax.crypto.KeyGenerator

/** The whole chat engine of one server against the real channel service: connect, instances, send, answer, drop and come back, history, notifications. */
class ServerChatIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private val token = System.getenv("HC_TEST_KANAL_TOKEN").orEmpty()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val dir = Files.createTempDirectory("hc-chat").toFile()
    private val notices = CopyOnWriteArrayList<Notice>()
    private var chat: ServerChat? = null
    private var helper: SshConn? = null // a second login to play the agent's side

    private suspend fun open() = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true })

    @Before fun setUp() = runBlocking {
        assumeTrue("no test server configured", host != null && token.isNotEmpty())
        helper = open().conn!!
        chat = ServerChat("test.example:22:$user", "Test", scope, HistoryStore(dir, AesGcmBox { key }), { open() }, { notices += it }, wait = { })
        chat!!.start()
    }

    @After fun tearDown() = runBlocking {
        chat?.stop()
        helper?.close()
        scope.cancel()
        Unit
    }

    private fun waitFor(what: String, secs: Long = 20, cond: () -> Boolean) {
        val end = System.nanoTime() + secs * 1_000_000_000
        while (System.nanoTime() < end) { if (cond()) return; Thread.sleep(50) }
        throw AssertionError("not reached: $what (status ${chat!!.status})")
    }

    private suspend fun agent(args: String) = helper!!.exec("python3 ~/fakeagent.py out $args", 30_000)!!.output

    private fun TextItemList(session: String) = chat!!.state.items(session).filterIsInstance<TextItem>()

    @Test fun connectsAndListsTheInstancesWithTheirState() {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.keys.containsAll(listOf("alpha", "beta")) }
        assertTrue(chat!!.state.instances.getValue("alpha").hasTerminal)
    }

    /** The file route against the real service (session "cwork" of the test container: a Claude stand-in with a channel shim): up, the echo, and the same bytes back down. */
    @Test fun aPictureGoesUpThroughTheChannelAndComesBackWithTheSameBytes() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cwork") }
        assumeTrue("the test service has no file route", chat!!.state.instances.getValue("cwork").channel)
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a) + ByteArray(5000) { (it % 200).toByte() }
        val out = chat!!.sendFile("cwork", BytesSource(bytes), "foto ${System.nanoTime()}.png", { _, _ -> "OLD-WAY" }, "image/png") { _, _ -> }
        assertTrue("sent: ${(out as? SendOutcome.Failed)?.reason}", out is SendOutcome.Sent)
        val att = (out as SendOutcome.Sent).item.attachment!!
        assertTrue("the service gave an id, it did not go the old way", att.fileId != null && att.isImage)
        Thread.sleep(1000)
        assertEquals("the echo of the upload found its entry: one, not two", 1, chat!!.state.items("cwork").count { it.id == "f:" + att.fileId })
        val got = chat!!.fetchFile(java.nio.file.Files.createTempDirectory("hc-files").toFile(), "cwork", att)
        assertTrue(got != null && bytes.contentEquals(got.readBytes()))
    }

    /** The test service has a limit of 1 MB per file (channel.json of the container): the app gets the code, the chat is told clearly, nothing goes the old way. */
    @Test fun aFileOverTheLimitIsRefusedWithItsCodeNotAsANetworkFailure() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cwork") }
        assumeTrue("the test service has no file route", chat!!.state.instances.getValue("cwork").channel)
        val out = chat!!.sendFile("cwork", BytesSource(ByteArray(3_000_000)), "zu-gross.bin", { _, _ -> "OLD-WAY" }, "application/octet-stream") { _, _ -> }
        assertEquals("refused:too_large", (out as SendOutcome.Failed).reason); assertEquals(FileRefusal.TOO_LARGE, fileRefusal(out.reason))
    }

    /** What Claude sends with `reply(files)` arrives as a message with files: its own entry, the picture comes down with the same bytes. */
    @Test fun aFileClaudeSendsArrivesAsAnEntryAndComesDownWithTheSameBytes() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cwork") }
        assumeTrue("the test service has no file route", chat!!.state.instances.getValue("cwork").channel)
        val name = "claude-${System.nanoTime() % 1_000_000}.txt"
        val text = "Bericht ${System.nanoTime()} äöü"
        helper!!.exec("cd ~/projekte/bot && printf '%s' '$text' > $name && SC=\$(tmux -L hc show-environment -t =hc-cwork HC_SECRET | cut -d= -f2) && PYTHONPATH=\$HOME/hc-server python3 ~/fakeshim.py say cwork \$SC files \$PWD/$name; rm -f $name", 30_000)
        waitFor("the entry of the file") { chat!!.state.items("cwork").any { it is TextItem && it.attachment?.name?.endsWith(".txt") == true && it.sender == Sender.ASSISTANT && it.attachment?.fileId != null && it.ts > 0 && it.id.startsWith("f:") && it.attachment!!.size == text.toByteArray().size.toLong() } }
        val att = chat!!.state.items("cwork").filterIsInstance<TextItem>().last { it.attachment?.size == text.toByteArray().size.toLong() && it.sender == Sender.ASSISTANT }.attachment!!
        val got = chat!!.fetchFile(java.nio.file.Files.createTempDirectory("hc-files").toFile(), "cwork", att)
        assertEquals(text, got!!.readText())
    }

    /** The service takes no empty file (400 bad_field) and at most 500 files per session (413 quota): a session of its own with a channel stand-in, so that the other tests keep their room. */
    @Test fun anEmptyUploadAndTheFivehundredAndFirstFileAreRefusedByTheRealService() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        val fresh = "cq" + (System.nanoTime() % 1_000_000)
        helper!!.exec("cd ~/projekte/bot && PYTHONPATH=\$HOME/hc-server python3 -m hcchannel.run -d --tool claude $fresh -- sh -c 'stty -icanon -echo; cat > /dev/null' && SC=\$(tmux -L hc show-environment -t =hc-$fresh HC_SECRET | cut -d= -f2) && (PYTHONPATH=\$HOME/hc-server setsid nohup python3 ~/fakeshim.py $fresh \$SC > /tmp/shim-$fresh.log 2>&1 < /dev/null &) ; sleep 2", 30_000)
        var door: io.harnesscontrol.app.preview.SecretDoor? = null
        try {
            waitFor("the new instance with its channel") { chat!!.state.instances[fresh]?.channel == true }
            door = chat!!.openPreview(ServerChat.SERVICE_PORT)!!
            val ch = ChannelClient(door!!.port, token, hostHeader = io.harnesscontrol.app.preview.previewHost(door!!.token, door!!.port))
            val empty = ch.upload(fresh, BytesSource(ByteArray(0)), "leer.txt", "text/plain")
            assertEquals("bad_field", empty.error); assertEquals(400, empty.status)
            var last: UploadResult? = null
            for (i in 1..501) { last = ch.upload(fresh, BytesSource("x$i".toByteArray()), "f$i.txt", "text/plain"); if (!last.ok) break }
            assertEquals("quota", last!!.error); assertEquals(413, last.status)
        } finally { door?.close(); helper!!.exec("pkill -f 'fakeshim.py $fresh'; tmux -L hc kill-session -t =hc-$fresh; rm -rf ~/.local/share/harness-control/inbox/$fresh", 30_000) }
    }

    /** Claude tries to send a file with a secret's name: the service refuses and says so with an event of its own (code and reason, no path); the chat shows a hint. */
    @Test fun aRefusedFileOfClaudeBecomesAHintWithItsReasonAndNoPath() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cwork") }
        assumeTrue("the test service has no file route", chat!!.state.instances.getValue("cwork").channel)
        val name = "id_rsa_${System.nanoTime() % 1_000_000}"
        val before = chat!!.state.items("cwork").count { it is NoteItem }
        val out = helper!!.exec("cd ~/projekte/bot && echo geheim > $name && SC=\$(tmux -L hc show-environment -t =hc-cwork HC_SECRET | cut -d= -f2) && PYTHONPATH=\$HOME/hc-server python3 ~/fakeshim.py say cwork \$SC files \$PWD/$name; rm -f $name", 30_000)!!.output
        assertTrue(out, out.contains("file_refused"))
        waitFor("the hint") { chat!!.state.items("cwork").count { it is NoteItem } > before }
        val note = chat!!.state.items("cwork").filterIsInstance<NoteItem>().last()
        assertEquals("file_refused", note.code); assertEquals("secret_name", note.reason); assertEquals(RefusedWhy.SECRET, refusedWhy(note.code, note.reason))
        assertTrue("no path in what the app keeps", !ItemJson.encode(note).toString().contains(name))
    }

    @Test fun aSessionWithoutItsChannelRefusesTheFileAndIsNotRetriedTheOldWay() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cnochan") }
        assumeTrue("the test service has no file route", chat!!.state.instances.getValue("cnochan").tool == "claude")
        val out = chat!!.sendFile("cnochan", BytesSource(ByteArray(10)), "x.png", { _, _ -> "OLD-WAY" }, "image/png") { _, _ -> }
        assertEquals("refused:no_channel", (out as SendOutcome.Failed).reason)
    }

    /** Claude that has reported nothing yet: the service refuses the text (no_hook_state) and sends a notice; the app shows it as a banner until Claude reports a state. A busy Claude is a quiet refusal. */
    @Test fun aClaudeWithoutAStatusGivesTheNoticeAndABusyOneARefusalThatKeepsTheDraft() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("cnochan") }
        val fresh = "cf" + (System.nanoTime() % 1_000_000) // a new Claude stand-in each run: "nothing reported yet" is only true once
        helper!!.exec("cd ~/projekte/bot && PYTHONPATH=\$HOME/hc-server python3 -m hcchannel.run -d --tool claude $fresh -- sh -c 'stty -icanon -echo; cat > /dev/null'", 30_000)
        try {
            waitFor("the new instance") { chat!!.state.instances.containsKey(fresh) }
            val out = chat!!.sendText(fresh, "hallo") { _, _ -> "LONG" }
            assertEquals("refused:no_hook_state", (out as SendOutcome.Failed).reason); assertEquals(SendNote.HOOKS, sendNote(out.reason))
            waitFor("the notice") { chat!!.notices[fresh]?.code == "no_hook_state" }
            assertTrue(TextItemList(fresh).none { it.text == "hallo" }) // nothing was put in the conversation: it was not sent
            // Claude reports a state (a prompt was submitted): the cause is gone and so is the banner
            helper!!.exec("SC=\$(tmux -L hc show-environment -t =hc-$fresh HC_SECRET | cut -d= -f2); echo '{\"hook_event_name\":\"UserPromptSubmit\"}' | HC_SESSION=$fresh HC_SECRET=\$SC PYTHONPATH=\$HOME/hc-server python3 -m hcchannel.hook claude", 30_000)
            waitFor("the banner is gone") { chat!!.notices[fresh] == null }
            waitFor("the state is known") { chat!!.state.instances.getValue(fresh).stateKnown }
        } finally { helper!!.exec("tmux -L hc kill-session -t =hc-$fresh", 30_000) }
        // a Claude that is ready but whose terminal is not at an empty prompt (stand-in without a prompt): busy, quietly
        val busy = chat!!.sendText("cnochan", "noch eins") { _, _ -> "LONG" }
        assertEquals(SendNote.BUSY, sendNote((busy as SendOutcome.Failed).reason))
    }

    /** The service's SessionEnd: state "ended" reaches the instance (red "Sitzung beendet"), and a text sent anyway is answered with session_ended, which the app tells quietly. */
    @Test fun anEndedSessionIsShownAsEndedAndTextToItIsRefusedWithItsCode() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        val gone = "ce" + (System.nanoTime() % 1_000_000)
        helper!!.exec("cd ~/projekte/bot && PYTHONPATH=\$HOME/hc-server python3 -m hcchannel.run -d --tool claude $gone -- sh -c 'stty -icanon -echo; cat > /dev/null'", 30_000)
        try {
            waitFor("the new instance") { chat!!.state.instances.containsKey(gone) }
            helper!!.exec("SC=\$(tmux -L hc show-environment -t =hc-$gone HC_SECRET | cut -d= -f2); echo '{\"hook_event_name\":\"SessionEnd\",\"reason\":\"prompt_input_exit\"}' | HC_SESSION=$gone HC_SECRET=\$SC PYTHONPATH=\$HOME/hc-server python3 -m hcchannel.hook claude", 30_000)
            waitFor("ended") { chat!!.state.instances[gone]?.state == RunState.ENDED }
            assertEquals(Why.ENDED, trafficOf(ChatStatus.Online, chat!!.state.instances[gone], 0).why)
            val out = chat!!.sendText(gone, "hallo?") { _, _ -> "LONG" }
            assertEquals("refused:session_ended", (out as SendOutcome.Failed).reason); assertEquals(SendNote.ENDED, sendNote(out.reason))
        } finally { helper!!.exec("tmux -L hc kill-session -t =hc-$gone", 30_000) }
    }

    @Test fun sentTextIsShownEchoedOnceAndSavedEncrypted() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        val text = "Test ${System.nanoTime()} äöü €"
        val out = chat!!.sendText("alpha", text) { p, n -> "LONG $n $p" }
        assertTrue(out is SendOutcome.Sent)
        Thread.sleep(1000) // the echo of the service arrives
        assertEquals(1, TextItemList("alpha").count { it.text == text })
        val raw = dir.listFiles()!!.joinToString { it.readBytes().toString(Charsets.ISO_8859_1) }
        assertFalse("the text must not be readable on disk", raw.contains(text.substring(0, 12)))
        val again = HistoryStore(dir, AesGcmBox { key }).loadAll().values.flatten().filterIsInstance<TextItem>()
        assertEquals(1, again.count { it.text == text })
    }

    @Test fun replyAndCardNotifyAnswerWorksAndNothingElseNotifies() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("alpha") }
        val before = notices.size
        val tag = "R${System.nanoTime()}"
        agent("alpha reply $tag")
        waitFor("reply arrived") { TextItemList("alpha").any { it.text == tag } }
        assertEquals(listOf(NoticeKind.REPLY), notices.drop(before).map { it.kind })
        agent("alpha state working"); agent("alpha done fertig"); agent("alpha state idle")
        // terminal output of an instance: typed into its screen, shows there, and is no event at all
        helper!!.exec("tmux -L hc send-keys -t =hc-beta: 'terminal output ${System.nanoTime()}' Enter")
        Thread.sleep(1500)
        assertEquals("only the reply notified", 1, notices.size - before)
        val q = "Weiter${System.nanoTime()}?" // other cards may be open on the service from earlier use: find ours by its question
        agent("alpha ask '$q' Ja Nein")
        waitFor("card") { chat!!.state.openCards("alpha").any { it.card.title == q } }
        assertEquals(listOf(NoticeKind.REPLY, NoticeKind.CHOICE), notices.drop(before).map { it.kind })
        val card = chat!!.state.openCards("alpha").first { it.card.title == q }.card
        assertEquals(null, chat!!.answer(card, CardDraft(card).pick("1")))
        waitFor("card answered") { chat!!.state.openCards("alpha").none { it.card.title == q } }
        val item = chat!!.state.items("alpha").filterIsInstance<CardItem>().first { it.id == card.id }
        assertEquals(listOf("Ja"), answeredLabels(item.card, item.resolution!!))
        assertEquals(CardProblem.ALREADY_ANSWERED, chat!!.answer(card, CardDraft(card).pick("2")))
        assertEquals(2, notices.size - before)
    }

    @Test fun afterADropItComesBackWithWhatWasMissedAndNothingTwice() = runBlocking {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        waitFor("instances") { chat!!.state.instances.containsKey("alpha") }
        val a = "A${System.nanoTime()}"; val b = "B${System.nanoTime()}"
        agent("alpha reply $a")
        waitFor("first reply") { TextItemList("alpha").any { it.text == a } }
        val seen = chat!!.state.lastSeq
        chat!!.dropConnection()
        agent("alpha reply $b") // arrives while the app is away
        waitFor("back online with the missed reply") { TextItemList("alpha").any { it.text == b } }
        waitFor("online again") { chat!!.status == ChatStatus.Online }
        assertTrue(chat!!.state.lastSeq > seen)
        assertEquals(1, TextItemList("alpha").count { it.text == a })
        assertEquals(1, TextItemList("alpha").count { it.text == b })
        assertEquals("each of the two replies notified once", 2, notices.count { it.kind == NoticeKind.REPLY })
    }

    /** Found on the emulator: the screen sends from its own thread, and Android forbids network use there. Sending must move to a background thread itself. */
    @Test fun sendingNeverRunsOnTheCallersThread() = runBlocking(kotlinx.coroutines.newSingleThreadContext("screen-thread")) {
        waitFor("online") { chat!!.status == ChatStatus.Online }
        val where = mutableListOf<String>()
        chat!!.sendText("alpha", "x".repeat(ChatSend.MAX_MESSAGE_CHARS + 5)) { _, _ -> where += Thread.currentThread().name; "note" }
        chat!!.sendFile("alpha", BytesSource("abc".toByteArray()), "t.txt", { _, _ -> where += Thread.currentThread().name; "note" }) { _, _ -> where += Thread.currentThread().name }
        assertTrue("both ran: $where", where.size >= 2)
        assertTrue("ran on the caller's thread: $where", where.none { it.startsWith("screen-thread") })
    }

    private fun other(tokenCommand: String) = ServerChat("x:22:$user", "Other", scope, HistoryStore(dir, AesGcmBox { key }), { open() }, wait = { }, tokenCommand = tokenCommand)

    @Test fun aServerWithoutTheServiceIsToldSoAndNotRetriedForever() = runBlocking {
        val c = other("exit 3")
        c.start()
        waitFor("no service") { c.status == ChatStatus.NoService }
        waitFor("loop ended") { !c.active }
    }

    @Test fun aTokenTheServiceRefusesIsNoServiceToo() = runBlocking {
        val c = other("echo ${"x".repeat(40)}")
        c.start()
        waitFor("refused") { c.status == ChatStatus.NoService }
        waitFor("loop ended") { !c.active }
    }
}
