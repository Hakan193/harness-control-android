package io.harnesscontrol.app.subagents

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Invented data in the format of the transcripts of Claude Code (one JSON object per line, `type`, `timestamp`, `message.content[]`). */
class SubagentsTest {
    private val fakeToken = "ghp_" + "A1b2C3d4".repeat(5)
    private val dir = "/home/u/.claude/projects/-home-u-work/0a1b2c3d-1111-2222-3333-444455556666/subagents"

    private fun tool(ts: String, name: String, input: String) =
        """{"type":"assistant","timestamp":"$ts","message":{"role":"assistant","model":"claude-sonnet-5-5","content":[{"type":"tool_use","id":"t1","name":"$name","input":$input}],"stop_reason":"tool_use"}}"""

    private fun result(ts: String) = """{"type":"user","timestamp":"$ts","message":{"role":"user","content":[{"type":"tool_result","tool_use_id":"t1","content":"ok"}]}}"""
    private fun text(ts: String, t: String) = """{"type":"assistant","timestamp":"$ts","message":{"role":"assistant","model":"claude-sonnet-5-5","content":[{"type":"text","text":"$t"}],"stop_reason":"end_turn"}}"""
    private fun thinking(ts: String) = """{"type":"assistant","timestamp":"$ts","message":{"role":"assistant","content":[{"type":"thinking","thinking":"hm"}]}}"""

    // ---- Path of the transcript
    @Test fun transcriptPathIsRead() {
        assertEquals("/a/projects/p/s.jsonl", transcriptPathOf("""{"session_id":"x","transcript_path":"/a/projects/p/s.jsonl","kontext":{}}"""))
        assertNull(transcriptPathOf("""{"session_id":"x"}"""))
        assertNull(transcriptPathOf("""{"transcript_path":""}"""))
        assertNull(transcriptPathOf("not json"))
        assertNull(transcriptPathOf(""))
    }

    @Test fun dirComesFromTheMainTranscript() {
        assertEquals(dir, subagentsDir("/home/u/.claude/projects/-home-u-work/0a1b2c3d-1111-2222-3333-444455556666.jsonl"))
    }

    @Test fun pathBreakoutIsRefused() {
        val bad = listOf(
            "/home/u/.claude/projects/../../../etc/x.jsonl", "/home/u/.claude/projects/-p/../s.jsonl", "/home/u/.claude/projects/-p/s/../t.jsonl",
            "projects/-p/s.jsonl", "/home/u/.claude/other/-p/s.jsonl", "/home/u/.claude/projects/-p/s.txt", "/home/u/.claude/projects/-p/s s.jsonl",
            "/home/u/.claude/projects/-p/s;rm.jsonl", "/home/u/.claude/projects/-p/s'.jsonl", "/home/u/.claude/projects/-p/\$(x).jsonl", "/home/u/.claude/projects/-p/s.jsonl\n",
            "/home/u/.claude/projects/-p/sub/s.jsonl", "/home/u/.claude/projects//s.jsonl", "",
        )
        for (b in bad) assertNull("accepted: $b", subagentsDir(b))
    }

    @Test fun commandsOnlyForValidIds() {
        assertNotNull(detailCommand(dir, "a0015e5a82b9202b4"))
        for (id in listOf("", "../x", "a b", "a'b", "a;b", "a/b", "a\$b", "x".repeat(65))) assertNull("accepted: $id", detailCommand(dir, id))
        assertNotNull(detailCommand(dir, "x".repeat(64)))
        assertNull(detailCommand("/home/u/../x", "abc"))
        assertNull(listCommand("/home/u/../x"))
    }

    @Test fun commandsReadOnlyTheEndOfAFile() {
        val d = detailCommand(dir, "abc")!!
        assertTrue(d, d.contains("tail -c 65536"))
        assertFalse(d, d.contains("cat "))
        val l = listCommand(dir)!!
        assertTrue(l, l.contains("head -c 65536") && l.contains("tail -c 4096") && l.contains("head -30"))
        assertFalse(l, l.contains("cat "))
    }

    // ---- State
    private val now = 10_000_000L

    @Test fun finishedWins() {
        assertEquals(AgentState.DONE, agentState(true, false, now - 3_600_000, now, 0))
        assertEquals(AgentState.DONE, agentState(true, true, now, now, null))
    }

    @Test fun interruptedIsAborted() {
        assertEquals(AgentState.ABORTED, agentState(null, true, now - 1000, now, 1))
        assertEquals(AgentState.ABORTED, agentState(false, true, now, now, null))
    }

    @Test fun recentWriteIsRunning() {
        assertEquals(AgentState.RUNNING, agentState(null, false, now - 5_000, now, null))
        assertEquals(AgentState.RUNNING, agentState(null, false, null, now, 1))
    }

    @Test fun silentForTenMinutesIsAborted() {
        assertEquals(AgentState.RUNNING, agentState(null, false, now - 600_000, now, null))
        assertEquals(AgentState.ABORTED, agentState(null, false, now - 600_001, now, null))
    }

