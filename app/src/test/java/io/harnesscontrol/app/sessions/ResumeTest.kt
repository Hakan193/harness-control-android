package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The list of earlier conversations. The list command runs with the real `sh` against a home folder made of hand-built transcripts
 * (the format as Claude Code and Codex write it, but invented text: no real session is read), and its output goes through the real parser.
 */
class ResumeTest {
    @get:Rule val tmp = TemporaryFolder()
    private val claude = HARNESSES.first { it.id == "claude" }
    private val codex = HARNESSES.first { it.id == "codex" }
    private val aider = HARNESSES.first { it.id == "aider" }

    private fun runIn(home: File, cmd: String): String {
        val pb = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).directory(tmp.newFolder())
        pb.environment()["HOME"] = home.absolutePath
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private val sid1 = "11111111-aaaa-4bbb-8ccc-000000000001"
    private val sid2 = "22222222-aaaa-4bbb-8ccc-000000000002"
    private val sid3 = "33333333-aaaa-4bbb-8ccc-000000000003"
    private val folder = "/work/my_proj.v2"

    private fun userLine(content: String, meta: Boolean = false) = """{"parentUuid":null,"isSidechain":false,"type":"user",${if (meta) "\"isMeta\":true," else ""}"message":{"role":"user","content":$content},"uuid":"u","timestamp":"2026-12-01T10:00:00Z"}"""
    private fun asst(text: String) = """{"type":"assistant","message":{"role":"assistant","content":[{"type":"text","text":"$text"}]},"uuid":"a"}"""

    /** A Claude home with three sessions of [folder], one agent file, one of another folder. Modified times: sid1 oldest, sid3 newest. */
    private fun claudeHome(): File {
        val home = tmp.newFolder("home"); val d = File(home, ".claude/projects/" + claudeProjectDirName(folder)).also { it.mkdirs() }
        File(d, "$sid1.jsonl").also { it.writeText(listOf(userLine("\"Hinweis des Systems, kein Prompt des Nutzers\"", meta = true), userLine("\"<command-name>/clear</command-name>\""), userLine("\"Bitte baue den Login mit  Umlauten: äöü\\nund eine zweite Zeile\""), asst("Gern."), userLine("\"danke\"")).joinToString("\n") + "\n") }.setLastModified(1_000_000_000_000)
        File(d, "$sid2.jsonl").also { it.writeText(listOf(userLine("""[{"type":"tool_result","content":"x"}]"""), userLine("""[{"type":"text","text":"Zweite Sitzung, Frage mit Array-Inhalt"}]"""), asst("Antwort")).joinToString("\n") + "\n") }.setLastModified(1_000_000_500_000)
        File(d, "$sid3.jsonl").also { it.writeText("this line is not json at all\n" + userLine("\"" + "x".repeat(25000) + "\"") + "\n" + asst("nur ein Assistent") + "\n") }.setLastModified(1_000_001_000_000)
        File(d, "agent-abc123.jsonl").writeText(userLine("\"sidechain, never listed\"") + "\n")
        File(home, ".claude/projects/-other-folder").mkdirs(); File(home, ".claude/projects/-other-folder/$sid1.jsonl").writeText(userLine("\"other folder\"") + "\n")
        return home
    }

    @Test fun claudeProjectFolderNameReplacesEveryCharacterThatIsNotALetterOrDigit() {
        assertEquals("-home-user-projects-example-app", claudeProjectDirName("/home/user/projects/example-app"))
        assertEquals("-work-my-proj-v2", claudeProjectDirName("/work/my_proj.v2"))
        assertEquals("-tmp-some-dir--3rqf6pj", claudeProjectDirName("/tmp/some-dir-/3rqf6pj"))
    }

    @Test fun claudeListShowsTheSessionsOfThisFolderNewestFirstWithTheirFirstRealMessage() {
        val home = claudeHome()
        val cmd = listResumeCommand(claude, folder)!!
        val list = parseResumeList(claude, runIn(home, cmd))
        assertEquals(listOf(sid3, sid2, sid1), list.map { it.id }) // newest first; no agent file, nothing of the other folder
        val s1 = list.first { it.id == sid1 }; val s2 = list.first { it.id == sid2 }; val s3 = list.first { it.id == sid3 }
        assertEquals("Bitte baue den Login mit Umlauten: äöü und eine zweite Zeile", s1.first) // the meta line and the slash command are skipped, white space is one blank
        assertEquals("Zweite Sitzung, Frage mit Array-Inhalt", s2.first) // content as array, the tool result before it is skipped
        assertNull(s3.first) // the only long line is not read (more than 20000 characters), the line that is no JSON is ignored
        assertEquals(1_000_000_000L, s1.modified); assertEquals(1_000_001_000L, s3.modified)
        assertEquals(4, s1.entries) // user and assistant lines, the meta line not counted: command, request, answer, thanks
        assertEquals(2, s3.entries) // a line that is no JSON is no entry; the long line is one
        assertTrue(s1.bytes > 100); assertTrue(s3.bytes > 25000)
    }

