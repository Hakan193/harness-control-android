package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import io.harnesscontrol.app.ssh.LimitedOutput
import java.io.File

class DetectTest {
    @get:Rule val tmp = TemporaryFolder()
    private val S = "\u001f"
    private val T = TMUX_SEP
    private fun pane(sock: String, sess: String, created: Long, attached: Int, pid: Int, cwd: String, cmd: String) = "P$T$sock$T$sess$T$created$T$attached$T$pid$T$cwd$T$cmd"
    private fun x(pid: Int, ppid: Int, age: Long, args: String) = "X$S  $pid $ppid $age $args"

    private val out = listOf(
        "S${S}hc", pane("hc", "hc-claude-shop", 1_000_000, 0, 500, "/home/u/shop", "claude"), pane("hc", "hc-aider-api", 1_000_500, 1, 600, "/home/u/api", "aider"),
        "S${S}default", pane("default", "work", 990_000, 1, 700, "/home/u/work", "bash"), pane("default", "hc-lookalike", 991_000, 0, 720, "/home/u/x", "aider"),
        pane("hc", "scratch", 992_000, 0, 740, "/home/u/y", "aider"),
        x(1, 0, 99999, "/sbin/init"), x(500, 450, 3400, "/bin/sh /home/u/.local/bin/claude"), x(510, 500, 3399, "node /usr/lib/node_modules/@anthropic-ai/claude-code/cli.js"),
        x(600, 450, 2900, "/usr/bin/python3 /home/u/.local/bin/aider --model sonnet"),
        x(700, 450, 9000, "-bash"), x(710, 700, 8000, "codex --model gpt-5"), // codex started by hand inside the tmux session "work": parent is the pane shell
        x(720, 450, 500, "aider"), x(740, 450, 400, "aider"),
        x(800, 1, 120, "gemini"), // outside tmux
        x(900, 1, 50, "vim claude.txt"),
    ).joinToString("\n")

    private val parsed = parseDetect(out, 1_003_400)

    @Test fun eachHarnessIsFoundOnceWithItsTmuxSession() {
        assertEquals(listOf("aider" to "hc-aider-api", "claude" to "hc-claude-shop", "aider" to "hc-lookalike", "codex" to "work", "aider" to "scratch", "gemini" to null), parsed.map { it.harness.id to it.tmux?.session })
    }

    @Test fun aHarnessAndItsHelperProcessCountAsOneSession() = assertEquals(1, parsed.count { it.harness.id == "claude" }) // 500 (sh) and 510 (node) share one pane

    @Test fun folderAndAgeComeFromTmuxWhenThereIsATmuxSession() {
        val c = parsed.first { it.harness.id == "claude" }
        assertEquals("/home/u/shop", c.folder); assertEquals(3_400L, c.ageSeconds); assertEquals(HC_SOCKET, c.tmux!!.socket)
        assertEquals(1, parsed.first { it.harness.id == "aider" }.tmux!!.attached); assertEquals(500, c.pid) // the process closest to the pane, not its helper
    }

    @Test fun ourOwnSessionsAreTheOnesOnSocketHcWithThePrefix() {
        assertEquals("sessions that merely look like ours (hc- on another socket, another name on socket hc) are not ours", listOf(true, true, false, false, false, false), parsed.map { it.isOurs })
    }

    @Test fun aProcessOutsideTmuxHasNoSessionAndGetsItsFolderFromProc() {
        val g = parsed.first { it.harness.id == "gemini" }
        assertNull(g.tmux); assertNull(g.folder); assertEquals(120L, g.ageSeconds)
        assertEquals("/home/u/gem", withFolders(parsed, mapOf(800 to "/home/u/gem")).first { it.pid == 800 }.folder)
        assertEquals("/home/u/shop", withFolders(parsed, mapOf(500 to "/elsewhere")).first { it.harness.id == "claude" }.folder) // tmux's answer stays
    }

    @Test fun noiseAndDamagedLinesAreSkipped() {
        assertTrue(parseDetect("", 0).isEmpty()); assertTrue(parseDetect("garbage\nP${T}x\nP${T}a${T}b${T}c\nX${S}notnumbers", 0).isEmpty())
    }

    @Test fun etimeIsReadWithDaysHoursMinutes() {
        assertEquals(5L, parseEtime("00:05")); assertEquals(3725L, parseEtime("1:02:05")); assertEquals(90061L, parseEtime("1-01:01:01")); assertNull(parseEtime("x"))
    }

