package io.harnesscontrol.app.sessions

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The Codex hooks text and the Claude template of package B (the JSON files in server/examples). */
class CodexSetupTest {
    private val hooks = JSONObject(CodexSetup.HOOKS_JSON).getJSONObject("hooks")

    private fun commands(h: JSONObject, ev: String) = (0 until h.getJSONArray(ev).length()).flatMap { g ->
        val hs = h.getJSONArray(ev).getJSONObject(g).getJSONArray("hooks"); (0 until hs.length()).map { hs.getJSONObject(it) }
    }

    @Test fun codexGetsEveryLifecycleEventTheServiceReadsAndOnlyOurCommand() {
        val want = setOf("SessionStart", "UserPromptSubmit", "PostToolUse", "PermissionRequest", "Stop", "Interrupt", "SubagentStart", "SubagentStop", "SessionEnd")
        assertEquals(want, hooks.keys().asSequence().toSet())
        for (ev in want) assertEquals(ev, listOf("hc-hook codex"), commands(hooks, ev).map { it.getString("command") })
        for (ev in want) assertEquals(ev, "command", commands(hooks, ev).single().getString("type"))
    }

    @Test fun theApprovalHookWaitsForTheUserAndTheShortOnesStayWithinCodexLimits() {
        assertEquals(120, commands(hooks, "PermissionRequest").single().getInt("timeout"))
        for (ev in listOf("Interrupt", "SessionEnd")) assertTrue(ev, commands(hooks, ev).single().getInt("timeout") <= 3) // Codex: at most 3 s
    }

    @Test fun theInstallCommandFindsHcHookWithoutALoginShell() {
        assertEquals("PATH=\"\$HOME/.local/bin:\$PATH\" hc-hook install codex", CodexSetup.INSTALL_COMMAND)
        assertEquals(setOf("codex", "gemini", "qwen"), CodexSetup.INSTALL_COMMANDS.keys)
        for ((tool, cmd) in CodexSetup.INSTALL_COMMANDS) assertTrue(tool, cmd.endsWith("hc-hook install $tool"))
    }

    @Test fun codexStartPiecesFromItsOwnHelp() {
        assertEquals("--dangerously-bypass-approvals-and-sandbox", CodexSetup.BYPASS_FLAG)
        assertEquals(listOf("resume", "--last"), CodexSetup.RESUME_ARGS)
    }

    @Test fun theClaudeTemplateHasTheSubagentAndSessionHooksAndTheSecretTool() {
        val j = JSONObject(CLAUDE_HOOKS_JSON_B); val h = j.getJSONObject("hooks")
        for (ev in listOf("SessionStart", "SubagentStart", "SubagentStop", "UserPromptSubmit", "Stop", "SessionEnd", "StopFailure", "Notification", "PermissionRequest"))
            assertTrue(ev, h.has(ev))
        assertTrue("no Interrupt: Claude Code before 2.1.335 shows a dialog for it", !h.has("Interrupt"))
        val allow = j.getJSONObject("permissions").getJSONArray("allow"); val names = (0 until allow.length()).map { allow.getString(it) }
        assertTrue("mcp__harness-control__request_secret" in names)
    }

    @Test fun theTemplateTheStartWritesHasTheHooksOfBAndTheStatusLineOfA() {
        val cur = JSONObject(CLAUDE_HOOKS_JSON); val b = JSONObject(CLAUDE_HOOKS_JSON_B)
        for (ev in b.getJSONObject("hooks").keys()) assertTrue(ev, cur.getJSONObject("hooks").has(ev))
        assertTrue("the limit bar needs the status line", cur.has("statusLine"))
        val allow = { j: JSONObject -> j.getJSONObject("permissions").getJSONArray("allow").let { a -> (0 until a.length()).map { a.getString(it) } } }
        assertEquals(allow(b), allow(cur))
        assertTrue("a file of the build before is replaced", CLAUDE_HOOKS_JSON != CLAUDE_HOOKS_JSON_EARLIER3 && CLAUDE_HOOKS_JSON_EARLIER3.contains("statusLine") && !CLAUDE_HOOKS_JSON_EARLIER3.contains("SubagentStart"))
    }

    @Test fun aCodexStartInstallsItsHooksFirstAndClaudeDoesNot() {
        val codex = buildStartCommand(StartRequest(HARNESSES.first { it.id == "codex" }, "/opt/bin/codex", "/tmp", StartOptions(), "t1", "/opt/bin/hc-run"))
        assertTrue(codex.contains("hc-hook install codex"))
        assertTrue("before the start", codex.indexOf("hc-hook install codex") < codex.indexOf("/opt/bin/hc-run"))
        assertFalse(buildStartCommand(StartRequest(HARNESSES.first { it.id == "claude" }, "/opt/bin/claude", "/tmp", StartOptions(), "t2", "/opt/bin/hc-run")).contains("hc-hook install"))
    }
}