    @Test fun aSlashAtTheEndOfTheFolderTypedInTheDialogDoesNotMatter() {
        assertEquals(listOf(sid3, sid2, sid1), parseResumeList(claude, runIn(claudeHome(), listResumeCommand(claude, "$folder/")!!)).map { it.id })
        assertEquals(listOf(cx2, cx1), parseResumeList(codex, runIn(codexHome(), listResumeCommand(codex, "$folder//")!!)).map { it.id })
    }

    @Test fun claudeListIsAtMostTheLimitAndEmptyWithoutAProjectFolder() {
        val home = claudeHome()
        assertEquals(listOf(sid3, sid2), parseResumeList(claude, runIn(home, listResumeCommand(claude, folder, 2)!!)).map { it.id }) // the limit keeps the NEWEST ones
        assertEquals(emptyList<ResumeEntry>(), parseResumeList(claude, runIn(home, listResumeCommand(claude, "/nowhere")!!)))
    }

    @Test fun aFolderFullOfShellSyntaxIsOnlyEverAName() {
        val home = tmp.newFolder("h2"); val u = System.nanoTime()
        val nasty = "/x/\$(touch PWNED-$u); 'q' \"d\" `touch PWNED2-$u`"
        runIn(home, listResumeCommand(claude, nasty)!!); runIn(home, listResumeCommand(codex, nasty)!!)
        assertEquals(emptyList<String>(), tmp.root.walkTopDown().filter { it.name.startsWith("PWNED") }.map { it.path }.toList()) // every command ran in a folder below tmp.root
    }

    private val cx1 = "019aaaaa-1111-7000-8000-00000000000a"
    private val cx2 = "019aaaaa-2222-7000-8000-00000000000b"
    private fun meta(id: String, cwd: String) = """{"timestamp":"2026-12-01T10:00:00.000Z","type":"session_meta","payload":{"id":"$id","cwd":"$cwd","originator":"codex_cli_rs","instructions":"${"long ".repeat(500)}"}}"""
    private fun userMsg(m: String) = """{"timestamp":"2026-12-01T10:00:01.000Z","type":"event_msg","payload":{"type":"user_message","message":"$m"}}"""
    private fun agentMsg(m: String) = """{"timestamp":"2026-12-01T10:00:02.000Z","type":"event_msg","payload":{"type":"agent_message","message":"$m"}}"""
    private fun envMsg() = """{"timestamp":"2026-12-01T10:00:00.500Z","type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"<environment_context>cwd</environment_context>"}]}}"""

    private fun codexHome(): File {
        val home = tmp.newFolder("chome"); val d = File(home, ".codex/sessions/2026/12/01").also { it.mkdirs() }
        File(d, "rollout-2026-12-01T10-00-00-$cx1.jsonl").also { it.writeText(listOf(meta(cx1, folder), envMsg(), userMsg("Erste Codex-Frage mit \\\"Anführungszeichen\\\""), agentMsg("ok"), userMsg("zweite")).joinToString("\n") + "\n") }
        val d2 = File(home, ".codex/sessions/2026/12/05").also { it.mkdirs() }
        File(d2, "rollout-2026-12-05T09-00-00-$cx2.jsonl").writeText(listOf(meta(cx2, folder), """{"type":"response_item","payload":{"type":"message","role":"user","content":[{"type":"input_text","text":"Nur im alten Format"}]}}""").joinToString("\n") + "\n")
        File(d2, "rollout-2026-12-05T11-00-00-019aaaaa-3333-7000-8000-00000000000c.jsonl").writeText(listOf(meta("019aaaaa-3333-7000-8000-00000000000c", "/anderer/ordner"), userMsg("fremd")).joinToString("\n") + "\n")
        return home
    }

    @Test fun codexListShowsTheSessionsOfThisFolderNewestFirstWithIdFromTheFileName() {
        val list = parseResumeList(codex, runIn(codexHome(), listResumeCommand(codex, folder)!!))
        assertEquals(listOf(cx2, cx1), list.map { it.id }) // sorted by the date in the path; the session of the other folder is not listed
        assertEquals("Erste Codex-Frage mit \"Anführungszeichen\"", list.first { it.id == cx1 }.first)
        assertEquals("Nur im alten Format", list.first { it.id == cx2 }.first) // no user_message events: the user message of the older format
        assertEquals(3, list.first { it.id == cx1 }.entries)
    }

    @Test fun otherAgentsHaveNoList() {
        assertNull(listResumeCommand(aider, folder)); assertFalse(supportsResume(aider))
        assertTrue(supportsResume(claude)); assertTrue(supportsResume(codex))
        assertEquals(emptyList<ResumeEntry>(), parseResumeList(claude, ""))
    }

