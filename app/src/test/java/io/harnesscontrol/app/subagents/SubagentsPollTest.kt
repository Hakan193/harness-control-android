package io.harnesscontrol.app.subagents

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SubagentsPollTest {
    private val main = "/home/u/.claude/projects/-home-u/0a1b2c3d-1111.jsonl"
    private val dir = "/home/u/.claude/projects/-home-u/0a1b2c3d-1111/subagents"
    private val list = "@@\ta1\t100\t2026-12-17T06:07:34.000Z\t0\n{\"description\":\"d\",\"finished\":true}\n"
    private val tail = """{"type":"assistant","timestamp":"2026-12-17T06:07:34.000Z","message":{"role":"assistant","content":[{"type":"tool_use","name":"Read","input":{"file_path":"/a"}}]}}"""

    private class Fake(val usage: String?, val listOut: String?, val tailOut: String?) {
        val cmds = mutableListOf<String>()
        suspend fun run(c: String): String? { cmds += c; return if ("ls -t" in c) listOut else if ("tail -c 65536" in c) tailOut else usage }
    }

    private fun poll(f: Fake, dir: String? = null, open: String? = null) = runBlocking { pollSubagents(f::run, "s1", dir, open, null, 200_000L) }

    @Test fun listAndTheOpenOne() {
        val f = Fake("""{"transcript_path":"$main"}""", list, tail)
        val s = poll(f, open = "a1")
        assertNull(s.problem); assertEquals(dir, s.dir)
        assertEquals(listOf("a1"), s.list!!.map { it.id })
        assertEquals(listOf("Read"), s.detail!!.steps.map { it.tool })
        assertEquals(3, f.cmds.size)
    }

    @Test fun withoutAnOpenOneNoDetailIsRead() {
        val f = Fake("""{"transcript_path":"$main"}""", list, tail)
        assertNull(poll(f).detail)
        assertTrue(f.cmds.none { "tail -c 65536" in it })
    }

    @Test fun knownFolderIsNotLookedUpAgain() {
        val f = Fake(null, list, tail)
        assertEquals(1, poll(f, dir = dir).list!!.size)
        assertEquals(1, f.cmds.size)
    }

    @Test fun noPathMeansNoData() {
        assertEquals(Problem.NO_DATA, poll(Fake("""{"kontext":{}}""", list, tail)).problem)
        assertEquals(Problem.NO_DATA, poll(Fake("", list, tail)).problem)
    }

    @Test fun pathBreakoutAsksNothingMore() {
        val f = Fake("""{"transcript_path":"/home/u/.claude/projects/../../etc/x.jsonl"}""", list, tail)
        val s = poll(f)
        assertEquals(Problem.NO_DATA, s.problem); assertNull(s.list); assertEquals(1, f.cmds.size)
    }

    @Test fun serverNotReachable() {
        assertEquals(Problem.UNREADABLE, poll(Fake(null, list, tail)).problem)
        val s = poll(Fake("""{"transcript_path":"$main"}""", null, tail))
        assertEquals(Problem.UNREADABLE, s.problem); assertEquals(dir, s.dir)
    }

    @Test fun detailMayFailWithoutLosingTheList() {
        val s = poll(Fake("""{"transcript_path":"$main"}""", list, null), open = "a1")
        assertNull(s.problem); assertNotNull(s.list); assertNull(s.detail)
    }

    @Test fun badSessionNameAsksNothing() {
        val f = Fake("""{"transcript_path":"$main"}""", list, tail)
        val s = runBlocking { pollSubagents(f::run, "a;b", null, null, null, 1L) }
        assertEquals(Problem.NO_DATA, s.problem); assertTrue(f.cmds.isEmpty())
    }
}
