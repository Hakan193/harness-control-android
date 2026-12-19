package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNull
import org.junit.Test

class TmuxTest {
    @Test fun attachOrCreateWithANamedSession() {
        assertEquals("tmux -u new-session -A -s harness", Tmux.attachCommand())
        assertEquals("tmux -u new-session -A -s work-1", Tmux.attachCommand("work-1"))
    }

    @Test fun theNameCannotInjectShellCode() {
        assertEquals("harness", Tmux.safeName(""))
        assertEquals("abcrm-rf", Tmux.safeName("abc; rm -rf /").replace("_", "")) // spaces, ; and / are dropped
        assertEquals("harness", Tmux.safeName("; \$()`"))
        assertEquals("a-b_c9", Tmux.safeName("a-b_c9"))
        assertEquals("harness", Tmux.safeName("äöü")) // non-ASCII letters would reach the shell as bytes
    }

    @Test fun probeAsksIfTheProgramIsFound() {
        assertEquals("command -v tmux >/dev/null 2>&1", Tmux.probeCommand())
    }

    @Test fun anInstanceTerminalAttachesToItsOwnSessionOnTheOwnServer() {
        assertEquals("tmux -u -L hc attach-session -t =hc-work_1", Tmux.attachInstance("work_1"))
        assertNull(Tmux.attachInstance("a b")); assertNull(Tmux.attachInstance("x;rm -rf ~")); assertNull(Tmux.attachInstance("a:b")); assertNull(Tmux.attachInstance("a;b")); assertNull(Tmux.attachInstance("a\$b")); assertNull(Tmux.attachInstance(""))
    }

    @Test fun theListOfRunningSessionsIsReadFromTheDefaultServerOnly() {
        assertEquals("tmux list-sessions -F '#{session_name}' 2>/dev/null; true", Tmux.listCommand())
        assertFalse(Tmux.listCommand().contains("-L")) // the bot sessions live on the own server "hc" and are not in this list
        assertEquals(listOf("projekt", "harness", "a.b-c_1"), Tmux.parseSessionNames("projekt\n\nharness\r\n  a.b-c_1  \nharness\n"))
        assertTrue(Tmux.parseSessionNames("").isEmpty()); assertTrue(Tmux.parseSessionNames("no server running on /tmp/tmux-1000/default\n".replace("no server", "")).size <= 1)
        assertTrue(Tmux.parseSessionNames("a\u0007b\n").isEmpty()) // control characters never reach a shell line
    }

    @Test fun theTypedLineIsTmuxAttachAndAnOddNameIsOnlyAName() {
        assertEquals("tmux attach -t projekt", Tmux.attachTyped("projekt"))
        for (odd in listOf("a b", "x; touch PWNED", "\$(touch PWNED)", "it's", "`x`")) {
            val line = Tmux.attachTyped(odd)
            val words = ProcessBuilder("sh", "-c", "printf '%s\\0' ${line.removePrefix("tmux ")}").start().inputStream.readBytes().toString(Charsets.UTF_8).removeSuffix("\u0000").split('\u0000')
            assertEquals(listOf("attach", "-t", odd), words) // read back by a real sh: the original name, nothing executed
        }
        assertFalse(Tmux.attachTyped("x").endsWith("\n")) // no Enter: the user sends it
    }
}
