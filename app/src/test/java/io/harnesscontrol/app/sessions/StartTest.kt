package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The start command is run with the real `sh` against a stand-in `tmux` that writes down exactly what it was given, and stand-in harnesses.
 * Folder names and parameters full of shell syntax must arrive as plain words, and nothing may be executed.
 */
class StartTest {
    @get:Rule val tmp = TemporaryFolder()
    private val claude = HARNESSES.first { it.id == "claude" }
    private val aider = HARNESSES.first { it.id == "aider" }

    /** A folder with fake programs; tmux records its arguments (one per line, 0-separated) and pretends the session exists after new-session. */
    private fun bin(): File {
        val b = tmp.newFolder("bin")
        File(b, "tmux").apply {
            writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" >> \"\$d/tmux-calls\"; printf '\\n' >> \"\$d/tmux-calls\"\nfor a in \"\$@\"; do [ \"\$a\" = new-session ] && : > \"\$d/created\"; done\nfor a in \"\$@\"; do [ \"\$a\" = has-session ] && { [ -f \"\$d/created\" ] && exit 0 || exit 1; }; done\nexit 0\n"); setExecutable(true)
        }
        File(b, "hc-run").apply { writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" > \"\$d/hcrun-call\"; pwd > \"\$d/hcrun-pwd\"; : > \"\$d/created\"\n"); setExecutable(true) }
        return b
    }

    private fun run(cmd: String, b: File): String {
        val pb = ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).directory(tmp.newFolder()) // always a throwaway folder: whatever an injection touches lands there
        pb.environment()["PATH"] = b.absolutePath + ":" + System.getenv("PATH"); pb.environment()["HOME"] = tmp.root.absolutePath
        val p = pb.start(); val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor(); return out
    }

    private fun calls(b: File) = File(b, "tmux-calls").readText().split("\u0000\n").filter { it.isNotEmpty() }.map { it.split('\u0000') }
    private fun req(h: HarnessProfile, folder: String, model: String? = null, extra: List<String> = emptyList(), hcRun: String? = null, name: String = "x", binary: String = "/opt/bin/prog") =
        StartRequest(h, binary, folder, StartOptions().with("model", model).copy(extras = extra.map { ExtraField("e" + it.hashCode(), shq(it)) }), name, hcRun)

    @Test fun nastyFolderAndParametersArriveAsPlainWords() {
        val b = bin(); val u = System.nanoTime() // unique names: a stale file from an earlier run can never fool the check
        val folder = File(tmp.root, "proj \$(touch PWNED-$u); x 'q' \"d\"").also { it.mkdirs() }.absolutePath
        val out = run(buildStartCommand(req(aider, folder, "sonnet; touch PWNED2-$u", listOf("\$(touch PWNED3-$u)", "a b", "x;y", "`touch PWNED4-$u`", "it's"))), b)
        assertEquals("HC_STARTED", out.trim())
        val c = calls(b)
        val ns = c.first { "new-session" in it }
        assertEquals(listOf("-L", "hc", "new-session", "-d", "-s", "hc-x", "-c", folder), ns.take(8)) // the folder is one argument, exactly as it is named
        assertEquals("--", ns[8]) // several arguments: tmux runs them directly, no sh -c, so nothing in them is syntax
        val words = ns.drop(9)
        assertEquals(listOf("/opt/bin/prog", "--model", "sonnet; touch PWNED2-$u", "\$(touch PWNED3-$u)", "a b", "x;y", "`touch PWNED4-$u`", "it's"), words)
        for (f in listOf("PWNED", "PWNED2", "PWNED3", "PWNED4").map { "$it-$u" }) assertFalse("$f must not exist", File(tmp.root, f).exists() || File(f).exists() || File(folder, f).exists())
    }

    @Test fun nothingIsExecutedWhenTheProgramsRunInThePretendShell() {
        val b = bin()
        val folder = File(tmp.root, "\$(touch ${tmp.root}/PWNED_HERE)").also { it.mkdirs() }.absolutePath
        run(buildStartCommand(req(claude, folder, extra = listOf("x; touch ${tmp.root}/PWNED_ARG"))), b)
        assertFalse(File(tmp.root, "PWNED_HERE").exists()); assertFalse(File(tmp.root, "PWNED_ARG").exists())
    }

    @Test fun claudeGoesThroughHcRunWhenItIsInstalled() {
        val b = bin(); val folder = tmp.newFolder("my proj \$x").absolutePath
        val out = run(buildStartCommand(req(claude, folder, "opus", listOf("--add-dir", "/a b"), hcRun = File(b, "hc-run").absolutePath, binary = "/opt/bin/claude")), b)
        assertEquals("HC_STARTED", out.trim())
        assertEquals(listOf("-d", "--socket", "hc", "--tool", "claude", "x", "--", "/opt/bin/claude", "--model", "opus", "--permission-mode", "default", "--dangerously-load-development-channels", "server:harness-control", "--add-dir", "/a b"), File(b, "hcrun-call").readText().removeSuffix("\u0000").split('\u0000'))
        assertEquals(File(folder).canonicalPath, File(File(b, "hcrun-pwd").readText().trim()).canonicalPath) // started in the chosen folder
    }

    @Test fun withoutHcRunClaudeStartsPlainInTmux() {
        val b = bin(); val folder = tmp.newFolder("p").absolutePath
        run(buildStartCommand(req(claude, folder, binary = "/opt/bin/claude")), b)
        assertTrue(calls(b).any { "new-session" in it }); assertFalse(File(b, "hcrun-call").exists())
    }

    @Test fun aTakenNameMissingFolderAndMissingTmuxAreTold() {
        val b = bin(); val folder = tmp.newFolder("q").absolutePath
        assertEquals(StartResult.NO_FOLDER, parseStart(run(buildStartCommand(req(aider, "/no/such/folder")), b)))
        File(b, "created").writeText("")
        assertEquals(StartResult.TAKEN, parseStart(run(buildStartCommand(req(aider, folder)), b)))
        assertTrue("no new-session when the name is taken", calls(b).none { "new-session" in it })
        val empty = tmp.newFolder("emptybin")
        val pb = ProcessBuilder("sh", "-c", buildStartCommand(req(aider, folder))).redirectErrorStream(true).directory(tmp.newFolder()); pb.environment()["PATH"] = "/usr/bin:/bin" // a machine without tmux: only meaningful if tmux is not in /usr/bin here
        if (!File("/usr/bin/tmux").exists() && !File("/bin/tmux").exists()) assertEquals(StartResult.NO_TMUX, parseStart(pb.start().inputStream.readBytes().toString(Charsets.UTF_8)))
        assertTrue(empty.exists())
    }

    @Test fun aSessionThatEndsAtOnceIsTold() {
        val b = bin()
        File(b, "tmux").writeText("#!/bin/sh\nfor a in \"\$@\"; do [ \"\$a\" = has-session ] && exit 1; done\nexit 0\n")
        assertEquals(StartResult.ENDED_AT_ONCE, parseStart(run(buildStartCommand(req(aider, tmp.newFolder("r").absolutePath)), b)))
    }

    @Test fun modelFlagOnlyWhereTheHarnessHasOne() {
        val b = bin(); val f = tmp.newFolder("m").absolutePath
        val goose = HARNESSES.first { it.id == "goose" }
        run(buildStartCommand(req(goose, f, model = "x")), b)
        val shellCommand = calls(b).first { "new-session" in it }.drop(9)
        assertFalse("goose has no model flag: $shellCommand", shellCommand.contains("--model")); assertEquals(listOf("/opt/bin/prog", "session"), shellCommand)
    }

    @Test fun badNamesAreRefusedBeforeAnythingIsBuilt() {
        for (n in listOf("", "a b", "a;b", "\$(x)", "a/b", "x".repeat(53), "ä")) { assertFalse(n, validSessionName(n)); try { buildStartCommand(req(aider, "/tmp", name = n)); assertTrue("accepted <$n>", false) } catch (_: IllegalArgumentException) { } }
        assertTrue(validSessionName("claude-shop_2"))
    }

    @Test fun defaultNameIsHarnessAndFolderAndNeverTaken() {
        assertEquals("aider-my-proj", defaultSessionName(aider, "/home/u/my proj/", emptySet()))
        assertEquals("aider-api-2", defaultSessionName(aider, "/home/u/api", setOf("aider-api")))
        assertEquals("claude-3-3", defaultSessionName(claude, "/x/3-3", emptySet()).let { if (validSessionName(it)) it else "bad" })
        assertTrue(validSessionName(defaultSessionName(aider, "/home/u/\$(rm -rf ~); ä€", emptySet())))
        assertEquals("aider", defaultSessionName(aider, "/", emptySet()))
    }

    @Test fun installedCheckListsOnlyOurNamesAndItsAnswerIsParsed() {
        val c = installedCommand()
        assertTrue(c.startsWith("sh -c ")); for (h in HARNESSES) assertTrue(c.contains("'${h.binary}'"))
        assertEquals(mapOf("claude" to "/home/u/.local/bin/claude", "tmux" to "/usr/bin/tmux"), parseInstalled("claude\t/home/u/.local/bin/claude\nbogus\nrelative\tfoo\ntmux\t/usr/bin/tmux\n"))
    }

    @Test fun ourSessionsAreReadFromTheListing() = assertEquals(setOf("a", "b-2"), parseOurSessions("hc-a\nother\nhc-b-2\n"))

    @Test fun anyTmuxSessionCanBeAttachedWithOddNamesQuoted() {
        assertEquals("tmux -u -L 'default' attach-session -t '=work'", io.harnesscontrol.app.core.Tmux.attach("default", "work"))
        val c = io.harnesscontrol.app.core.Tmux.attach("hc", "a b'\$(x)")!!
        val words = ProcessBuilder("sh", "-c", "printf '%s\\0' ${c.removePrefix("tmux ")}").directory(tmp.newFolder()).start().inputStream.readBytes().toString(Charsets.UTF_8).removeSuffix("\u0000").split('\u0000')
        assertEquals(listOf("-u", "-L", "hc", "attach-session", "-t", "=a b'\$(x)"), words)
        assertEquals(null, io.harnesscontrol.app.core.Tmux.attach("a b", "x")); assertEquals(null, io.harnesscontrol.app.core.Tmux.attach("x;y", "x")); assertEquals(null, io.harnesscontrol.app.core.Tmux.attach("hc", ""))
    }

    @Test fun claudeAlwaysGetsTheChannelParameterInFrontUnlessTheUserWroteItAlready() {
        val codex = HARNESSES.first { it.id == "codex" }
        assertEquals(listOf("--dangerously-load-development-channels", "server:harness-control", "--verbose"), withChannelFlag(claude, listOf("--verbose")))
        assertEquals(listOf("--dangerously-load-development-channels", "server:x"), withChannelFlag(claude, listOf("--dangerously-load-development-channels", "server:x"))) // the user's own choice stays
        assertEquals(listOf("--verbose"), withChannelFlag(codex, listOf("--verbose"))) // only Claude has such a channel
    }

    @Test fun theStartCommandOfClaudeCarriesTheChannelParameterWordForWord() {
        var command = ""
        val svc = SessionService(exec = { command = it; io.harnesscontrol.app.ssh.ExecResult(0, "HC_STARTED") })
        val out = kotlinx.coroutines.runBlocking { svc.start(claude, mapOf("claude" to "/u/claude", "hc-run" to "/u/hc-run"), "/home/me/bot", StartOptions(), "claude-bot") }
        assertTrue(out is StartOutcome.Started); assertTrue(command, command.contains("--dangerously-load-development-channels") && command.contains("server:harness-control"))
    }

    @Test fun theBotFolderGetsItsMcpFileAndHooksUnlessTheUserHasThem() {
        val b = bin()
        val fresh = tmp.newFolder("fresh").absolutePath
        assertEquals("HC_STARTED", run(buildStartCommand(req(claude, fresh, hcRun = File(b, "hc-run").absolutePath, binary = "/opt/bin/claude")), b).trim())
        val mcp = org.json.JSONObject(File(fresh, ".mcp.json").readText()); assertEquals("hc-mcp", mcp.getJSONObject("mcpServers").getJSONObject("harness-control").getString("command"))
        assertEquals("\${HC_SESSION}", mcp.getJSONObject("mcpServers").getJSONObject("harness-control").getJSONObject("env").getString("HC_SESSION")) // left for Claude Code to fill in, not for our shell
        val hooks = org.json.JSONObject(File(fresh, ".claude/settings.json").readText()).getJSONObject("hooks")
        for (e in listOf("UserPromptSubmit", "Stop", "Notification", "PermissionRequest", "SessionEnd", "StopFailure")) assertTrue(e, hooks.has(e))
        assertFalse("Claude Code before 2.1.335 asks about an unknown hook event at every start", hooks.has("Interrupt"))
        assertEquals(2, hooks.getJSONArray("SessionEnd").getJSONObject(0).getJSONArray("hooks").getJSONObject(0).getInt("timeout"))
        // a folder that has its own files keeps them byte for byte
        val own = tmp.newFolder("own"); File(own, ".mcp.json").writeText("{\"mine\":1}"); File(own, ".claude").mkdirs(); File(own, ".claude/settings.json").writeText("{\"mine\":2}")
        File(b, "created").delete()
        run(buildStartCommand(req(claude, own.absolutePath, hcRun = File(b, "hc-run").absolutePath, binary = "/opt/bin/claude")), b)
        assertEquals("{\"mine\":1}", File(own, ".mcp.json").readText()); assertEquals("{\"mine\":2}", File(own, ".claude/settings.json").readText())
        // other harnesses get no files
        val other = tmp.newFolder("other"); File(b, "created").delete()
        run(buildStartCommand(req(aider, other.absolutePath)), b)
        assertFalse(File(other, ".mcp.json").exists()); assertFalse(File(other, ".claude").exists())
    }

    @Test fun theBotFolderIsTheStartFolderBeforeHome() { assertEquals("/srv/bot", startFolder("/srv/bot", "/home/me")); assertEquals("/home/me", startFolder(null, "/home/me")); assertEquals("/home/me", startFolder("  ", "/home/me")); assertNull(startFolder(null, null)) }

    @Test fun restartAsksThePaneForItsFolderAndEndsOnlyThatExactSession() {
        val b = bin()
        File(b, "tmux").writeText("#!/bin/sh\nd=\"\$(dirname \"\$0\")\"\nprintf '%s\\0' \"\$@\" >> \"\$d/tmux-calls\"; printf '\\n' >> \"\$d/tmux-calls\"\nfor a in \"\$@\"; do [ \"\$a\" = display-message ] && echo /srv/bot; done\nexit 0\n"); File(b, "tmux").setExecutable(true)
        assertEquals("/srv/bot", run(paneFolderCommand("work"), b).trim())
        run(killSessionCommand("work"), b)
        val c = calls(b)
        assertTrue(c.any { it.take(2) == listOf("-L", "hc") && "display-message" in it && "=hc-work:" in it })
        val kill = c.single { "kill-session" in it }
        assertEquals(listOf("-L", "hc", "kill-session", "-t", "=hc-work"), kill)
    }

    @Test fun restartRefusesANameThatCouldBeAnInjectionAndKeepsTheFolderAndName() {
        val seen = ArrayList<String>()
        val svc = SessionService(exec = { seen += it; io.harnesscontrol.app.ssh.ExecResult(0, if ("display-message" in it) "/srv/bot\n" else "HC_STARTED") })
        val installed = mapOf("claude" to "/u/claude", "hc-run" to "/u/hc-run")
        val bad = kotlinx.coroutines.runBlocking { svc.restartWithChannel("x; reboot", installed) }
        assertTrue(bad is StartOutcome.Failed); assertTrue(seen.isEmpty())
        val ok = kotlinx.coroutines.runBlocking { svc.restartWithChannel("work", installed) }
        assertTrue(ok is StartOutcome.Started); assertEquals("work", (ok as StartOutcome.Started).name)
        assertTrue(seen[0].contains("display-message")); assertTrue(seen[1].contains("kill-session")); assertTrue(seen[2].contains("/srv/bot") && seen[2].contains("development-channels"))
    }

    @Test fun aSessionThatEndedIsStartedAgainInTheFolderTheServiceKnew() {
        val seen = ArrayList<String>()
        val svc = SessionService(exec = { seen += it; io.harnesscontrol.app.ssh.ExecResult(0, if ("display-message" in it) "" else "HC_STARTED") }) // no pane any more: no folder from tmux
        val installed = mapOf("claude" to "/u/claude", "hc-run" to "/u/hc-run")
        assertTrue(kotlinx.coroutines.runBlocking { svc.restartWithChannel("work", installed, null) } is StartOutcome.Failed)
        val ok = kotlinx.coroutines.runBlocking { svc.restartWithChannel("work", installed, "/home/u/bot") }
        assertTrue(ok is StartOutcome.Started); assertTrue(seen.last().contains("/home/u/bot"))
        assertTrue(kotlinx.coroutines.runBlocking { svc.restartWithChannel("work", installed, "relativ") } is StartOutcome.Failed)
    }

    @Test fun aHooksFileAnEarlierBuildWroteIsReplacedAndAnyOtherIsLeftAlone() {
        val b = bin()
        val early = tmp.newFolder("early"); File(early, ".claude").mkdirs(); File(early, ".claude/settings.json").writeText(CLAUDE_HOOKS_JSON_EARLIER + "\n")
        assertTrue(CLAUDE_HOOKS_JSON_EARLIER.contains("\"Interrupt\""))
        run(buildStartCommand(req(claude, early.absolutePath, hcRun = File(b, "hc-run").absolutePath, binary = "/opt/bin/claude")), b)
        val now = org.json.JSONObject(File(early, ".claude/settings.json").readText()).getJSONObject("hooks"); assertFalse(now.has("Interrupt")); assertTrue(now.has("SessionEnd"))
        // the user's own file, even one with Interrupt in it: untouched
        val own = tmp.newFolder("own2"); File(own, ".claude").mkdirs(); val mine = "{\"hooks\":{\"Interrupt\":[]},\"mine\":true}"; File(own, ".claude/settings.json").writeText(mine)
        File(b, "created").delete()
        run(buildStartCommand(req(claude, own.absolutePath, hcRun = File(b, "hc-run").absolutePath, binary = "/opt/bin/claude")), b)
        assertEquals(mine, File(own, ".claude/settings.json").readText())
    }
}
