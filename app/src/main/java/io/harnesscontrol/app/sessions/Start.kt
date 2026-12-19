package io.harnesscontrol.app.sessions

/** Wraps a script so that it runs in plain `sh` whatever shell the user has on the server (fish, csh ...). */
fun inSh(script: String) = "sh -c " + shq(script)

/** Where programs of the user usually live; an SSH command does not read the profile files that would add these. */
private const val PATH_PREFIX = "PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:\$HOME/.cargo/bin:\$HOME/bin:/usr/local/bin:\$PATH\"; export PATH; "

/** Asks the server which harnesses, `tmux` and `hc-run` are installed: lines `name<TAB>path`. Only names from our own list go in. */
fun installedCommand(profiles: List<HarnessProfile> = HARNESSES): String = inSh(
    PATH_PREFIX + "for b in ${(profiles.map { it.binary } + listOf("hc-run", "tmux")).joinToString(" ") { shq(it) }}; do p=\$(command -v \"\$b\" 2>/dev/null) && [ -x \"\$p\" ] && printf '%s\\t%s\\n' \"\$b\" \"\$p\"; done; true",
)

fun parseInstalled(output: String): Map<String, String> = output.lineSequence().mapNotNull { l -> l.split('\t').takeIf { it.size == 2 && it[1].startsWith("/") }?.let { it[0] to it[1] } }.toMap()

private val NAME = Regex("[A-Za-z0-9_-]{1,52}")

/** A session name the service accepts (letters, digits, - and _; "hc-" is put in front, 56 characters at most). */
fun validSessionName(n: String) = NAME.matches(n)

