package io.harnesscontrol.app.overview

import io.harnesscontrol.app.changes.ChangeKind
import io.harnesscontrol.app.changes.FileChange
import io.harnesscontrol.app.changes.commitCommand
import io.harnesscontrol.app.changes.committed
import io.harnesscontrol.app.changes.diffCommand
import io.harnesscontrol.app.changes.discardCommand
import io.harnesscontrol.app.changes.discarded
import io.harnesscontrol.app.changes.parseDiff
import io.harnesscontrol.app.changes.parseRoot
import io.harnesscontrol.app.changes.parseStatus
import io.harnesscontrol.app.changes.repoRootCommand
import io.harnesscontrol.app.changes.statusCommand
import io.harnesscontrol.app.quick.sendCommand
import io.harnesscontrol.app.quick.sent
import io.harnesscontrol.app.sessions.TmuxRef
import io.harnesscontrol.app.sessions.shq
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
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

/** Against the real throwaway server (git, tmux and the system files are really there): resources, state guesses from real tmux screens, git in a repository with nasty names, quick commands typed into a real pane. */
class OverviewIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private var conn: SshConn? = null
    private val sfx = (System.nanoTime() % 100000).toString()
    private val sock = "hc-ov-$sfx"
    private val base = "hc-ov-test-$sfx"

    @Before fun connect() = runBlocking {
        assumeTrue("no test server configured", host != null)
        conn = SshConn.open(host!!, port, user, Auth.Password(pw), object : HostKeyVerifier { override suspend fun verify(key: PublicKey) = true }).conn!!
        assumeTrue("git is not on the test server", conn!!.exec("command -v git")?.exitCode == 0L)
    }

    @After fun cleanUp() = runBlocking { conn?.exec("tmux -L $sock kill-server 2>/dev/null; cd \"\$HOME\" && find \"\$HOME/$base\" -delete 2>/dev/null; true"); conn?.close(); Unit }

    private suspend fun remote(cmd: String) = conn!!.exec(cmd, 30_000)!!.output

    @Test fun diskMemoryAndLoadOfTheRealServerAreRead() = runBlocking {
        val r = parseResources(remote(RESOURCES_COMMAND))
        assertNotNull("resources", r); r!!
        assertTrue(r.diskTotalKb > 0 && r.diskPercent in 0..100); assertTrue(r.memTotalKb > r.memAvailKb); assertTrue(r.load1 >= 0 && r.cpus >= 1)
    }

    @Test fun theLimitsFileIsNotAvailableUntilAStatusLineScriptWritesIt() = runBlocking {
        assertEquals(null, parseFiveHour(remote(LIMITS_COMMAND), System.currentTimeMillis() / 1000)) // no such file on the test server: nothing shown, nothing invented
    }

    @Test fun stateGuessesFromRealTmuxScreens() = runBlocking {
        // three stand-ins that print what the real tools print in those situations (synthetic text, so the guess is only an estimate)
        remote("tmux -L $sock new-session -d -s asks \"printf 'Bash command\\n  rm -rf x\\n\\nDo you want to proceed?\\n> 1. Yes\\n  2. No\\nEsc to cancel\\n'; sleep 600\"")
        remote("tmux -L $sock new-session -d -s busy \"printf '* Thinking… (12s · esc to interrupt)\\n'; sleep 600\"")
        remote("tmux -L $sock new-session -d -s idle \"printf 'All done.\\nuser@host:~/proj\$ '; sleep 600\"")
        delay(6_000) // output older than the 'active' window
        val refs = listOf("asks", "busy", "idle").map { TmuxRef(sock, it, 0) }
        val m = parseCaptures(remote(captureCommand(refs)), System.currentTimeMillis() / 1000)
        assertEquals(SessionState.WAITING, stateOf(m, refs[0])); assertEquals(SessionState.WORKING, stateOf(m, refs[1])); assertEquals(SessionState.DONE, stateOf(m, refs[2]))
    }

    @Test fun gitStatusDiffCommitAndDiscardInARepositoryWithNastyNames() = runBlocking {
        val home = remote("echo \$HOME").trim()
        val dir = "$home/$base/proj \$(touch PWNED_R); x 'q'" // the test's own setup quotes with shq as well: a double-quoted \$(...) here would run on the server
        val nasty = "new \$(touch PWNED_F); x 'q' \"d\".txt"
        remote("mkdir -p ${shq(dir)} && cd ${shq(dir)} && git init -q -b main && git config user.name T && git config user.email t@example.org && printf 'one\\ntwo\\n' > tracked.txt && printf 'a\\n' > other.txt && git add -A && git commit -q -m first")
        val root = parseRoot(remote(repoRootCommand(dir)))
        assertEquals(dir, root)
        remote("cd ${shq(dir)} && printf 'one\\nCHANGED\\n' > tracked.txt && printf 'brand new\\n' > ${shq(nasty)}")
        val s = parseStatus(remote(statusCommand(dir)))!!
        assertEquals(setOf("tracked.txt", nasty), s.files.map { it.path }.toSet())
        assertTrue(parseDiff(remote(diffCommand(dir, s.files.first { it.path == "tracked.txt" }))).text.contains("+CHANGED"))
        assertTrue(parseDiff(remote(diffCommand(dir, s.files.first { it.path == nasty }))).text.contains("+brand new"))
        val msg = "Fix \$(touch PWNED_M); `touch PWNED_M` 'q' \"d\"\n\nmore"
        val out = remote(commitCommand(dir, s.files.filter { it.path == "tracked.txt" }, msg))
        assertTrue(out, committed(out))
        assertEquals(msg, remote("cd ${shq(dir)} && git log -1 --format=%B").trimEnd())
        val left = parseStatus(remote(statusCommand(dir)))!!.files
        assertEquals(listOf(nasty), left.map { it.path }); assertEquals(ChangeKind.UNTRACKED, left[0].kind)
        val d = remote(discardCommand(dir, left[0])!!); assertTrue(d, discarded(d))
        assertEquals(0, parseStatus(remote(statusCommand(dir)))!!.files.size)
        assertEquals("", remote("find \"\$HOME\" /tmp -maxdepth 4 -name 'PWNED_*' 2>/dev/null | head -2").trim()) // nothing was executed anywhere
    }

    @Test fun aQuickCommandIsPastedAsABracketedPasteIntoARealPane() = runBlocking {
        val f = "/tmp/hc-q-$sfx.bin"
        remote("tmux -L $sock new-session -d -s recv \"printf '\\033[?2004h'; stty -icanon -echo; cat > $f\"")
        delay(800)
        val text = "run \$(touch PWNED_Q); `x` 'q' \"d\" ünï"
        val out = remote(sendCommand(sock, "recv", text, true, "t$sfx"))
        assertTrue(out, sent(out))
        delay(800)
        val got = remote("od -An -c $f | tr -d ' \\n'")
        assertTrue("bracketed paste markers and the text, then Enter: $got", got.startsWith("033[200~") && got.contains("033[201~") && got.endsWith("\\n") || got.endsWith("\\r"))
        assertEquals(text, remote("cat $f").substringAfter("[200~").substringBefore("[201~").trimEnd('\u001b', ' '))
        assertEquals("", remote("ls /tmp/PWNED_Q ~/PWNED_Q 2>/dev/null; true").trim()); remote("tmux -L $sock kill-server; true"); Unit
    }
}
