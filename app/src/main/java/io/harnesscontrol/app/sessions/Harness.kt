package io.harnesscontrol.app.sessions

/** How the app learns what a session does: [HOOKS] reported by the agent's own hooks (Claude), [NOTIFY] a notice at the end of a turn (Codex), [SCREEN] only by reading the screen. */
enum class StatusKind { HOOKS, NOTIFY, SCREEN }

/** [TOGGLE]: on or off. [VALUE]: a word (a model, an effort) that fills `%s` in [ProfileOption.args]; [choices] are only suggestions. */
enum class OptType { TOGGLE, VALUE }

/**
 * One switch of the start dialog. [id] is one of the known ids (bypass, code_mode, continue, model, effort) the dialog has a text for. [args] go to the command line, [env] to the
 * environment; [lead] puts [args] right behind the program (`codex resume --last` needs that). Only fixed text from here ever reaches the command line, the user's value only as one word.
 */
data class ProfileOption(val id: String, val type: OptType, val args: List<String> = emptyList(), val env: Map<String, String> = emptyMap(), val lead: Boolean = false, val choices: List<String> = emptyList())

private fun toggle(id: String, vararg args: String, env: Map<String, String> = emptyMap(), lead: Boolean = false) = ProfileOption(id, OptType.TOGGLE, args.toList(), env, lead)
private fun value(id: String, vararg args: String, choices: List<String> = emptyList()) = ProfileOption(id, OptType.VALUE, args.toList(), choices = choices)

const val CODE_MODE_ENV = "CLAUDE_CODE_EXPERIMENTAL_CODE_MODE"

/** Where the limits of a session come from: [STATUSLINE] Claude Code's status line JSON, [APP_SERVER] Codex `account/rateLimits/read`, [AGY_USAGE] `agy usage --json`, [NONE] nothing official. */
enum class UsageSource { STATUSLINE, APP_SERVER, AGY_USAGE, NONE }

/**
 * A coding assistant that runs in a terminal. All of this is data, so another one is one more line: [binary] is the command, [packages] names the
 * folders of its npm/pip packages (it often runs as `node …/claude-code/cli.js`), [base] what always stands right behind the program (`goose session`), [options] its start switches,
 * [defaults] and [defaultExtras] what the dialog is filled with the first time (the user can switch each off), [status] how its state is known,
 * [interruptKey] the tmux key that stops it (`Escape`, `C-c`), [usage] where its limits come from. [generic]: the user names the command himself (no fixed [binary]).
 */
data class HarnessProfile(
    val id: String, val label: String, val binary: String, val packages: List<String> = emptyList(),
    val options: List<ProfileOption> = emptyList(), val status: StatusKind = StatusKind.SCREEN, val interruptKey: String = "C-c", val generic: Boolean = false,
    val base: List<String> = emptyList(), val defaults: Map<String, String> = emptyMap(), val defaultExtras: List<String> = emptyList(), val usage: UsageSource = UsageSource.NONE,
) {
    fun option(id: String) = options.firstOrNull { it.id == id }
}

