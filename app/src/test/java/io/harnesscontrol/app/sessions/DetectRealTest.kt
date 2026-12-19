package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** output of [DETECT_COMMAND] as a real server printed it (resource detect_real.txt; prompts cut out): a session in tmux on the default server, and Claude Code's own placeholder processes. */
class DetectRealTest {
    private val out = javaClass.getResource("/detect_real.txt")!!.readText()
    private val parsed = parseDetect(out, 1_797_500_000)

    @Test fun aSessionInTheDefaultTmuxServerIsATmuxSession() {
        val s = parsed.firstOrNull { it.tmux?.session == "assistant" }
        assertNotNull("session assistant not found as a tmux session: " + parsed.map { it.pid to it.tmux }, s)
        assertEquals("default", s!!.tmux!!.socket)
        assertEquals("claude", s.harness.id)
        assertEquals(false, s.isOurs)
    }

    @Test fun claudeCodesOwnPlaceholderAndHostProcessesAreNoSessions() {
        assertTrue("placeholder shown as a session: " + parsed.map { it.pid }, parsed.none { it.pid in setOf(2310308, 2310314, 2310294) })
    }

    @Test fun theNormalSessionsStay() {
        assertEquals(setOf(651144, 4190849), parsed.map { it.pid }.toSet())
    }

    @Test fun onlyTheSubcommandOfClaudeDecidesNotAFileNamedLikeIt() {
        assertEquals("claude", matchHarness("/usr/bin/claude --channels x bg-spare")?.id) // an argument later in the line is no subcommand
        assertEquals("claude", matchHarness("claude --resume abc")?.id)
        assertEquals(null, matchHarness("claude daemon run --json-path /x"))
        assertEquals(null, matchHarness("claude bg-pty-host --bg-pty-host /tmp/x.sock 200 50"))
    }
}
