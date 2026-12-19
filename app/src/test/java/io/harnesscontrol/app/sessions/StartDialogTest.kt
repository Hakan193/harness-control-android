package io.harnesscontrol.app.sessions

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The start dialog: bypass, code mode, continue, model, effort, free fields, pre-command, generic profile, restart, usage. Run with the real `sh` and a stand-in `tmux`. */
class StartDialogTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun h(id: String) = HARNESSES.first { it.id == id }
    private val claude get() = h("claude")
    private val codex get() = h("codex")

    private fun on(vararg ids: String) = ids.fold(StartOptions()) { o, i -> o.toggled(i, true) }

    // ---- the words
    @Test fun claudeSwitchesBecomeParametersAndTheEnvironment() {
        val o = on("bypass", "code_mode", "continue").with("model", "opus").with("effort", "high")
        val w = agentWords(claude, "/u/claude", o)!!
        assertEquals(mapOf("CLAUDE_CODE_EXPERIMENTAL_CODE_MODE" to "1"), w.env)
        assertEquals(listOf("/u/claude", "--dangerously-skip-permissions", "--continue", "--model", "opus", "--effort", "high", "--dangerously-load-development-channels", "server:harness-control"), w.words)
    }

    @Test fun nothingSwitchedOnMeansOnlyTheChannelForClaudeAndNothingForTheOthers() {
        assertEquals(listOf("/u/claude", "--permission-mode", "default", "--dangerously-load-development-channels", "server:harness-control"), agentWords(claude, "/u/claude", StartOptions())!!.words) // the mode is told, see below
        assertEquals(listOf("/u/codex"), agentWords(codex, "/u/codex", StartOptions())!!.words)
        assertTrue(agentWords(claude, "/u/claude", StartOptions())!!.env.isEmpty()) // code mode is not on by itself
    }

    // ---- `defaultMode: bypassPermissions` in ~/.claude/settings.json beats the dialog, so with bypass off the command line names the mode
    @Test fun withBypassOffClaudeIsToldTheDefaultModeAndWithBypassOnNot() {
        val off = agentWords(claude, "/u/claude", StartOptions())!!.words
        assertEquals(listOf("--permission-mode", "default"), off.subList(off.indexOf("--permission-mode"), off.indexOf("--permission-mode") + 2))
        assertFalse(agentWords(claude, "/u/claude", on("bypass"))!!.words.contains("--permission-mode"))
        assertFalse("other agents get nothing", agentWords(codex, "/u/codex", StartOptions())!!.words.contains("--permission-mode"))
    }

    @Test fun aModeTheUserChoseIsNeverDoubledOrOverruled() {
        val own = agentWords(claude, "/u/claude", StartOptions().with("perm", "plan"))!!.words
        assertEquals(1, own.count { it == "--permission-mode" }); assertEquals("plan", own[own.indexOf("--permission-mode") + 1])
        val free = agentWords(claude, "/u/claude", StartOptions(extras = listOf(ExtraField("1", "--permission-mode acceptEdits"))))!!.words
        assertEquals(1, free.count { it == "--permission-mode" }); assertEquals("acceptEdits", free[free.indexOf("--permission-mode") + 1])
        assertEquals(0, agentWords(claude, "/u/claude", StartOptions(extras = listOf(ExtraField("1", "--dangerously-skip-permissions"))))!!.words.count { it == "--permission-mode" })
    }

    @Test fun codexContinuesWithResumeRightBehindTheProgram() {
        val w = agentWords(codex, "/u/codex", on("bypass", "continue").with("model", "gpt-x").with("effort", "high"))!!.words
        assertEquals(listOf("/u/codex", "resume", "--last", "--dangerously-bypass-approvals-and-sandbox", "--model", "gpt-x", "-c", "model_reasoning_effort=high"), w)
    }

    @Test fun codeModeIsOnlyForClaude() {
        for (p in HARNESSES) assertEquals(p.id, p.id == "claude", p.option("code_mode") != null)
        // a switch the profile does not have does nothing, even if it is in the values (a remembered choice of another agent)
        assertTrue(agentWords(codex, "/u/codex", on("code_mode"))!!.env.isEmpty())
    }

    @Test fun profilesAreDataWithTypedSwitches() {
        val known = setOf("bypass", "code_mode", "continue", "model", "effort", "perm", "approval")
        for (p in HARNESSES) for (o in p.options) {
            assertTrue("${p.id}.${o.id}", o.id in known)
            assertEquals("${p.id}.${o.id} %s only in value switches", o.type == OptType.VALUE, o.args.any { "%s" in it })
        }
        assertEquals(StatusKind.HOOKS, claude.status); assertEquals("Escape", claude.interruptKey)
        assertEquals(StatusKind.NOTIFY, codex.status); assertEquals("C-c", h("aider").interruptKey); assertEquals("C-c", codex.interruptKey)
        assertEquals(UsageSource.STATUSLINE, claude.usage); assertEquals(UsageSource.NONE, h("aider").usage)
        assertTrue(GENERIC_PROFILE.generic && GENERIC_PROFILE !in HARNESSES)
    }

    @Test fun freeFieldsKeepTheirOrderAndOffOnesAreLeftOut() {
        val o = StartOptions(extras = listOf(ExtraField("1", "--add-dir '/a b'"), ExtraField("2", "--nope", on = false), ExtraField("3", "; rm -rf x \$(id)")))
        val ok = o.copy(extras = o.extras.dropLast(1) + ExtraField("3", "--x 'a;b' \$(id) \"&& x\""))
        assertEquals(listOf("/u/codex", "--add-dir", "/a b", "--x", "a;b", "\$(id)", "&& x"), agentWords(codex, "/u/codex", ok)!!.words)
        assertNull(agentWords(codex, "/u/codex", StartOptions(extras = listOf(ExtraField("1", "'open")))))
        // no chaining: a word that is only an operator, a line break, a control character, too long, too many fields
        for (bad in listOf("a ; b", "a && b", "x | y", "a > f", "a\nb", "a\u0000b", "a\u0007", "x".repeat(MAX_EXTRA_CHARS + 1), "';'")) assertNull(bad, agentWords(codex, "/u/codex", StartOptions(extras = listOf(ExtraField("1", bad)))))
        assertNull(agentWords(codex, "/u/codex", StartOptions(extras = (0..MAX_EXTRAS).map { ExtraField("$it", "-v") })))
        assertNotNull(agentWords(codex, "/u/codex", StartOptions(extras = (1..MAX_EXTRAS).map { ExtraField("$it", "-v") })))
    }

    // ---- the real shell
    private fun bin(screen: String? = null): File {
        val b = tmp.newFolder("bin" + System.nanoTime())
        File(b, "tmux").apply { writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" >> \"\$d/tmux-calls\"; printf '\\n' >> \"\$d/tmux-calls\"\nfor a in \"\$@\"; do [ \"\$a\" = new-session ] && : > \"\$d/created\"; done\nfor a in \"\$@\"; do [ \"\$a\" = capture-pane ] && { [ -f \"\$d/screen\" ] && cat \"\$d/screen\"; exit 0; }; done\nfor a in \"\$@\"; do [ \"\$a\" = has-session ] && { [ -f \"\$d/created\" ] && exit 0 || exit 1; }; done\nexit 0\n"); setExecutable(true) }
        File(b, "hc-run").apply { writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" > \"\$d/hcrun-call\"; : > \"\$d/created\"\n"); setExecutable(true) }
        if (screen != null) File(b, "screen").writeText(screen)
        return b
    }

    private fun run(cmd: String, b: File, path: String = b.absolutePath + ":" + System.getenv("PATH")): String {
        val pb = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).directory(tmp.newFolder())
        pb.environment()["PATH"] = path; pb.environment()["HOME"] = tmp.root.absolutePath
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private fun hcrunWords(b: File) = File(b, "hcrun-call").readText().removeSuffix("\u0000").split('\u0000')
    private fun req(h: HarnessProfile, o: StartOptions, b: File, binary: String? = "/opt/bin/${h.binary}", folder: String = tmp.newFolder().absolutePath, name: String = "x") = StartRequest(h, binary, folder, o, name, File(b, "hc-run").absolutePath)

    @Test fun codeModeGoesInAsEnvironmentWordsAndHcRunIsToldTheTool() {
        val b = bin()
        assertEquals("HC_STARTED", run(buildStartCommand(req(claude, on("code_mode"), b)), b).trim())
        val w = hcrunWords(b)
        assertEquals(listOf("-d", "--socket", "hc", "--tool", "claude", "x", "--", "env", "CLAUDE_CODE_EXPERIMENTAL_CODE_MODE=1", "/opt/bin/claude"), w.take(10))
        // without hc-run: the same words in the tmux shell command
        val b2 = bin()
        run(buildStartCommand(StartRequest(claude, "/opt/bin/claude", tmp.newFolder().absolutePath, on("code_mode"), "y", null)), b2)
        val sc = File(b2, "tmux-calls").readText().split("\u0000\n").map { it.split('\u0000') }.first { "new-session" in it }.drop(8)
        assertEquals(listOf("--", "env", "CLAUDE_CODE_EXPERIMENTAL_CODE_MODE=1", "/opt/bin/claude"), sc.take(4))
    }

    @Test fun everyAgentGoesThroughHcRunWithItsOwnToolName() {
        val b = bin()
        run(buildStartCommand(req(codex, StartOptions(), b)), b)
        assertEquals(listOf("-d", "--socket", "hc", "--tool", "codex", "x", "--", "/opt/bin/codex"), hcrunWords(b))
    }

    @Test fun thePreCommandRunsBeforeTheAgentAndOnlyWhenItIsOn() {
        val b = bin(); val dir = tmp.newFolder("work")
        val agent = File(b, "agent").apply { writeText("#!/bin/sh\n[ -f \"$dir/pre-ran\" ] && echo after-pre > \"$dir/agent-saw\" || echo before-pre > \"$dir/agent-saw\"\nprintf '%s ' \"\$@\" >> \"$dir/agent-args\"\n"); setExecutable(true) }
        val o = StartOptions(pre = "touch ${dir}/pre-ran; export FOO=bar", preOn = true).copy(extras = listOf(ExtraField("1", "--a 'b c'")))
        run(buildStartCommand(req(aiderLike(), o, b, binary = agent.absolutePath)), b)
        val w = hcrunWords(b)
        assertEquals(listOf("sh", "-c"), w.subList(w.indexOf("--") + 1, w.indexOf("--") + 3)) // the pre-command is the only shell text, the words come after it
        ProcessBuilder(w.drop(w.indexOf("--") + 1)).directory(tmp.newFolder()).redirectErrorStream(true).start().waitFor() // what tmux does with the words
        assertEquals("after-pre", File(dir, "agent-saw").readText().trim())
        assertEquals("--a b c", File(dir, "agent-args").readText().trim())
        // switched off: no wrapper, no pre-command
        val b2 = bin(); run(buildStartCommand(req(aiderLike(), o.copy(preOn = false), b2, binary = "/x/aider")), b2)
        val w2 = hcrunWords(b2); assertEquals(listOf("/x/aider", "--a", "b c"), w2.drop(w2.indexOf("--") + 1))
    }

    @Test fun aFailingPreCommandKeepsTheAgentFromStarting() {
        val b = bin(); val dir = tmp.newFolder("w2")
        val agent = File(b, "agent").apply { writeText("#!/bin/sh\n: > \"$dir/agent-ran\"\n"); setExecutable(true) }
        run(buildStartCommand(req(aiderLike(), StartOptions(pre = "false", preOn = true), b, binary = agent.absolutePath)), b)
        val w = hcrunWords(b); ProcessBuilder(w.drop(w.indexOf("--") + 1)).start().waitFor()
        assertFalse(File(dir, "agent-ran").exists())
    }

    private fun aiderLike() = h("aider")

    @Test fun aGenericAgentIsALookedUpCommandAndAMissingOneIsTold() {
        val b = bin(); val g = GENERIC_PROFILE
        val prog = File(b, "myagent").apply { writeText("#!/bin/sh\n"); setExecutable(true) }
        val o = StartOptions(command = "myagent --flag 'a b'").toggled("bypass", true)
        assertEquals("HC_STARTED", run(buildStartCommand(req(g, o, b, binary = null)), b).trim())
        val w = hcrunWords(b)
        assertEquals(listOf("-d", "--socket", "hc", "--tool", "myagent", "x", "--", "sh", "-c"), w.take(9))
        assertEquals(listOf("sh", "myagent", "--flag", "a b"), w.drop(w.indexOf("--") + 1).drop(3)) // the profile has no switch of its own, only the command
        assertTrue(prog.exists())
        // not found on the server
        val b2 = bin()
        assertEquals(StartResult.NOT_INSTALLED, parseStart(run(buildStartCommand(req(g, StartOptions(command = "no-such-agent-xyz"), b2, binary = null)), b2)))
        assertEquals(StartResult.NOT_INSTALLED, parseStart(run(buildStartCommand(req(g, StartOptions(command = "x-\$(touch ${tmp.root}/PWNED_G)"), b2, binary = null)), b2)))
        assertFalse(File(tmp.root, "PWNED_G").exists())
        assertEquals("default", toolName(g, "/opt/My Agent")); assertEquals("myagent", toolName(g, "/opt/bin/MyAgent"))
        assertNull(agentWords(g, null, StartOptions(command = "")))
    }

    // ---- the one-time Code Mode question
    private fun waitFor(ms: Long = 8000, cond: () -> Boolean): Boolean { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { if (cond()) return true; Thread.sleep(100) }; return cond() }
    private fun sentKeys(b: File) = File(b, "tmux-calls").takeIf { it.exists() }?.readText().orEmpty().split("\u0000\n").map { it.split('\u0000') }.filter { "send-keys" in it }.map { it.last { s -> s.isNotEmpty() } }

    /** A stand-in tmux that shows the Code Mode question of Claude 2.1.346 (no numbers, the cursor ❯ on the first option); a Down key moves the cursor to "Yes". */
    private fun binCodeModeScreen(cursorOnYes: Boolean = false): File {
        val q = "  In Code Mode, Claude works by writing and running JavaScript.\n\n"
        val no = q + "  ❯ No, start without it\n    Yes, turn on Code Mode\n\n  enter to confirm · esc to start without it\n"
        val yes = q + "    No, start without it\n  ❯ Yes, turn on Code Mode\n\n  enter to confirm · esc to start without it\n"
        val b = bin(screen = if (cursorOnYes) yes else no)
        File(b, "screen-yes").writeText(yes)
        File(b, "tmux").apply { writeText(readText().replace("exit 0\n", "") + "\nfor a in \"\$@\"; do [ \"\$a\" = Down ] && cp \"\$d/screen-yes\" \"\$d/screen\"; done\nexit 0\n") }
        return b
    }

    @Test fun theCodeModeQuestionWithoutNumbersIsAnsweredByArrowAndEnter() {
        val b = binCodeModeScreen()
        assertEquals("HC_STARTED", run(buildStartCommand(req(claude, on("code_mode"), b)), b).trim())
        assertTrue("the cursor is on No: one Down, then Enter", waitFor { sentKeys(b) == listOf("Down", "Enter") })
        Thread.sleep(2500)
        assertEquals("then it is done", listOf("Down", "Enter"), sentKeys(b))
    }

    @Test fun whenTheCursorIsOnYesAlreadyOnlyEnterIsSent() {
        val b = binCodeModeScreen(cursorOnYes = true)
        run(buildStartCommand(req(claude, on("code_mode"), b)), b)
        assertTrue(waitFor { sentKeys(b).isNotEmpty() }); Thread.sleep(2500)
        assertEquals(listOf("Enter"), sentKeys(b))
    }

    @Test fun anotherQuestionOrCodeModeNotSwitchedOnIsNeverAnswered() {
        val other = bin(screen = "Do you want to proceed?\n ❯ 1. Yes\n   2. No\n Code Mode is on\n")
        run(buildStartCommand(req(claude, on("code_mode"), other)), other)
        Thread.sleep(2500); assertEquals(emptyList<String>(), sentKeys(other))
        val off = bin(screen = "❯ 1. Yes, turn on Code Mode\n")
        run(buildStartCommand(req(claude, StartOptions(), off)), off)
        Thread.sleep(2500); assertEquals(emptyList<String>(), sentKeys(off))
        val codexWith = bin(screen = "❯ 1. Yes, turn on Code Mode\n")
        run(buildStartCommand(req(codex, on("code_mode"), codexWith)), codexWith)
        Thread.sleep(2500); assertEquals(emptyList<String>(), sentKeys(codexWith))
    }

    // ---- remembering
    @Test fun theLastChoiceIsKeptPerServerAndAgentAndContinueNever() {
        val p = StartPrefs(File(tmp.root, "sub/prefs.json"))
        assertNull(p.last("s1", "claude"))
        val o = on("bypass", "continue").with("model", "opus").copy(extras = listOf(ExtraField("1", "--a 'b'", on = false)), pre = "echo hi", preOn = true)
        p.saveLast("s1", "claude", o)
        val back = StartPrefs(File(tmp.root, "sub/prefs.json")).last("s1", "claude")!!
        assertEquals(o.toggled("continue", false), back); assertFalse(back.on("continue"))
        assertNull(p.last("s2", "claude")); assertNull(p.last("s1", "codex"))
        File(tmp.root, "sub/prefs.json").writeText("{kaputt")
        assertNull(p.last("s1", "claude")) // damaged reads as nothing
    }

    @Test fun theFirstStartIsFilledWithTheRecommendedPresetsAndEachCanBeSwitchedOff() {
        val c = initialOptions(claude, null); assertEquals("high", c.value("effort")); assertTrue(c.on("bypass"))
        val x = initialOptions(codex, null); assertEquals(listOf("--no-alt-screen"), x.extras.map { it.text }); assertTrue(x.extras.single().on)
        assertEquals(listOf("/u/codex", "--dangerously-bypass-approvals-and-sandbox", "-c", "model_reasoning_effort=high", "--no-alt-screen"), agentWords(codex, "/u/codex", x)!!.words)
        assertEquals(listOf("/u/goose", "session", "--resume"), agentWords(h("goose"), "/u/goose", on("continue"))!!.words) // goose: the subcommand is part of the profile
        assertEquals(StartOptions(), initialOptions(h("amp"), null)) // nothing known: nothing preset
    }

    @Test fun theOwnerStartsWithBypassOnWhereTheAgentHasItAndWhatWasChosenWins() {
        assertTrue(initialOptions(claude, null).on("bypass")); assertTrue(initialOptions(codex, null).on("bypass"))
        assertFalse(initialOptions(h("goose"), null).on("bypass")) // no such switch
        assertFalse(initialOptions(claude, null, owner = false).on("bypass"))
        assertFalse(initialOptions(claude, StartOptions()).on("bypass")) // the owner switched it off the last time
        assertFalse(initialOptions(claude, on("continue")).on("continue"))
    }

    // ---- restart and take over
    private val installed = mapOf("claude" to "/u/claude", "codex" to "/u/codex", "hc-run" to "/u/hc-run", "tmux" to "/usr/bin/tmux")

    @Test fun aRestartRepeatsTheSwitchesTheSessionHadAndContinues() {
        val seen = ArrayList<String>(); var saved: Remembered? = null
        val svc = SessionService(exec = { seen += it; io.harnesscontrol.app.ssh.ExecResult(0, if ("display-message" in it) "/srv/bot\n" else "HC_STARTED") })
        val was = Remembered("codex", "/srv/bot", on("bypass").with("model", "gpt-x"))
        val r = runBlocking { svc.restartWithChannel("work", installed, null, was) { saved = it } }
        assertTrue(r is StartOutcome.Started)
        assertTrue(seen[1].contains("kill-session")); val start = seen[2]
        assertTrue(start, Regex("resume.{1,12}--last").containsMatchIn(start) && start.contains("--dangerously-bypass-approvals-and-sandbox") && start.contains("gpt-x") && start.contains("--tool") && Regex("--tool.{1,8}codex").containsMatchIn(start))
        assertEquals(Remembered("codex", "/srv/bot", on("bypass", "continue").with("model", "gpt-x")), saved)
        // a session nobody knows is Claude, with --continue and the channel
        seen.clear(); runBlocking { svc.restartWithChannel("old", installed, "/srv/x") }
        assertTrue(seen.last().contains("--continue") && seen.last().contains("development-channels"))
    }

    @Test fun aForeignTmuxSessionIsEndedByItsExactNameAndStartedAgainUnderTheService() {
        val seen = ArrayList<String>()
        val svc = SessionService(exec = { seen += it; io.harnesscontrol.app.ssh.ExecResult(0, "HC_STARTED") })
        val s = DetectedSession(claude, "/home/u/proj", 100, 42, TmuxRef("default", "work 1", 0))
        val r = runBlocking { svc.takeOver(s, installed, "claude-proj", null) }
        assertTrue(r is StartOutcome.Started)
        assertTrue(seen[0], Regex("-L .{1,6}default.{1,6} kill-session -t .{1,6}=work 1").containsMatchIn(seen[0]))
        assertTrue(seen[1].contains("/home/u/proj") && seen[1].contains("--continue") && seen[1].contains("hc-claude-proj"))
        // outside tmux: nothing is touched
        seen.clear()
        val loose = runBlocking { svc.takeOver(DetectedSession(claude, "/home/u/proj", 1, 7, null), installed, "n", null) }
        assertEquals("NOT_TMUX", (loose as StartOutcome.Failed).why); assertTrue(seen.isEmpty())
        // an odd socket name is no command
        assertTrue(runBlocking { svc.takeOver(DetectedSession(claude, "/p", 1, 7, TmuxRef("x; reboot", "a", 0)), installed, "n", null) } is StartOutcome.Failed); assertTrue(seen.isEmpty())
    }

    // ---- limits
    @Test fun theStatusLineJsonOfClaudeGivesBothWindows() {
        val j = """{"model":{"id":"x"},"rate_limits":{"five_hour":{"used_percentage":42.4,"resets_at":2000},"seven_day":{"used_percentage":61,"resets_at":900000}}}"""
        val u = parseUsage(j, 1000)!!
        assertEquals(42.4, u.fiveHour!!.percent, 0.001); assertEquals(61.0, u.week!!.percent, 0.001); assertFalse(u.estimated); assertEquals(61.0, u.worst!!, 0.001)
        assertEquals(UsageLevel.OK, usageLevel(42.4)); assertEquals(UsageLevel.HIGH, usageLevel(61.0)); assertEquals(UsageLevel.FULL, usageLevel(90.0))
        // a window that has started over is gone; nothing left: null
        assertNull(parseUsage(j, 999999).let { it?.fiveHour }); assertNotNull(parseUsage(j, 1500)!!.week)
        assertNull(parseUsage(j, 10_000_000)); assertNull(parseUsage("{}", 0)); assertNull(parseUsage("kaputt", 0)); assertNull(parseUsage("""{"rate_limits":{"five_hour":{}}}""", 0))
        assertTrue(parseUsage("""{"five_hour":{"used_percentage":150},"estimated":true}""", 0)!!.let { it.estimated && it.fiveHour!!.percent == 100.0 })
    }

    @Test fun theLimitsOfCodexInTheirOwnShapeAreReadToo() {
        val j = """{"primary":{"usedPercent":30,"windowDurationMins":300,"resetsAt":5000},"secondary":{"usedPercent":55,"windowDurationMins":10080,"resetsAt":900000}}"""
        val u = parseUsage(j, 1000)!!
        assertEquals(30.0, u.fiveHour!!.percent, 0.001); assertEquals(55.0, u.week!!.percent, 0.001)
        assertNull(parseUsage("""{"primary":{"windowDurationMins":300}}""", 0))
    }

    @Test fun theStatusLineCommandOfTheBotFolderSavesWhatClaudeGivesItPerSession() {
        val home = tmp.newFolder("home"); val json = """{"rate_limits":{"five_hour":{"used_percentage":7,"resets_at":99999999999}}}"""
        // the command as it stands in the settings file: read it back from the JSON, as Claude Code does
        val cmd = org.json.JSONObject(CLAUDE_HOOKS_JSON).getJSONObject("statusLine").getString("command")
        val pb = ProcessBuilder("sh", "-c", cmd).directory(tmp.newFolder()).redirectErrorStream(true); pb.environment()["HOME"] = home.absolutePath; pb.environment()["HC_SESSION"] = "work-1"
        val p = pb.start(); p.outputStream.use { it.write(json.toByteArray()) }; val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor()
        assertEquals("", out) // it prints nothing: no status line text
        val pb2 = ProcessBuilder("sh", "-c", usageReadCommand("work-1")!!).redirectErrorStream(true); pb2.environment()["HOME"] = home.absolutePath
        assertEquals(7.0, parseUsage(pb2.start().inputStream.readBytes().toString(Charsets.UTF_8), 0)!!.fiveHour!!.percent, 0.001)
        assertNull(usageReadCommand("a/../b")); assertNull(usageReadCommand("x;y"))
    }

    @Test fun theHooksFileOfTheLastBuildGetsTheStatusLineAndAnyOtherFileIsLeftAlone() {
        val b = bin()
        val early = tmp.newFolder("e2"); File(early, ".claude").mkdirs(); File(early, ".claude/settings.json").writeText(CLAUDE_HOOKS_JSON_EARLIER2 + "\n")
        assertFalse(CLAUDE_HOOKS_JSON_EARLIER2.contains("statusLine")); assertTrue(CLAUDE_HOOKS_JSON.contains("statusLine"))
        run(buildStartCommand(req(claude, StartOptions(), b, binary = "/opt/bin/claude", folder = early.absolutePath)), b)
        assertTrue(org.json.JSONObject(File(early, ".claude/settings.json").readText()).has("statusLine"))
        val own = tmp.newFolder("o2"); File(own, ".claude").mkdirs(); File(own, ".claude/settings.json").writeText("{\"statusLine\":{\"mine\":1}}")
        File(b, "created").delete()
        run(buildStartCommand(req(claude, StartOptions(), b, binary = "/opt/bin/claude", folder = own.absolutePath)), b)
        assertEquals("{\"statusLine\":{\"mine\":1}}", File(own, ".claude/settings.json").readText())
    }
}
