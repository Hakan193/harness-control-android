package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.chat.Transfer
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 *, against the real throwaway server: the list command runs there (its own `sh`, `ls`, `grep`, `awk`, `stat`) over invented transcripts that the test writes, and a session
 * started with a chosen conversation reaches the stand-in assistants as `--resume <id>` / `resume <id>`, with no `--continue` and nothing executed. No real session of anybody is read or started.
 */
class ResumeIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private var conn: SshConn? = null
    private val started = mutableListOf<String>()
    private val svc get() = SessionService(exec = { conn!!.exec(it, 30_000) })
    private val sfx = (System.nanoTime() % 100000).toString()
    private val claude = HARNESSES.first { it.id == "claude" }
    private val codex = HARNESSES.first { it.id == "codex" }

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null)
        conn = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        assumeTrue("no stand-in assistants on the test server", svc.installed().containsKey("codex"))
    }

    @After fun cleanUp() = runBlocking {
        for (n in started) conn?.exec("tmux -L hc kill-session -t '=hc-$n' 2>/dev/null; true")
        conn?.close(); Unit
    }

    private suspend fun remote(cmd: String) = conn!!.exec(cmd, 30_000)!!.output

    private suspend fun write(path: String, lines: List<String>) { remote("mkdir -p ${shq(path.substringBeforeLast('/'))} && printf '%s\\n' ${lines.joinToString(" ") { shq(it) }} > ${shq(path)}") }

    @Test fun theListRunsOnTheServerAndStartingWithAChosenConversationPassesItsId() = runBlocking {
        val s = svc; val inst = s.installed()
        val home = Transfer.home(conn!!.sftp()!!)
        val folder = "$home/hc-t2-test-$sfx/proj \$(touch PWNED_T2); x"
        Transfer.makeDirs(conn!!.sftp()!!, folder)
        val cid = "aaaaaaaa-0000-4000-8000-" + sfx.padStart(12, '0'); val xid = "019bbbbb-0000-7000-8000-" + sfx.padStart(12, '0')
        write("$home/.claude/projects/" + claudeProjectDirName(folder) + "/$cid.jsonl", listOf(
            """{"type":"user","isMeta":true,"message":{"role":"user","content":"Caveat: meta"}}""",
            """{"type":"user","message":{"role":"user","content":"Teste die Übergabe äöü"}}""", """{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"ok"}]}}""",
        ))
        write("$home/.codex/sessions/2026/12/15/rollout-2026-12-15T10-00-00-$xid.jsonl", listOf(
            """{"type":"session_meta","payload":{"id":"$xid","cwd":"${folder.replace("\"", "\\\"")}"}}""", """{"type":"event_msg","payload":{"type":"user_message","message":"Codex Frage"}}""",
        ))
        val cl = listResumable(s, claude, folder); val cx = listResumable(s, codex, folder)
        assertEquals(listOf(cid), cl.map { it.id }); assertEquals("Teste die Übergabe äöü", cl[0].first); assertEquals(2, cl[0].entries); assertTrue(cl[0].modified > 1_700_000_000)
        assertEquals(listOf(xid), cx.map { it.id }); assertEquals("Codex Frage", cx[0].first); assertEquals(1, cx[0].entries)
        assertEquals(emptyList<ResumeEntry>(), listResumable(s, claude, "$home/no-such-folder"))

        val oc = withResume(StartOptions(), cid).toggled("continue", true); val ox = withResume(StartOptions().toggled("continue", true), xid)
        val a = s.start(resumeProfile(claude, oc), inst, folder, oc, "t2c-$sfx"); val b = s.start(resumeProfile(codex, ox), inst, folder, ox, "t2x-$sfx")
        for ((n, r) in listOf("t2c-$sfx" to a, "t2x-$sfx" to b)) { assertTrue("$n: ${(r as? StartOutcome.Failed)?.why}", r is StartOutcome.Started); started += n }
        val sc = remote("tmux -L hc capture-pane -p -J -t '=hc-t2c-$sfx:'"); val sx = remote("tmux -L hc capture-pane -p -J -t '=hc-t2x-$sfx:'")
        assertTrue("claude:\n$sc", "<--resume>" in sc && "<$cid>" in sc && "<--continue>" !in sc)
        assertTrue("codex:\n$sx", "<resume>" in sx && "<$xid>" in sx && "<--last>" !in sx && "<--continue>" !in sx)
        assertEquals("", remote("find ~ /tmp -maxdepth 6 -name 'PWNED*' 2>/dev/null | head -3").trim())
    }
}
