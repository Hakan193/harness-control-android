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
 * Against the real throwaway server: stand-in assistants (claude, aider, codex: small shell scripts in ~/.local/bin) are started in a folder whose name is full of
 * shell syntax, with parameters full of shell syntax, then found again. Nothing may be executed on the way.
 */
class SessionsIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private var conn: SshConn? = null
    private val started = mutableListOf<String>()
    private val svc get() = SessionService(exec = { conn!!.exec(it, 30_000) })
    private val sfx = (System.nanoTime() % 100000).toString()

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null)
        conn = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        assumeTrue("no stand-in assistants on the test server", svc.installed().containsKey("aider"))
    }

    @After fun cleanUp() = runBlocking {
        for (n in started) conn?.exec("tmux -L hc kill-session -t '=hc-$n' 2>/dev/null; true")
        conn?.exec("rm -rf ~/hc-sess-test-$sfx; true"); conn?.close(); Unit
    }

    private suspend fun remote(cmd: String) = conn!!.exec(cmd, 30_000)!!.output

    @Test fun theInstalledStandInsAreFoundByTheirAbsolutePath() = runBlocking {
        val i = svc.installed()
        for (b in listOf("claude", "aider", "codex", "tmux", "hc-run")) assertTrue("$b in $i", i[b]?.startsWith("/") == true)
        assertTrue(!i.containsKey("gemini")) // not installed: not offered
    }

    @Test fun twoDifferentHarnessesStartInANastyFolderWithNastyParametersAndAreFoundAgain() = runBlocking {
        val s = svc; val inst = s.installed()
        val home = Transfer.home(conn!!.sftp()!!)
        val folder = "$home/hc-sess-test-$sfx/proj \$(touch PWNED_FOLDER); x 'q' \"d\""
        Transfer.makeDirs(conn!!.sftp()!!, folder)
        val nastyArgs = "--note \"a \$(touch PWNED_ARG) b\" 'a;b' `touch PWNED_TICK` it\\'s"
        val a = s.start(HARNESSES.first { it.id == "aider" }, inst, folder, StartOptions().with("model", "sonnet; touch PWNED_MODEL").copy(extras = listOf(ExtraField("a", nastyArgs))), "aider-$sfx")
        val c = s.start(HARNESSES.first { it.id == "claude" }, inst, folder, StartOptions().copy(extras = listOf(ExtraField("a", "--resume"))), "claude-$sfx") // through hc-run
        val o = s.start(HARNESSES.first { it.id == "codex" }, inst, folder, StartOptions(), "codex-$sfx")
        for ((n, r) in listOf("aider-$sfx" to a, "claude-$sfx" to c, "codex-$sfx" to o)) { assertTrue("$n: ${(r as? StartOutcome.Failed)?.why}", r is StartOutcome.Started); started += n }

        val found = s.detect().filter { it.tmux?.session?.endsWith(sfx) == true }
        assertEquals(setOf("aider", "claude", "codex"), found.map { it.harness.id }.toSet())
        for (f in found) { assertEquals("folder of ${f.harness.id}", folder, f.folder); assertTrue(f.isOurs); assertTrue((f.ageSeconds ?: -1) in 0..120) }

        // the parameters reached the program as plain words
        val screen = remote("tmux -L hc capture-pane -p -J -t '=hc-aider-$sfx:'")
        for (w in listOf("<--model>", "<sonnet; touch PWNED_MODEL>", "<--note>", "<a \$(touch PWNED_ARG) b>", "<a;b>", "<`touch>", "<PWNED_TICK`>", "<it's>")) assertTrue("missing $w in:\n$screen", screen.contains(w))
        assertTrue(remote("tmux -L hc capture-pane -p -t '=hc-claude-$sfx:'").contains("<--resume>"))
        // nothing was executed anywhere
        assertEquals("", remote("find ~ /tmp -maxdepth 6 -name 'PWNED*' 2>/dev/null | head -3").trim())

        // the same name is taken
        val again = s.start(HARNESSES.first { it.id == "aider" }, inst, folder, StartOptions(), "aider-$sfx")
        assertEquals("TAKEN", (again as StartOutcome.Failed).why)
        assertTrue("aider-$sfx" in s.ourNames())
    }

    @Test fun aProgramThatIsNotInstalledOrAMissingFolderIsToldAndNothingStarts() = runBlocking {
        val s = svc; val inst = s.installed()
        assertEquals("NOT_INSTALLED", (s.start(HARNESSES.first { it.id == "gemini" }, inst, "/tmp", StartOptions(), "g-$sfx") as StartOutcome.Failed).why)
        assertEquals("NO_FOLDER", (s.start(HARNESSES.first { it.id == "aider" }, inst, "/no/such \$(x)", StartOptions(), "n-$sfx") as StartOutcome.Failed).why)
        assertEquals("BAD_ARGS", (s.start(HARNESSES.first { it.id == "aider" }, inst, "/tmp", StartOptions().copy(extras = listOf(ExtraField("a", "'open"))), "b-$sfx") as StartOutcome.Failed).why)
        assertEquals("BAD_NAME", (s.start(HARNESSES.first { it.id == "aider" }, inst, "/tmp", StartOptions(), "a b") as StartOutcome.Failed).why)
        assertTrue("n-$sfx" !in s.ourNames())
    }

    @Test fun aSessionStartedByHandOutsideOurSocketIsFoundToo() = runBlocking {
        remote("tmux -L hc-sess-x$sfx new-session -d -s hand -c /tmp \"\$HOME/.local/bin/aider --byhand\"; true"); started += "unused"
        try {
            val f = svc.detect().filter { it.tmux?.socket == "hc-sess-x$sfx" }
            assertEquals(1, f.size); assertEquals("aider", f[0].harness.id); assertTrue(!f[0].isOurs); assertEquals("hand", f[0].tmux!!.session)
        } finally { remote("tmux -L hc-sess-x$sfx kill-server; true") }
    }
}