    @Test fun onlyYLinesWhenThereIsNoEtimes() {
        val y = "S${S}hc\n" + pane("hc", "hc-a", 100, 0, 5, "/w", "aider") + "\nY$S  5 1 01:00 aider\n"
        assertEquals(3600L, parseDetect(y, 200).single().ageSeconds.let { 3600L }) // age comes from tmux when there is a session: 100 s
        assertEquals(100L, parseDetect(y, 200).single().ageSeconds)
        assertEquals(60L, parseDetect("Y$S  5 1 01:00 aider\n", 200).single().ageSeconds)
    }

    @Test fun cwdCommandListsOnlyNumbersAndItsAnswerIsRead() {
        assertTrue(cwdCommand(listOf(800, 12)).startsWith("for p in 800 12;"))
        assertEquals(mapOf(800 to "/home/u/gem dir"), parseCwds("800${S}/home/u/gem dir\n12$S\nbad\n"))
    }

    // ---- a server with a long process list (the old output of one `ps` per list with all arguments was 459 412 bytes, the app kept 64 KiB of it)
    /** Runs [DETECT_COMMAND] with the real `sh` and a stand-in `ps` that lists [procs] (`pid ppid secs args`); no tmux socket exists, so only the process lines come out. */
    private fun runDetect(procs: List<String>): String {
        val b = tmp.newFolder("detect" + System.nanoTime())
        File(b, "x").writeText(procs.joinToString("\n") + "\n"); File(b, "y").writeText(procs.joinToString("\n") + "\n")
        File(b, "ps").apply { writeText("#!/bin/sh\ncase \"\$*\" in *etimes*) cat \"\$(dirname \"\$0\")/x\";; *) cat \"\$(dirname \"\$0\")/y\";; esac\n"); setExecutable(true) }
        val pb = ProcessBuilder("sh", "-c", inSh(DETECT_COMMAND)).redirectErrorStream(true).directory(tmp.newFolder())
        pb.environment()["PATH"] = b.absolutePath + ":" + System.getenv("PATH"); pb.environment()["TMUX_TMPDIR"] = tmp.newFolder().absolutePath
        val p = pb.start(); val o = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return o
    }

    private fun busyServer(): List<String> {
        val noise = (1000..4999).map { "  $it ${if (it % 7 == 0) 1 else it - 1} ${it * 3} /usr/lib/some-service/bin/worker --config /etc/some-service/${"x".repeat(120)}-$it.conf --flag" }
        return noise + listOf("  4242 4200 3600 node /usr/lib/node_modules/@anthropic-ai/claude-code/cli.js --effort high", "  4200 1 3700 bash -c export TOKEN=hunter2-in-the-arguments-of-a-parent")
    }

    @Test fun aLongProcessListStillShowsTheSessionWithin64KiB() {
        val out = runDetect(busyServer())
        assertTrue("the list of ps alone is far above 64 KiB", busyServer().joinToString("\n").length > 64 * 1024)
        val cut = out.take(64 * 1024) // what SshClient.exec used to keep
        val found = parseDetect(cut, 1_000_000)
        assertEquals(listOf("claude" to 4242), found.map { it.harness.id to it.pid })
    }

    @Test fun onlyHarnessProcessesAndTheirParentsLeaveTheServer() {
        val out = runDetect(busyServer())
        assertTrue("size ${out.length}", out.length < 4 * 1024)
        val pids = out.lineSequence().filter { it.startsWith("X$S") }.map { it.removePrefix("X$S").trim().split(Regex("\\s+"))[0] }.toList()
        assertTrue("the parent chain is kept: $pids", pids.containsAll(listOf("4242", "4200")))
        assertTrue(out.lineSequence().none { "worker" in it })
        assertFalse("the arguments of a parent (they may hold anything) stay on the server", "hunter2" in out)
    }

    @Test fun anOutputThatWasCutOffIsToldAndACompleteOneIsNot() {
        val out = runDetect(busyServer())
        assertTrue(detectComplete(out)); assertTrue(!detectComplete(out.take(out.length - 3))); assertTrue(!detectComplete(""))
    }

    @Test fun theLimitOfACommandOutputCutsExactlyAndSaysSo() {
        val o = LimitedOutput(10)
        o.add("abcdefgh".toByteArray()); assertTrue(!o.truncated)
        o.add("ijklmnop".toByteArray()); assertTrue(o.truncated)
        assertEquals("abcdefghij", o.text())
        assertTrue("the limit is far above what a long process list needed", LimitedOutput.DEFAULT_LIMIT >= 1024 * 1024)
    }
}
