package io.harnesscontrol.app.overview

import io.harnesscontrol.app.sessions.TMUX_SEP
import io.harnesscontrol.app.sessions.TmuxRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OverviewTest {
    @get:Rule val tmp = TemporaryFolder()

    // --- resources: real output of the test server
    private val real = "DF\noverlay          980760096 235833368 703961552      26% /\nMEM\nMemTotal:       31599720 kB\nMemAvailable:    8134272 kB\nLOAD\n10.46 10.77 10.80 12/1217 37151\nCPU\n16\n"

    @Test fun diskMemoryAndLoadAreReadFromRealOutput() {
        val r = parseResources(real)!!
        assertEquals(980760096L, r.diskTotalKb); assertEquals(235833368L, r.diskUsedKb); assertEquals(703961552L, r.diskAvailKb); assertEquals(26, r.diskPercent); assertEquals("/", r.diskMount)
        assertEquals(31599720L, r.memTotalKb); assertEquals(8134272L, r.memAvailKb); assertEquals(74, r.memUsedPercent)
        assertEquals(10.46, r.load1, 0.0); assertEquals(10.80, r.load15, 0.0); assertEquals(16, r.cpus); assertEquals(0.65, r.loadPerCpu, 0.01)
    }

    @Test fun aFilesystemNameWithBlanksAndAMountWithBlanksAreRead() {
        val r = parseResources("DF\nmy disk 1 100 40 60 40% /mnt/my data\nMEM\nMemTotal: 100 kB\nMemAvailable: 50 kB\nLOAD\n0.1 0.2 0.3 1/2 3\nCPU\n2\n")!!
        assertEquals("/mnt/my data", r.diskMount); assertEquals(100L, r.diskTotalKb); assertEquals(50, r.memUsedPercent)
    }

    @Test fun missingPartsGiveNullNotGuesses() {
        assertNull(parseResources("")); assertNull(parseResources("DF\nMEM\nLOAD\nCPU\n")); assertNull(parseResources(real.replace("MemAvailable:    8134272 kB\n", "")))
        assertEquals(0, parseResources(real.replace("16\n", ""))!!.cpus)
    }

    @Test fun aShortLoadLineIsNotUsed() = assertNull(parseResources(real.replace("10.46 10.77 10.80 12/1217 37151", "0.1 0.2")))

    // --- the state guess: the screens are synthetic patterns, so the guess is only ever shown as an estimate
    private fun st(vararg l: String, idle: Long? = 60) = estimateState(l.toList(), idle)

    @Test fun aQuestionOnTheScreenMeansWaitingForYou() {
        assertEquals(SessionState.WAITING, st("Bash command", "  rm -rf /tmp/build-cache", "", "Do you want to proceed?", "❯ 1. Yes", "  2. No", "Esc to cancel"))
        assertEquals(SessionState.WAITING, st("Add tests? (Y)es/(N)o [Yes]: "))
        assertEquals(SessionState.WAITING, st("Run this command? [y/N]"))
    }

    @Test fun aQuestionBeatsASpinnerOnTheSameScreen() = assertEquals(SessionState.WAITING, st("✻ Thinking… (esc to interrupt)", "Do you want to proceed?"))

    @Test fun aQuestionBeatsRecentOutput() = assertEquals(SessionState.WAITING, st("Do you want to proceed?", idle = 0))

    @Test fun spinnersAndInterruptHintsMeanWorking() {
        assertEquals(SessionState.WORKING, st("✻ Thinking… (12s · ↓ 1.2k tokens · esc to interrupt)"))
        assertEquals(SessionState.WORKING, st("⠹ Generating…"))
        assertEquals(SessionState.WORKING, st("working (ctrl+c to interrupt)"))
    }

    @Test fun freshOutputMeansWorkingEvenWithoutAHint() {
        assertEquals(SessionState.WORKING, st("some output line", idle = 1)); assertEquals(SessionState.UNKNOWN, st("some output line", idle = 60))
    }

    @Test fun aQuietPromptMeansDone() {
        assertEquals(SessionState.DONE, st("All done: 3 files changed.", "╭──────────╮", "│ >        │", "╰──────────╯", "  ? for shortcuts"))
        assertEquals(SessionState.DONE, st("user@host:~/proj$ "))
        assertEquals(SessionState.DONE, st("aider> "))
    }

    @Test fun nothingKnownIsUnknownNotInvented() {
        assertEquals(SessionState.UNKNOWN, st()); assertEquals(SessionState.UNKNOWN, st("", "   ")); assertEquals(SessionState.UNKNOWN, st("compiling module 4 of 9", idle = null))
    }

    @Test fun aPromptThatScrolledUpIsNotDoneAndAnEmptyScreenIsUnknownEvenWithFreshOutput() {
        assertEquals(SessionState.UNKNOWN, st("user@host:~/proj$ ", "l1", "l2", "l3", "l4")); assertEquals(SessionState.UNKNOWN, st(idle = 1))
    }

    @Test fun onlyTheLastLinesCount() {
        val old = List(40) { "Do you want to proceed?" } // answered long ago, scrolled up
        assertEquals(SessionState.UNKNOWN, estimateState(old + List(15) { "plain line $it" }, 60))
    }

    // --- capture command and its answer
    @Test fun theCaptureCommandQuotesNastySessionNames() {
        val c = captureCommand(listOf(TmuxRef("hc", "a b'\$(touch X)", 0)))
        val dir = tmp.newFolder()
        // run it with a stand-in tmux that records its arguments: no shell syntax in the name may run
        val bin = tmp.newFolder("bin"); java.io.File(bin, "tmux").apply { writeText("#!/bin/sh\nprintf '%s\\n' \"\$*\" >> \"\$(dirname \"\$0\")/calls\"\n"); setExecutable(true) }
        val pb = ProcessBuilder("sh", "-c", c).directory(dir).redirectErrorStream(true); pb.environment()["PATH"] = bin.absolutePath + ":" + System.getenv("PATH")
        pb.start().inputStream.readBytes(); 
        val calls = java.io.File(bin, "calls").readText()
        assertTrue(calls, calls.contains("-t =a b'\$(touch X):")); assertEquals("nothing executed", 0, dir.list()!!.size)
    }

    @Test fun capturesAreSplitPerSessionWithTheirIdleTime() {
        val T = TMUX_SEP
        val out = "N$T" + "1000\nB$T" + "hc$T" + "hc-a\nA$T" + "999\nline one\n✻ Thinking… (esc to interrupt)\nE$T\nB$T" + "hc$T" + "hc-b\nA$T" + "900\nuser@h:~$ \nE$T\n"
        val m = parseCaptures(out, 0)
        assertEquals(SessionState.WORKING, stateOf(m, TmuxRef("hc", "hc-a", 0))); assertEquals(SessionState.DONE, stateOf(m, TmuxRef("hc", "hc-b", 0))); assertNull(stateOf(m, TmuxRef("hc", "hc-c", 0)))
        assertNull(stateOf(m, null))
    }

    @Test fun markerLinesWithTooFewOrTooManyFieldsAreSkipped() {
        val T = TMUX_SEP
        assertTrue(parseCaptures("B$T" + "hc\nA$T" + "5\nuser@h:~$ \nE$T\n", 0).isEmpty())
        assertTrue(parseCaptures("B$T" + "hc$T" + "hc-a$T" + "extra\nA$T" + "5\nuser@h:~$ \nE$T\n", 0).isEmpty())
    }

    @Test fun aBrokenBlockIsSkipped() = assertTrue(parseCaptures("B$TMUX_SEP" + "x\nstuff\n", 0).isEmpty())

    // --- 5-hour limit: only what Claude Code documents for its status line
    private val docJson = """{"five_hour":{"used_percentage":23.5,"resets_at":1738425600},"seven_day":{"used_percentage":41.2,"resets_at":1738857600}}"""

    @Test fun theFiveHourWindowIsReadFromTheDocumentedFields() {
        val f = parseFiveHour(docJson, 1738420000)!!
        assertEquals(23.5, f.usedPercent, 0.0); assertEquals(1738425600L, f.resetsAt)
        assertNotNull(parseFiveHour("""{"rate_limits":$docJson}""", 1738420000)) // as the status line script saves it
    }

    @Test fun anElapsedWindowAbsentFieldsOrJunkMeanNotAvailable() {
        assertNull(parseFiveHour(docJson, 1738425600)) // reset time reached: the window is gone
        assertNull(parseFiveHour("""{"seven_day":{"used_percentage":1,"resets_at":9999999999}}""", 0)); assertNull(parseFiveHour("", 0)); assertNull(parseFiveHour("not json", 0))
        assertNull(parseFiveHour("""{"five_hour":{"used_percentage":5}}""", 0)) // no reset time: not shown
    }

    @Test fun aWindowWithoutAPercentageIsNotShown() = assertNull(parseFiveHour("""{"five_hour":{"resets_at":99}}""", 0))

    @Test fun percentIsKeptInsideZeroToHundred() = assertEquals(100.0, parseFiveHour("""{"five_hour":{"used_percentage":250,"resets_at":99}}""", 0)!!.usedPercent, 0.0)

    @Test fun theHelperScriptOnlyWritesTheLimitsFileAndRunsInSh() {
        assertTrue(STATUSLINE_SCRIPT.startsWith("#!/bin/sh")); assertTrue(STATUSLINE_SCRIPT.contains("rate_limits")); assertTrue(!STATUSLINE_SCRIPT.contains("settings.json"))
        assertTrue(LIMITS_COMMAND.startsWith("sh -c "))
    }
}