/** A name from the harness and the folder, kept free of anything odd, and not one of [taken]. */
fun defaultSessionName(h: HarnessProfile, folder: String, taken: Set<String>): String {
    val dir = folder.trimEnd('/').substringAfterLast('/').map { if (it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_') it else '-' }.joinToString("").trim('-').take(24)
    val base = listOf(h.id, dir).filter { it.isNotEmpty() }.joinToString("-")
    if (base !in taken) return base
    return (2..999).map { "$base-$it" }.first { it !in taken }
}

/** The parameter that lets Claude Code load the channel of the service (PROTOKOLL.md 7a): answers and approvals then arrive in the chat. */
const val CLAUDE_CHANNEL_FLAG = "--dangerously-load-development-channels"
const val CLAUDE_CHANNEL_SERVER = "server:harness-control"

/** The parameters of a new session: Claude always starts with its channel (the chat is the way to talk to it), so the channel parameter goes in front unless the user wrote it already; other harnesses get nothing added. */
fun withChannelFlag(h: HarnessProfile, extra: List<String>): List<String> =
    if (h.id == "claude" && CLAUDE_CHANNEL_FLAG !in extra) listOf(CLAUDE_CHANNEL_FLAG, CLAUDE_CHANNEL_SERVER) + extra else extra

/** `.mcp.json` of the bot folder: how Claude Code starts the channel shim (server/examples/mcp.json). Only written if the folder has none. */
const val CLAUDE_MCP_JSON = "{\"mcpServers\":{\"harness-control\":{\"command\":\"hc-mcp\",\"args\":[],\"env\":{\"HC_SESSION\":\"\${HC_SESSION}\",\"HC_SECRET\":\"\${HC_SECRET}\"}}}}"
/**
 * The status line command of the bot folder: Claude Code hands its status JSON (with `rate_limits`, the usage of the 5 hour and the 7 day window) to this command after each answer;
 * it keeps the text per session in [USAGE_DIR] for the app (and prints nothing). Only single quotes, so that it fits into the JSON as it is; $HOME has no blank on a normal server.
 */
const val USAGE_DIR = "\$HOME/.config/harness-control/usage"
const val USAGE_STATUSLINE_COMMAND = "sh -c 'd=$USAGE_DIR; mkdir -p \$d; t=\$d/\${HC_SESSION:-none}; cat > \$t.tmp && mv \$t.tmp \$t.json'"

/**
 * `.claude/settings.json` of the bot folder: the hooks that report Claude's state (server/examples/claude-settings.json, no `Interrupt`, Claude Code before 2.1.335 does not know it and asks about it
 * at every start; with `SessionEnd`, timeout 2 s). Only written if the folder has none; the file an earlier version of the app wrote ([CLAUDE_HOOKS_JSON_EARLIER]) is replaced, nothing else of the user's.
 */
const val CLAUDE_HOOKS_JSON = "{\"hooks\":{\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Notification\":[{\"matcher\":\"idle_prompt|permission_prompt|agent_needs_input\",\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"PermissionRequest\":[{\"matcher\":\"AskUserQuestion|ExitPlanMode\",\"hooks\":[{\"type\":\"http\",\"url\":\"http://127.0.0.1:7437/v1/hook/claude\",\"timeout\":120,\"headers\":{\"X-HC-Secret\":\"\$HC_SECRET\"},\"allowedEnvVars\":[\"HC_SECRET\"]}]}],\"StopFailure\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SessionEnd\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\",\"timeout\":2}]}],\"SessionStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SubagentStart\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SubagentStop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}]},\"statusLine\":{\"type\":\"command\",\"command\":\"" + USAGE_STATUSLINE_COMMAND + "\"},\"permissions\":{\"allow\":[\"mcp__harness-control__reply\",\"mcp__harness-control__ask\",\"mcp__harness-control__done\",\"mcp__harness-control__request_secret\"]}}"

/** The hooks file of the build before the integration (with the status line, without SessionStart, the subagent hooks and the permission for `request_secret`): replaced by the current one if it is found unchanged. */
const val CLAUDE_HOOKS_JSON_EARLIER3 = "{\"hooks\":{\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Notification\":[{\"matcher\":\"idle_prompt|permission_prompt|agent_needs_input\",\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"PermissionRequest\":[{\"matcher\":\"AskUserQuestion|ExitPlanMode\",\"hooks\":[{\"type\":\"http\",\"url\":\"http://127.0.0.1:7437/v1/hook/claude\",\"timeout\":120,\"headers\":{\"X-HC-Secret\":\"\$HC_SECRET\"},\"allowedEnvVars\":[\"HC_SECRET\"]}]}],\"StopFailure\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SessionEnd\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\",\"timeout\":2}]}]},\"statusLine\":{\"type\":\"command\",\"command\":\"" + USAGE_STATUSLINE_COMMAND + "\"},\"permissions\":{\"allow\":[\"mcp__harness-control__reply\",\"mcp__harness-control__ask\",\"mcp__harness-control__done\"]}}"

/** The hooks file as the first 0.8.3 builds wrote it (with `Interrupt`): replaced by the current one if it is found unchanged. */
const val CLAUDE_HOOKS_JSON_EARLIER = "{\"hooks\":{\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Notification\":[{\"matcher\":\"idle_prompt|permission_prompt|agent_needs_input\",\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"PermissionRequest\":[{\"matcher\":\"AskUserQuestion|ExitPlanMode\",\"hooks\":[{\"type\":\"http\",\"url\":\"http://127.0.0.1:7437/v1/hook/claude\",\"timeout\":120,\"headers\":{\"X-HC-Secret\":\"\$HC_SECRET\"},\"allowedEnvVars\":[\"HC_SECRET\"]}]}],\"Interrupt\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"StopFailure\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}]},\"permissions\":{\"allow\":[\"mcp__harness-control__reply\",\"mcp__harness-control__ask\",\"mcp__harness-control__done\"]}}"

/** The hooks file of 0.8.3 (2627c2b..bb538c0, before the status line was added): replaced by the current one if it is found unchanged. */
const val CLAUDE_HOOKS_JSON_EARLIER2 = "{\"hooks\":{\"UserPromptSubmit\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Stop\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"Notification\":[{\"matcher\":\"idle_prompt|permission_prompt|agent_needs_input\",\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"PermissionRequest\":[{\"matcher\":\"AskUserQuestion|ExitPlanMode\",\"hooks\":[{\"type\":\"http\",\"url\":\"http://127.0.0.1:7437/v1/hook/claude\",\"timeout\":120,\"headers\":{\"X-HC-Secret\":\"\$HC_SECRET\"},\"allowedEnvVars\":[\"HC_SECRET\"]}]}],\"StopFailure\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\"}]}],\"SessionEnd\":[{\"hooks\":[{\"type\":\"command\",\"command\":\"hc-hook claude\",\"timeout\":2}]}]},\"permissions\":{\"allow\":[\"mcp__harness-control__reply\",\"mcp__harness-control__ask\",\"mcp__harness-control__done\"]}}"