    @Test fun channelSaysNoneRunning() {
        assertEquals(AgentState.RUNNING, agentState(null, false, now - 30_000, now, 0))
        assertEquals(AgentState.ABORTED, agentState(null, false, now - 30_001, now, 0))
        assertEquals(AgentState.RUNNING, agentState(null, false, now - 30_001, now, 2))
    }

    // ---- List
    private val meta1 = """{"agentType":"general-purpose","description":"Fix the parser","model":"sonnet","finished":true}"""
    private val meta2 = """{"agentType":"Explore","description":"Look around","model":"haiku"}"""

    @Test fun listIsParsed() {
        val out = "@@\ta0015e5a82b9202b4\t1765951800\t2026-12-17T06:07:34.147Z\t0\n$meta1\n" +
            "@@\tb22\t1765952100\t2026-12-17T06:10:00.000Z\t0\n$meta2\n"
        val l = parseList(out, 1765952110_000L, null)
        assertEquals(2, l.size)
        val run = l[0]
        assertEquals("b22", run.id); assertEquals(AgentState.RUNNING, run.state); assertEquals("Explore", run.type); assertEquals("Look around", run.description); assertEquals("haiku", run.model)
        assertEquals(1765952100_000L, run.lastMs)
        assertEquals(java.time.Instant.parse("2026-12-17T06:10:00.000Z").toEpochMilli(), run.startMs)
        val done = l[1]
        assertEquals("a0015e5a82b9202b4", done.id); assertEquals(AgentState.DONE, done.state); assertEquals("Fix the parser", done.description)
    }

    @Test fun listIgnoresGarbageAndBadIds() {
        val out = "noise\n@@\t../x\t1\t2026-12-17T06:07:34Z\t0\n$meta1\n@@\tok1\tnotanumber\t\t1\n{kaputt\n@@\tok2\t1765952100\t\t0\n"
        val l = parseList(out, 1765952110_000L, null)
        assertEquals(listOf("ok1", "ok2"), l.map { it.id }.sorted())
        val ok1 = l.first { it.id == "ok1" }
        assertEquals(AgentState.ABORTED, ok1.state); assertNull(ok1.startMs); assertNull(ok1.lastMs); assertEquals("", ok1.description)
    }

    @Test fun listOrdersRunningFirstThenNewest() {
        val out = "@@\told\t100\t\t0\n$meta1\n@@\tnew\t300\t\t0\n$meta1\n@@\trun\t200\t\t0\n$meta2\n"
        assertEquals(listOf("run", "new", "old"), parseList(out, 200_000L, null).map { it.id })
    }

    @Test fun listClipsTheDescription() {
        val long = "x".repeat(300)
        val out = "@@\ta1\t100\t\t0\n{\"description\":\"$long\",\"finished\":true}\n"
        assertEquals(120, parseList(out, 1L, null)[0].description.length)
    }

    // ---- Detail
    @Test fun stepsAndTimes() {
        val out = listOf(
            tool("2026-12-17T06:07:34.000Z", "Read", """{"file_path":"/src/a.kt","offset":3}"""), result("2026-12-17T06:07:35.000Z"),
            tool("2026-12-17T06:07:36.500Z", "Bash", """{"command":"ls   -la\n  /tmp","description":"list"}"""), result("2026-12-17T06:07:37.000Z"),
            tool("2026-12-17T06:07:38.000Z", "Grep", """{"pattern":"foo.*bar","path":"/src"}"""),
            tool("2026-12-17T06:07:39.000Z", "mcp__x__y", """{"n":1}"""),
        ).joinToString("\n")
        val d = parseDetail(out)
        assertEquals(listOf("Read", "Bash", "Grep", "mcp__x__y"), d.steps.map { it.tool })
        assertEquals(listOf("/src/a.kt", "ls -la /tmp", "foo.*bar", ""), d.steps.map { it.text })
        assertEquals(java.time.Instant.parse("2026-12-17T06:07:36.500Z").toEpochMilli(), d.steps[1].timeMs)
        assertEquals("claude-sonnet-5-5", d.model)
        assertNull(d.report)
    }

    @Test fun brokenLinesDoNotCrash() {
        val cut = """x":"a.kt"}}]},"timestamp":"2026-12-17T06:07:34.000Z"}"""   // tail -c starts in the middle of a line
        val last = tool("2026-12-17T06:07:39.000Z", "Read", """{"file_path":"/b.kt"}""").dropLast(25)  // the last line is still being written
        val out = cut + "\n" + tool("2026-12-17T06:07:36.000Z", "Read", """{"file_path":"/a.kt"}""") + "\n\n   \n[1,2]\n{}\nnull\n" + last
        val d = parseDetail(out)
        assertEquals(listOf("/a.kt"), d.steps.map { it.text })
        assertEquals(0, parseDetail("").steps.size)
        assertEquals(0, parseDetail("{\"type\":\"assistant\"}\n{\"type\":\"assistant\",\"message\":5}").steps.size)
    }

