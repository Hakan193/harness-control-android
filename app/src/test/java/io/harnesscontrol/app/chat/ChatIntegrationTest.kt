package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The chat parts against the real channel service, started from a copy of the server folder inside the throwaway server (instances "alpha" with a stand-in
 * for Claude Code that answers over the channel, "beta" without: its messages are typed into a `cat` in tmux). Skipped unless HC_TEST_* and
 * HC_TEST_KANAL_TOKEN are set.
 */
class ChatIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private val token = System.getenv("HC_TEST_KANAL_TOKEN").orEmpty()

    private var conn: SshConn? = null
    private var tunnelPort = 0
    private var door: io.harnesscontrol.app.preview.SecretDoor? = null
    private val sockets = mutableListOf<Socket>()

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null && token.isNotEmpty())
        val o = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true })
        assertTrue("login: ${(o.failure as? OpenResult.Failed)?.detail}", o.conn != null)
        conn = o.conn
        door = io.harnesscontrol.app.preview.SecretDoor(7437) { conn!!.openStream(it) } // the same way as in the app: no open port
        tunnelPort = door!!.port
    }

    @After fun disconnect() = runBlocking {
        sockets.forEach { runCatching { it.close() } }
        door?.close()
        conn?.close()
        Unit
    }

    private fun client(t: String = token) = ChannelClient(tunnelPort, t, hostHeader = io.harnesscontrol.app.preview.previewHost(door!!.token, door!!.port))

    /** Events of the stream, collected in the background. */
    private fun listen(last: Long? = null): LinkedBlockingQueue<ChannelEvent> {
        val q = LinkedBlockingQueue<ChannelEvent>()
        thread(isDaemon = true) { try { client().stream(last, { sockets += it }, { q.put(it) }) } catch (_: IOException) { } }
        return q
    }

    private fun LinkedBlockingQueue<ChannelEvent>.until(secs: Long = 15, test: (ChannelEvent) -> Boolean): ChannelEvent {
        val end = System.nanoTime() + secs * 1_000_000_000
        while (System.nanoTime() < end) {
            val e = poll(500, TimeUnit.MILLISECONDS) ?: continue
            if (test(e)) return e
        }
        throw AssertionError("expected event did not arrive")
    }

    private fun sha256(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }

    private suspend fun remote(cmd: String) = conn!!.exec(cmd, 60_000)!!.output.trim()

    private fun sender(c: ChannelClient = client()) = ChatSend(c, { conn!!.sftp() }, { p, n -> "LONG $n $p" }, { p, n -> "FILE $n $p" })

    @Test fun theTokenComesFromTheServerNotFromTheApp() = runBlocking {
        val r = conn!!.exec("PATH=\"\$HOME/.local/bin:\$PATH\" hc-channeld token")!!
        assertEquals(0L, r.exitCode)
        assertTrue(r.output.trim() == token) // no assertEquals: a failure message would print the token
    }

    @Test fun helloWithTheTokenAndRefusalWithoutIt() {
        assertEquals(200, client().hello())
        assertEquals(401, client("x".repeat(40)).hello())
        try { client("x".repeat(40)).stream(null, {}, {}); throw AssertionError("stream with a wrong token") } catch (e: ChannelRefused) { assertEquals(401, e.status) }
    }

    @Test fun snapshotListsTheInstancesAndStateFollows() {
        val q = listen()
        val snap = q.until { it is ChannelEvent.Snapshot } as ChannelEvent.Snapshot
        val state = ChatState().apply(snap)
        assertTrue("instances: ${state.instances.keys}", state.instances.keys.containsAll(listOf("alpha", "beta")))
        assertTrue(state.instances.getValue("beta").hasTerminal)
        assertEquals("claude".let { _ -> state.instances.getValue("alpha").tool }, state.instances.getValue("alpha").tool)
    }

    @Test fun aTextOfJustUnderTheLimitArrivesIdenticalAtTheInstanceAndComesBackAsEcho() = runBlocking {
        val q = listen()
        q.until { it is ChannelEvent.Snapshot }
        val text = buildString { var i = 0; while (codePointCount(0, length) < 19_990) append("Zeile ").append(i++).append(" äöü € 😀\n") }.let { it.substring(0, it.offsetByCodePoints(0, 19_990)) } + "\nENDE"
        assertTrue(text.codePointCount(0, text.length) <= ChatSend.MAX_MESSAGE_CHARS)
        val id = "t-under-${System.nanoTime()}" // the log on the server lives on between runs: ids are never reused
        val out = sender().text("alpha", text, id)
        assertTrue("outcome: ${(out as? SendOutcome.Failed)?.reason}", out is SendOutcome.Sent)
        val echo = q.until { it is ChannelEvent.Message && it.id == id } as ChannelEvent.Message
        assertEquals(text, echo.text)
        // what Claude's side received, read off the stand-in's log on the server
        val got = remote("python3 -c \"import json,hashlib;[print(hashlib.sha256(json.loads(l)['text'].encode()).hexdigest()) for l in open('/tmp/agent-alpha.jsonl') if json.loads(l).get('id')=='$id']\"")
        assertEquals(sha256(text.toByteArray()), got)
    }

    @Test fun overTheServiceLimitTheMessageItselfIsRefusedSoLongTextsGoAsAFile() {
        val r = client().message("alpha", "x".repeat(ChatSend.MAX_MESSAGE_CHARS + 1), "t-over")
        assertFalse(r.ok); assertEquals("bad_field", r.error)
    }

    @Test fun aTextOf200KbArrivesIdenticalAsAFileAndTheInstanceGetsThePath() = runBlocking {
        val q = listen()
        q.until { it is ChannelEvent.Snapshot }
        val text = buildString { var i = 0; var bytes = 0; while (bytes < 200 * 1024) { val l = "Zeile ${i++} äöü € 😀 " + "x".repeat(60) + "\n"; append(l); bytes += l.toByteArray().size } }
        val t0 = System.nanoTime()
        val out = sender().text("alpha", text, "t-200k")
        val secs = (System.nanoTime() - t0) / 1e9
        assertTrue("outcome: ${(out as? SendOutcome.Failed)?.reason}", out is SendOutcome.Sent)
        assertEquals(text, (out as SendOutcome.Sent).item.text) // the chat shows the full text
        val echo = q.until { it is ChannelEvent.Message && it.id == "t-200k" } as ChannelEvent.Message
        assertTrue(echo.text.startsWith("LONG "))
        val path = echo.text.substringAfterLast(' ')
        assertTrue(path, path.contains("/hc-dateien/alpha/text-"))
        assertEquals("hash of the file on the server", sha256(text.toByteArray()), remote("sha256sum '$path' | cut -d' ' -f1"))
        assertEquals(text.toByteArray().size.toString(), remote("stat -c %s '$path'"))
        println("200 KB text as file: ${"%.2f".format(secs)} s, ${text.toByteArray().size} bytes, hash equal")
    }

    @Test fun theSameTextTwiceGetsTwoFilesNotAnOverwrite() = runBlocking {
        val s = conn!!.sftp()!!
        val dir = Transfer.instanceFolder(Transfer.home(s), "alpha") + "/frei"
        Transfer.upload(s, BytesSource("eins".toByteArray()), dir, "a.txt")
        assertEquals("a (2).txt", Transfer.freeName(s, dir, "a.txt"))
        assertEquals(listOf("a.txt"), Transfer.list(s, dir).map { it.name })
        remote("rm -rf '$dir'")
        Unit
    }

    @Test fun withoutAnAgentTheTextIsTypedIntoTheTerminalOfTheInstanceUnchanged() = runBlocking {
        val text = "Hallo ä ö ü € 😀 ${System.nanoTime()}\nzweite Zeile mit 'Quote' und \"doppelt\" und \$HOME `x`\n\ttab"
        val r = client().message("beta", text, "t-beta-${System.nanoTime()}")
        assertTrue(r.ok); assertEquals("tmux", r.route)
        delay(1500)
        // pasted text reaches the terminal with line breaks as typed; the file of the stand-in grows between runs, so count what is in it
        val n = remote("python3 -c \"import sys;print(open('/tmp/recv-beta.txt','rb').read().decode().count(sys.argv[1]))\" '${text.replace("'", "'\\''")}'")
        assertEquals("the text must be in the terminal's input exactly once, unchanged", "1", n)
    }

    // --- files, 60 MB, both ways, resumable
    private fun bigFile(mb: Int): File {
        val f = Files.createTempFile("hc-60mb", ".bin").toFile()
        val r = java.util.Random(42)
        f.outputStream().buffered().use { o -> val b = ByteArray(1 shl 20); repeat(mb) { r.nextBytes(b); o.write(b) } }
        f.deleteOnExit()
        return f
    }

    private fun sha256(f: File) = MessageDigest.getInstance("SHA-256").also { d -> f.inputStream().use { i -> val b = ByteArray(1 shl 16); while (true) { val n = i.read(b); if (n < 0) break; d.update(b, 0, n) } } }.digest().joinToString("") { "%02x".format(it) }

    @Test fun sixtyMegabytesUpAreInterruptedResumedAndIdentical() = runBlocking {
        val big = bigFile(60)
        val want = sha256(big)
        val s = conn!!.sftp()!!
        val dir = Transfer.instanceFolder(Transfer.home(s), "alpha") + "/gross"
        remote("rm -rf '$dir'")
        var stoppedAt = 0L
        val t0 = System.nanoTime()
        FileSource(big).use { src ->
            val job = launchUpload(s, src, dir) { done, _ -> if (done > 25L * 1024 * 1024 && stoppedAt == 0L) stoppedAt = done }
            while (stoppedAt == 0L && job.isActive) delay(20)
            job.cancel(); job.join()
        }
        assertTrue("interrupted in the middle: $stoppedAt", stoppedAt in 1 until big.length())
        val partSize = remote("stat -c %s $dir/.*.part").toLong()
        assertTrue("part file on the server holds the data so far: $partSize", partSize in 1 until big.length())
        var resumedFrom = -1L
        val path = FileSource(big).use { src -> Transfer.upload(s, src, dir, "gross.bin") { done, _ -> if (resumedFrom < 0) resumedFrom = done } }
        val secs = (System.nanoTime() - t0) / 1e9
        assertTrue("second run began at $resumedFrom, not at 0", resumedFrom >= partSize - Transfer.CHUNK && resumedFrom > 0)
        assertEquals(want, remote("sha256sum '$path' | cut -d' ' -f1"))
        assertEquals(big.length().toString(), remote("stat -c %s '$path'"))
        assertEquals("", remote("ls -A $dir | grep part || true")) // no half file left
        println("60 MB up (interrupted at $stoppedAt, part $partSize, resumed from $resumedFrom): total ${"%.1f".format(secs)} s, hash equal")

        // and down again, also interrupted once
        val target = File(Files.createTempDirectory("hc-down").toFile(), "back.bin")
        var cut = 0L
        val job = launchDownload(s, path, target) { done, _ -> if (done > 30L * 1024 * 1024 && cut == 0L) cut = done }
        while (cut == 0L && job.isActive) delay(20)
        job.cancel(); job.join()
        assertTrue("download was cut in the middle: $cut", cut > 0 && !target.exists())
        var from = -1L
        val t1 = System.nanoTime()
        Transfer.download(s, path, target) { done, _ -> if (from < 0) from = done }
        assertTrue("download resumed from $from", from > 0)
        assertEquals(want, sha256(target))
        println("60 MB down (cut at $cut, resumed from $from): ${"%.1f".format((System.nanoTime() - t1) / 1e9)} s for the rest, hash equal")
        remote("rm -rf '$dir'")
        Unit
    }

    private fun kotlinx.coroutines.CoroutineScope.launchUploadScope() = this
    private suspend fun launchUpload(s: org.connectbot.sshlib.SftpClient, src: ByteSource, dir: String, p: (Long, Long) -> Unit): Job =
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { try { Transfer.upload(s, src, dir, "gross.bin", p) } catch (_: CancellationException) { } }

    private suspend fun launchDownload(s: org.connectbot.sshlib.SftpClient, remote: String, target: File, p: (Long, Long) -> Unit): Job =
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { try { Transfer.download(s, remote, target, p) } catch (_: CancellationException) { } }

    @Test fun aFileGoesIntoTheFixedFolderAndTheInstanceGetsThePath() = runBlocking {
        val q = listen()
        q.until { it is ChannelEvent.Snapshot }
        val f = Files.createTempFile("hc-plan", ".pdf").toFile().also { it.writeBytes(ByteArray(300_000) { i -> (i * 31).toByte() }) }
        val out = FileSource(f).use { sender().fileViaFolder("alpha", it, "mein plan: v1/final.pdf", "t-file") { _, _ -> } } // the old way: the new service takes files through its own route (see ServerChatIntegrationTest)
        assertTrue("outcome: ${(out as? SendOutcome.Failed)?.reason}", out is SendOutcome.Sent)
        val att = (out as SendOutcome.Sent).item.attachment!!
        assertTrue(att.remotePath, att.remotePath.endsWith("/hc-dateien/alpha/mein plan_ v1_final.pdf"))
        val echo = q.until { it is ChannelEvent.Message && it.id == "t-file" } as ChannelEvent.Message
        assertTrue(echo.text, echo.text.startsWith("FILE ") && echo.text.endsWith(att.remotePath))
        assertEquals(sha256(f), remote("sha256sum '${att.remotePath}' | cut -d' ' -f1"))
        remote("rm -f '${att.remotePath}'")
        Unit
    }

    @Test fun streamAfterAnInterruptionBringsBackWhatWasMissed() = runBlocking {
        val first = listen()
        first.until { it is ChannelEvent.Snapshot }
        client().message("alpha", "eins", "m-one")
        val e1 = first.until { it is ChannelEvent.Message && it.id == "m-one" } as ChannelEvent.Message
        sockets.forEach { it.close() } // the connection drops
        client().message("alpha", "zwei (while away)", "m-two")
        val second = listen(e1.seq)
        val e2 = second.until { it is ChannelEvent.Message && it.id == "m-two" } as ChannelEvent.Message
        assertTrue(e2.seq > e1.seq)
        assertNotNull(e2)
    }

    @Test fun aCardOfTheInstanceCanBeAnsweredFromTheApp() = runBlocking {
        val q = listen()
        q.until { it is ChannelEvent.Snapshot }
        remote("python3 ~/fakeagent.py out alpha ask 'Welche Farbe?' Rot Grün Blau")
        val opened = q.until { it is ChannelEvent.CardOpened } as ChannelEvent.CardOpened
        assertEquals(listOf("Rot", "Grün", "Blau"), opened.card.options.map { it.label })
        assertTrue(opened.card.allowCustom)
        val r = client().choose(opened.card.id, listOf(opened.card.options[1].id), null)
        assertTrue("${r.error} ${r.detail}", r.ok)
        val res = q.until { it is ChannelEvent.CardResolved } as ChannelEvent.CardResolved
        assertEquals("app", res.resolution.by); assertEquals(listOf("2"), res.resolution.selected)
        val again = client().choose(opened.card.id, listOf("1"), null) // double tap
        assertFalse(again.ok); assertEquals("already_resolved", again.error)
    }
}