/** Shell lines that put the two files into the current folder unless they exist (nothing of the user is ever overwritten). */
private fun botFolderFiles(): String =
    "[ -e .mcp.json ] || printf '%s\\n' ${shq(CLAUDE_MCP_JSON)} > .mcp.json 2>/dev/null; " +
        "[ -e .claude/settings.json ] || { mkdir -p .claude && printf '%s\\n' ${shq(CLAUDE_HOOKS_JSON)} > .claude/settings.json; } 2>/dev/null; " +
        listOf(CLAUDE_HOOKS_JSON_EARLIER, CLAUDE_HOOKS_JSON_EARLIER2, CLAUDE_HOOKS_JSON_EARLIER3).joinToString("") { e -> "[ \"\$(cat .claude/settings.json 2>/dev/null)\" = ${shq(e)} ] && printf '%s\\n' ${shq(CLAUDE_HOOKS_JSON)} > .claude/settings.json 2>/dev/null; " }

/** Before a tool with hooks (Codex, Gemini, Qwen) starts: `hc-hook install <tool>` merges the hooks into its own settings (idempotent, an existing file is kept as .hc-bak); silent, a server without it just starts the tool. */
private fun hookInstallLine(harnessId: String): String = CodexSetup.INSTALL_COMMANDS[harnessId]?.let { "$it >/dev/null 2>&1; " } ?: ""

/** The folder a new session opens in: the server's bot folder if one was set, else the home folder; null if neither is known yet. */
fun startFolder(botFolder: String?, home: String?): String? = botFolder?.takeIf { it.isNotBlank() } ?: home

/** [options] decide the parameters ([agentWords]); [binaryPath] and [hcRunPath] are the absolute paths from [parseInstalled] (a generic profile has no [binaryPath]: its command is looked up in the shell). */
class StartRequest(val harness: HarnessProfile, val binaryPath: String?, val folder: String, val options: StartOptions, val name: String, val hcRunPath: String?)

/** What the start script printed. */
enum class StartResult { STARTED, TAKEN, NO_TMUX, NO_FOLDER, ENDED_AT_ONCE, NOT_INSTALLED, UNKNOWN }

fun parseStart(output: String): StartResult = when {
    "HC_STARTED" in output -> StartResult.STARTED
    "HC_TAKEN" in output -> StartResult.TAKEN
    "HC_NOTMUX" in output -> StartResult.NO_TMUX
    "HC_NODIR" in output -> StartResult.NO_FOLDER
    "HC_GONE" in output -> StartResult.ENDED_AT_ONCE
    "HC_NOPROG" in output -> StartResult.NOT_INSTALLED
    else -> StartResult.UNKNOWN
}

/** The tool name hc-run enrols the session under: the profile's id, for a generic profile the name of its program (letters, digits, - and _), else `default`. */
fun toolName(h: HarnessProfile, program: String?): String {
    val n = (if (h.generic) program?.substringAfterLast('/') else h.id).orEmpty().lowercase()
    return if (Regex("[a-z0-9_-]{1,32}").matches(n)) n else "default"
}

/**
 * Answers the one-time question Claude Code asks when Code Mode is switched on for the first time ("Yes, turn on Code Mode"; Claude restarts after it). Claude 2.1.346 shows the options
 * without numbers (`❯ No, start without it` / `Yes, turn on Code Mode`), so the visible text decides: it looks at the screen of the session once a second for at most 90 s; only when the
 * "Yes, turn on Code Mode" line is there it acts, with Down while the cursor (❯) is not on that line, with Enter once it is, and then it is done (at most 3 keys). Everything else on the screen stays untouched.
 */
fun codeModeAnswerScript(session: String): String {
    val t = "-t ${shq("=$session:")}"
    val tm = "tmux -L ${shq(HC_SOCKET)}"
    return "( i=0; n=0; while [ \$i -lt 90 ] && [ \$n -lt 3 ]; do i=\$((i+1)); sleep 1; " +
        "$tm has-session -t ${shq("=$session")} 2>/dev/null || break; " +
        "l=\$($tm capture-pane -p $t 2>/dev/null | grep -iE 'Yes, turn on Code Mode' | head -n 1); " +
        "[ -n \"\$l\" ] || continue; n=\$((n+1)); " +
        "if printf '%s\\n' \"\$l\" | grep -qE '^[[:space:]]*(❯|›|>)'; then $tm send-keys $t Enter; break; else $tm send-keys $t Down; fi; done ) </dev/null >/dev/null 2>&1 &"
}