    @Test fun reportIsTheLastAnswer() {
        val out = listOf(tool("2026-12-17T06:07:34.000Z", "Read", """{"file_path":"/a"}"""), result("2026-12-17T06:07:35.000Z"),
            text("2026-12-17T06:07:36.000Z", "between"), tool("2026-12-17T06:07:37.000Z", "Read", """{"file_path":"/b"}"""), result("2026-12-17T06:07:38.000Z"),
            thinking("2026-12-17T06:07:39.000Z"), text("2026-12-17T06:07:40.000Z", "All done: 3 files.")).joinToString("\n")
        assertEquals("All done: 3 files.", parseDetail(out).report)
        assertNull("a tool call after the text", parseDetail(out + "\n" + tool("2026-12-17T06:07:41.000Z", "Bash", """{"command":"x"}""")).report)
        assertEquals("a thinking line after the text changes nothing", "All done: 3 files.", parseDetail(out + "\n" + thinking("2026-12-17T06:07:41.000Z")).report)
    }

    @Test fun onlyTheLastFortySteps() {
        val out = (1..45).joinToString("\n") { tool("2026-12-17T06:07:34.000Z", "Read", """{"file_path":"/f$it"}""") }
        val s = parseDetail(out).steps
        assertEquals(40, s.size); assertEquals("/f6", s.first().text); assertEquals("/f45", s.last().text)
    }

    // ---- Masking and clipping
    @Test fun secretsAreMasked() {
        val m = maskSecrets("curl -H 'x: $fakeToken' https://example.org")
        assertFalse(m, m.contains("ghp_")); assertTrue(m, m.startsWith("curl -H 'x: ") && m.endsWith("' https://example.org"))
        assertEquals("nothing here", maskSecrets("nothing here"))
    }

    @Test fun secretInAToolCallAndInTheReportIsMasked() {
        val d = parseDetail(tool("2026-12-17T06:07:34.000Z", "Bash", """{"command":"export GITHUB_TOKEN=$fakeToken && git push"}""") + "\n" + text("2026-12-17T06:07:40.000Z", "key was $fakeToken ok"))
        assertFalse(d.steps[0].text, d.steps[0].text.contains(fakeToken)); assertFalse(d.steps[0].text.contains("A1b2C3d4"))
        assertFalse(d.report!!, d.report!!.contains("A1b2C3d4"))
    }

    @Test fun aSecretCutByClippingStaysMasked() {
        val cmd = "x".repeat(190) + " " + fakeToken
        val s = parseDetail(tool("2026-12-17T06:07:34.000Z", "Bash", """{"command":"$cmd"}""")).steps[0].text
        assertFalse(s, s.contains("ghp_")); assertFalse(s, s.contains("A1b2"))
        assertTrue(s.length <= 200)
    }

    @Test fun clipLimit() {
        assertEquals("a".repeat(200), clip("a".repeat(200), 200))
        assertEquals("a".repeat(199) + "…", clip("a".repeat(201), 200))
        assertEquals("", clip("", 200))
    }

    @Test fun toolTextIsClipped() {
        val s = parseDetail(tool("2026-12-17T06:07:34.000Z", "Read", """{"file_path":"/${"d".repeat(400)}"}""")).steps[0].text
        assertEquals(200, s.length)
    }

    // ---- Duration
    private fun info(state: AgentState, start: Long?, last: Long?) = AgentInfo("a", "t", "d", null, state, start, last)

    @Test fun durationOfRunningUsesNow() {
        assertEquals(5_000L, durationMs(info(AgentState.RUNNING, 1_000, 3_000), 6_000))
    }

    @Test fun durationOfEndedUsesLastWrite() {
        assertEquals(2_000L, durationMs(info(AgentState.DONE, 1_000, 3_000), 60_000))
        assertEquals(2_000L, durationMs(info(AgentState.ABORTED, 1_000, 3_000), 60_000))
        assertNull(durationMs(info(AgentState.DONE, null, 3_000), 60_000))
        assertNull(durationMs(info(AgentState.DONE, 1_000, null), 60_000))
        assertEquals(0L, durationMs(info(AgentState.RUNNING, 9_000, 9_000), 6_000))
    }

    @Test fun durationText() {
        assertEquals("0 s", formatDuration(-5))
        assertEquals("0 s", formatDuration(999))
        assertEquals("45 s", formatDuration(45_000))
        assertEquals("59 s", formatDuration(59_999))
        assertEquals("1 min 0 s", formatDuration(60_000))
        assertEquals("3 min 12 s", formatDuration(192_000))
        assertEquals("59 min 59 s", formatDuration(3_599_000))
        assertEquals("1 h 05 min", formatDuration(3_900_000))
    }

    @Test fun clockLabelTodayAndOtherDay() {
        val utc = java.time.ZoneOffset.UTC
        val t = java.time.Instant.parse("2026-12-17T06:07:09Z").toEpochMilli()
        assertEquals("06:07:09", clockLabel(t, java.time.Instant.parse("2026-12-17T23:59:59Z").toEpochMilli(), utc))
        assertEquals("17.12. 06:07:09", clockLabel(t, java.time.Instant.parse("2026-12-18T00:00:00Z").toEpochMilli(), utc))
        assertEquals("06:07:09", clockLabel(t, java.time.Instant.parse("2026-12-17T00:00:00Z").toEpochMilli(), utc))
    }
}
