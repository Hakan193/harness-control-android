package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The assistant session after its restart through hc-run, as the server printed it (resource detect_nested.txt, names replaced): the old tmux session on the default server
 * now only holds `tmux -L hc attach` (its pane process is `tmux`), the agent runs in `hc-<name>` on the own server. The list must show it once, as the session of the app.
 */
class DetectNestedTest {
    private val parsed = parseDetect(javaClass.getResource("/detect_nested.txt")!!.readText(), 1_797_530_000)

    @Test fun theNestedSessionIsListedOnceAsTheOneOfTheApp() {
        assertEquals(parsed.map { it.pid to it.tmux }.toString(), 1, parsed.size)
        val s = parsed.single()
        assertEquals(TmuxRef("hc", "hc-assistant", 1), s.tmux)
        assertTrue(s.isOurs)
        assertEquals("claude", s.harness.id)
        assertEquals(2462751, s.pid)
    }
}