/**
 * The command that starts a harness in a new tmux session `hc-<name>` on the own socket `hc`, in [StartRequest.folder]. Every harness goes through `hc-run` if it is installed
 * (it makes the session, sets its secret and enrols it with the chat service). Every variable part is quoted word by word ([shq]), then the whole script once more
 * ([inSh]); the program is started by its absolute path so that the tmux server does not need our PATH. Environment (Code Mode) goes in as `env K=V`; a pre-command or a generic
 * profile runs as `sh -c '[pre &&] exec "$@"'` around the words, so the pre-command is the only text that is read as shell and the words stay words.
 */
fun buildStartCommand(r: StartRequest): String {
    require(validSessionName(r.name)) { "bad session name" }
    val session = "hc-${r.name}"
    val aw = requireNotNull(agentWords(r.harness, r.binaryPath, r.options)) { "bad parameters" }
    val inner = if (aw.env.isEmpty()) aw.words else listOf("env") + aw.env.map { "${it.key}=${it.value}" } + aw.words
    val words = if (aw.pre != null || r.harness.generic) listOf("sh", "-c", PATH_PREFIX + (aw.pre?.let { "{ $it\n} && " } ?: "") + "exec \"\$@\"", "sh") + inner else inner
    val start = if (r.hcRunPath != null) {
        // hc-run makes the session on the socket hc, sets its secret and enrols it; it starts in the folder we are in
        "${shq(r.hcRunPath)} -d --socket ${shq(HC_SOCKET)} --tool ${shq(toolName(r.harness, aw.words.first()))} ${shq(r.name)} -- ${commandLine(words)}" // options come before the name: after it everything belongs to the command
    } else {
        "tmux -L ${shq(HC_SOCKET)} new-session -d -s ${shq(session)} -c ${shq(r.folder)} -- ${commandLine(words)}" // several arguments: tmux runs them directly, not through sh -c
    }
    val exists = if (r.harness.generic) "command -v ${shq(aw.words.first())} >/dev/null 2>&1 || { echo HC_NOPROG; exit 0; }; " else ""
    val watcher = if (r.harness.id == "claude" && r.options.on("code_mode")) codeModeAnswerScript(session) else ""
    val script = PATH_PREFIX +
        "command -v tmux >/dev/null 2>&1 || { echo HC_NOTMUX; exit 0; }; " +
        "[ -d ${shq(r.folder)} ] || { echo HC_NODIR; exit 0; }; " + exists +
        "tmux -L ${shq(HC_SOCKET)} has-session -t ${shq("=$session")} 2>/dev/null && { echo HC_TAKEN; exit 0; }; " +
        "cd ${shq(r.folder)} && ${if (r.harness.id == "claude") botFolderFiles() else hookInstallLine(r.harness.id)}$start >/dev/null 2>&1; sleep 1; " +
        "if tmux -L ${shq(HC_SOCKET)} has-session -t ${shq("=$session")} 2>/dev/null; then $watcher echo HC_STARTED; else echo HC_GONE; fi"
    return inSh(script)
}

/** The sessions in `tmux -L hc` that have our prefix, to avoid a name that is taken. */
fun listOurSessionsCommand(): String = inSh(PATH_PREFIX + "tmux -L ${shq(HC_SOCKET)} list-sessions -F '#{session_name}' 2>/dev/null; true")

fun parseOurSessions(output: String): Set<String> = output.lineSequence().map { it.trim() }.filter { it.startsWith("hc-") }.map { it.removePrefix("hc-") }.toSet()

/** The folder the session `hc-<name>` runs in (what its pane reports), for starting it again. */
fun paneFolderCommand(name: String): String = inSh(PATH_PREFIX + "tmux -L ${shq(HC_SOCKET)} display-message -p -t ${shq("=hc-$name:")} '#{pane_current_path}' 2>/dev/null; true")

/** Ends the tmux session `hc-<name>` (only that one, by exact name) so that it can be started again, this time with the channel. */
fun killSessionCommand(name: String): String = killTmuxSessionCommand(HC_SOCKET, "hc-$name")

/** Ends one tmux session by its exact name on the server [socket] (`-L`), e.g. a foreign one that is to be started again under the chat service. */
fun killTmuxSessionCommand(socket: String, session: String): String = inSh(PATH_PREFIX + "tmux -L ${shq(socket)} kill-session -t ${shq("=$session")} 2>/dev/null; true")