    @Test fun theParserIgnoresLinesItDoesNotUnderstand() {
        val out = "garbage\nS\tnot-an-id!\t1\t2\t3\nS\t$sid1\tabc\t-\t\nU\t{broken\nS\t$sid2\t5\t6\t7\nU\t" + userLine("\"hallo\"") + "\n"
        val l = parseResumeList(claude, out)
        assertEquals(listOf(sid1, sid2), l.map { it.id }.sortedBy { it }) // a bad id is dropped; bad numbers become 0
        assertEquals(0L, l.first { it.id == sid1 }.modified); assertNull(l.first { it.id == sid1 }.first)
        assertEquals("hallo", l.first { it.id == sid2 }.first)
    }

    @Test fun theParserSortsNewestFirst() {
        val out = "S\t$sid1\t100\t1\t1\nS\t$sid2\t300\t1\t1\nS\t$sid3\t200\t1\t1\n"
        assertEquals(listOf(sid2, sid3, sid1), parseResumeList(claude, out).map { it.id })
    }

    @Test fun aCodexFolderWithAQuoteAndABackslashIsFoundByItsEscapedName() {
        val home = tmp.newFolder("qhome"); val odd = "/w/a\"b\\c"
        val d = File(home, ".codex/sessions/2026/12/01").also { it.mkdirs() }
        File(d, "rollout-2026-12-01T10-00-00-$cx1.jsonl").writeText(meta(cx1, odd.replace("\\", "\\\\").replace("\"", "\\\"")) + "\n" + userMsg("hi") + "\n")
        assertEquals(listOf(cx1), parseResumeList(codex, runIn(home, listResumeCommand(codex, odd)!!)).map { it.id })
    }

    @Test fun theFirstMessageIsOneLineAndCut() {
        assertEquals("a b c", shortFirst("  a\n\n b\t c  "))
        assertEquals("x".repeat(89) + "…", shortFirst("x".repeat(500), 90))
        assertEquals("ab", shortFirst("ab", 90))
        assertEquals("😀".repeat(3) + "…", shortFirst("😀".repeat(50), 7)) // a pair of surrogates is never cut in two
        assertEquals("😀".repeat(2) + "…", shortFirst("😀".repeat(50), 6))
    }

    @Test fun onlyPlainIdsMayReachTheCommandLine() {
        assertTrue(validResumeId(sid1)); assertTrue(validResumeId(cx1))
        for (bad in listOf("", "a b", "x;y", "\$(id)", "-rf", "a".repeat(100), "--help-me-please", "id'q", "../etc/passwd", "short")) assertFalse(bad, validResumeId(bad))
    }

    @Test fun resumeBecomesTheAgentsOwnSwitchAndReplacesContinue() {
        val o = StartOptions().toggled("continue", true).with("model", "opus")
        val c = withResume(o, sid1)
        assertEquals(sid1, c.value("resume")); assertFalse(c.on("continue"))
        val cw = agentWords(resumeProfile(claude, c), "/bin/claude", c, withChannel = false)!!.words
        assertEquals(listOf("/bin/claude", "--model", "opus", "--resume", sid1, "--permission-mode", "default"), cw)
        assertTrue("--continue" !in cw)
        // Codex: `resume <id>` stands right behind the program, before the other switches
        val xo = withResume(StartOptions().toggled("continue", true).toggled("bypass", true), cx1)
        assertEquals(listOf("/bin/codex", "resume", cx1, "--dangerously-bypass-approvals-and-sandbox"), agentWords(resumeProfile(codex, xo), "/bin/codex", xo, withChannel = false)!!.words)
        // even if the user switches Continue on again afterwards, the chosen conversation wins and `resume --last` never goes in
        val again = xo.toggled("continue", true)
        val w = agentWords(resumeProfile(codex, again), "/bin/codex", again, withChannel = false)!!.words
        assertTrue("--last" !in w); assertEquals(1, w.count { it == "resume" })
        // without a choice nothing changes
        assertEquals(codex, resumeProfile(codex, StartOptions()))
        assertEquals(aider, resumeProfile(aider, StartOptions().with("resume", sid1)))
    }

    @Test fun anIdWithShellSyntaxIsRefusedAndNothingIsAdded() {
        val o = withResume(StartOptions(), "x;touch PWNED")
        assertNull(o.value("resume"))
        val raw = StartOptions().with("resume", "x;touch PWNED") // forced past the helper: the profile still adds nothing
        assertEquals(claude, resumeProfile(claude, raw))
    }

    @Test fun theChosenConversationIsNotKeptForTheNextStartOrARestart() {
        val f = File(tmp.newFolder(), "prefs.json"); val p = StartPrefs(f)
        val o = withResume(StartOptions().with("model", "opus"), sid1)
        p.saveLast("s1", "claude", o); p.saveSession("s1", "n1", Remembered("claude", "/x", o))
        assertNull(p.last("s1", "claude")!!.value("resume")); assertEquals("opus", p.last("s1", "claude")!!.value("model"))
        assertNull(p.session("s1", "n1")!!.options.value("resume"))
        assertFalse(f.readText().contains(sid1))
    }
}