val HARNESSES: List<HarnessProfile> = listOf(
    HarnessProfile(
        "claude", "Claude Code", "claude", listOf("claude-code"),
        listOf(
            toggle("bypass", "--dangerously-skip-permissions"),
            toggle("code_mode", env = mapOf(CODE_MODE_ENV to "1")),
            toggle("continue", "--continue"),
            value("model", "--model", "%s", choices = listOf("opus", "sonnet", "haiku", "fable")),
            value("effort", "--effort", "%s", choices = listOf("low", "medium", "high", "xhigh", "max")),
            value("perm", "--permission-mode", "%s", choices = listOf("default", "acceptEdits", "plan", "auto")),
        ),
        StatusKind.HOOKS, "Escape", defaults = mapOf("effort" to "high"), usage = UsageSource.STATUSLINE,
    ),
    HarnessProfile(
        "codex", "Codex CLI", "codex", listOf("codex"),
        listOf(
            toggle("bypass", "--dangerously-bypass-approvals-and-sandbox"),
            toggle("continue", "resume", "--last", lead = true),
            value("model", "--model", "%s"),
            value("effort", "-c", "model_reasoning_effort=%s", choices = listOf("low", "medium", "high", "xhigh")),
        ),
        StatusKind.NOTIFY, "C-c", defaults = mapOf("effort" to "high"), defaultExtras = listOf("--no-alt-screen"), usage = UsageSource.APP_SERVER,
    ),
    HarnessProfile("opencode", "OpenCode", "opencode", listOf("opencode", "opencode-ai"), listOf(toggle("bypass", "--auto"), toggle("continue", "--continue"))),
    HarnessProfile("agy", "Antigravity CLI", "agy", listOf("antigravity"), listOf(toggle("bypass", "--dangerously-skip-permissions"), toggle("continue", "--continue"), value("model", "--model", "%s"), value("effort", "--effort", "%s")), defaults = mapOf("effort" to "high"), usage = UsageSource.AGY_USAGE),
    HarnessProfile("gemini", "Gemini CLI", "gemini", listOf("gemini-cli", "gemini"), listOf(toggle("bypass", "--yolo"), toggle("continue", "--resume"), value("model", "--model", "%s"), value("approval", "--approval-mode", "%s", choices = listOf("default", "auto_edit", "plan")))),
    HarnessProfile("aider", "aider", "aider", listOf("aider"), listOf(toggle("bypass", "--yes-always"), toggle("continue", "--restore-chat-history"), value("model", "--model", "%s"), value("effort", "--reasoning-effort", "%s", choices = listOf("low", "medium", "high")))),
    HarnessProfile("grok", "Grok Build (Cursor CLI)", "grok", listOf("grok"), listOf(toggle("bypass", "--always-approve"), toggle("continue", "--continue"), value("model", "--model", "%s"), value("effort", "--effort", "%s")), defaults = mapOf("effort" to "high"), defaultExtras = listOf("--no-alt-screen")),
    HarnessProfile("copilot", "GitHub Copilot CLI", "copilot", listOf("copilot"), listOf(toggle("bypass", "--allow-all"), toggle("continue", "--continue"), value("model", "--model", "%s"), value("effort", "--effort", "%s", choices = listOf("low", "medium", "high", "xhigh", "max")))),
    HarnessProfile("goose", "goose", "goose", base = listOf("session"), options = listOf(toggle("continue", "--resume"))),
    HarnessProfile("amp", "Amp", "amp"),
    HarnessProfile("qwen", "Qwen Code", "qwen", listOf("qwen-code"), listOf(toggle("bypass", "--yolo"), toggle("continue", "--continue"), value("model", "--model", "%s")), StatusKind.SCREEN, "Escape"),
    HarnessProfile("crush", "Crush", "crush", emptyList(), listOf(toggle("bypass", "--yolo"), toggle("continue", "--continue"))),
)

/** For any other agent: the user types the command (and its parameters) in the start dialog. Not in [HARNESSES]: it has no program to look for and to detect. */
val GENERIC_PROFILE = HarnessProfile("generic", "Other agent", "", options = emptyList(), generic = true)

private val INTERPRETERS = setOf("node", "nodejs", "python", "python3", "python3.9", "python3.10", "python3.11", "python3.12", "python3.13", "bash", "sh", "dash", "zsh", "env", "bun", "deno", "npx", "uv", "uvx")

private fun base(path: String) = path.substringAfterLast('/')

/**
 * The harness a process line (the `args` of `ps`) belongs to, or null. Looks only at the program itself: its name, or for an interpreter the script it runs.
 * A file that merely has the name in it (`vim claude.txt`, `./claude-notes.sh`) is not a harness.
 */
fun matchHarness(args: String, profiles: List<HarnessProfile> = HARNESSES): HarnessProfile? {
    val t = args.trim().split(Regex("\\s+"))
    if (t.isEmpty() || t[0].isEmpty()) return null
    val first = base(t[0]).removePrefix("-") // a login shell shows as -bash
    val target = if (first in INTERPRETERS) t.drop(1).firstOrNull { !it.startsWith("-") && !it.contains('=') } else t[0]
    if (target == null) return null
    val name = base(target).substringBeforeLast('.', base(target)).removeSuffix(".cjs")
    // Claude Code's own helpers run as `claude daemon run`, `claude bg-spare` (the spare one waits in /tmp/cc-daemon-<uid>/…/spare), `claude bg-pty-host`: no session
    val sub = t.drop(t.indexOf(target) + 1).firstOrNull()
    if (sub != null && (sub == "daemon" || sub.startsWith("bg-"))) return null
    return profiles.firstOrNull { p -> name == p.binary || (first in INTERPRETERS && p.packages.any { "/$it/" in target }) }
}
