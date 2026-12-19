package io.harnesscontrol.app.sessions

/**
 * Texts and commands of the Codex setup (package B). The sessions package (start, restart) only reads these constants.
 * Sources: Codex hooks https://learn.chatgpt.com/docs/hooks (hooks.json, events, seconds; read 15.12.2026) and `codex --help` 0.154.0 (resume, --yolo).
 * Nothing here was run against a signed-in Codex: the server has none.
 */
object CodexSetup {
    /** `~/.codex/hooks.json` as `hc-hook install codex` writes it into an empty file (server/examples/codex-hooks.json). The command merges into an existing file; this text is for showing and for tests. */
    const val HOOKS_JSON = "{\"hooks\":{\"SessionStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"PostToolUse\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"PermissionRequest\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":120}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"Interrupt\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":2}]}],\"SubagentStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"SubagentStop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":10}]}],\"SessionEnd\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook codex\",\"timeout\":2}]}]}}"

    /** Runs on the server over SSH (no login shell: hc-hook lives in ~/.local/bin). Idempotent: entries that are there are not added twice, the old file is kept as hooks.json.hc-bak. */
    const val INSTALL_COMMAND = "PATH=\"\$HOME/.local/bin:\$PATH\" hc-hook install codex"

    /** The same for the other tools with hooks, by profile id (see [io.harnesscontrol.app.sessions.HARNESSES]). */
    val INSTALL_COMMANDS: Map<String, String> = mapOf(
        "codex" to INSTALL_COMMAND,
        "gemini" to "PATH=\"\$HOME/.local/bin:\$PATH\" hc-hook install gemini",
        "qwen" to "PATH=\"\$HOME/.local/bin:\$PATH\" hc-hook install qwen",
    )

    /** Codex starts without asking for approvals or a sandbox (`--yolo` is the short form). Only for the "bypass" choice (package A). */
    const val BYPASS_FLAG = "--dangerously-bypass-approvals-and-sandbox"

    /** Continue the most recent interactive session: `codex resume --last` (`codex --help`: "use --last to continue the most recent"). */
    val RESUME_ARGS: List<String> = listOf("resume", "--last")

    /** Codex asks once to review new hooks; the service cannot answer for the user. */
    const val TRUST_COMMAND_IN_CODEX = "/hooks"
}

/**
 * `.claude/settings.json` of a session folder with the hooks the channel service needs from package B on: the old set plus SessionStart (restart of
 * the process in the same pane, Code Mode), SubagentStart/SubagentStop (the subagent counter) and the permission for `request_secret`
 * (server/examples/claude-settings.json). The start code (package A) writes this instead of CLAUDE_HOOKS_JSON.
 */
const val CLAUDE_HOOKS_JSON_B = "{\"hooks\":{\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SessionStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Notification\":[{\"matcher\":\"idle_prompt|permission_prompt|agent_needs_input\",\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"PermissionRequest\":[{\"matcher\":\"AskUserQuestion|ExitPlanMode\",\"hooks\":[{\"type\":\"http\",\"url\":\"http://127.0.0.1:7437/v1/hook/claude\",\"timeout\":120,\"headers\":{\"X-HC-Secret\":\"\$HC_SECRET\"},\"allowedEnvVars\":[\"HC_SECRET\"]}]}],\"StopFailure\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SessionEnd\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\",\"timeout\":2}]}],\"SubagentStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SubagentStop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}]},\"permissions\":{\"allow\":[\"mcp__harness-control__reply\",\"mcp__harness-control__ask\",\"mcp__harness-control__done\",\"mcp__harness-control__request_secret\"]}}"
