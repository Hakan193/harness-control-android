package io.harnesscontrol.app.quick

import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq

/** One slash command of a tool: [name] without the slash; [takesArg]: it needs or may take a word after it; [custom]: from the user's own files, not built in. */
data class SlashCommand(val name: String, val takesArg: Boolean = false, val custom: Boolean = false)

/**
 * The slash commands the chat offers. The built-in lists are written from the documentation of each tool (not read from a running session, and they change with
 * the version of the tool); what the session itself has (own commands and skills) is read from its folders when the list is opened and added at the end.
 */
object Slash {
    private fun cmds(vararg names: String) = names.map { n -> SlashCommand(n.removeSuffix("*"), n.endsWith("*")) }

    private val CLAUDE = cmds(
        "model*", "compact*", "clear", "cost", "usage", "status", "context", "resume*", "permissions", "config", "memory", "mcp", "agents", "review", "init", "doctor",
        "export*", "hooks", "add-dir*", "rewind", "todos", "vim", "terminal-setup", "statusline", "output-style*", "ide", "login", "logout", "help", "exit",
    )
    private val CODEX = cmds("model", "approvals", "new", "init", "compact", "diff", "mention*", "status", "mcp", "review", "logout", "quit")
    private val GEMINI = cmds("help", "chat*", "clear", "compress", "copy", "memory*", "tools", "mcp", "stats", "theme", "auth", "about", "restore*", "editor", "quit")
    private val AIDER = cmds("add*", "drop*", "clear", "commit*", "diff", "undo", "run*", "test*", "model*", "ask*", "code*", "architect*", "tokens", "reset", "help", "exit")
    private val OTHER = cmds("help", "clear", "model*", "status", "exit")

    fun builtIn(tool: String): List<SlashCommand> = tool.lowercase().let { t ->
        when {
            t.startsWith("claude") -> CLAUDE
            t.startsWith("codex") -> CODEX
            t.startsWith("gemini") -> GEMINI
            t.startsWith("aider") -> AIDER
            else -> OTHER
        }
    }

    /** Model names `/model` takes (Claude Code's own aliases); other tools list theirs in their own menu, so none here. */
    fun models(tool: String): List<String> = if (tool.lowercase().startsWith("claude")) listOf("default", "opus", "sonnet", "haiku", "opusplan") else emptyList()

    private val NAME = Regex("[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}")

    /** What [listCustomCommand] printed: "C:<file>.md" is a command file, "S:<folder>" a skill. Hidden entries, odd names and other files are ignored. */
    fun parseCustom(output: String): List<SlashCommand> = output.lines().mapNotNull { l ->
        when {
            l.startsWith("C:") && l.endsWith(".md") -> l.removePrefix("C:").removeSuffix(".md")
            l.startsWith("S:") -> l.removePrefix("S:")
            else -> null
        }?.takeIf { NAME.matches(it) }
    }.distinct().sorted().map { SlashCommand(it, custom = true) }

    fun merge(builtIn: List<SlashCommand>, custom: List<SlashCommand>): List<SlashCommand> = builtIn + custom.filter { c -> builtIn.none { it.name == c.name } }

    /** The commands to suggest while [typed] is "/" plus the start of a name: names that start with it first, then names that contain it; at most 8. */
    fun suggest(list: List<SlashCommand>, typed: String): List<SlashCommand> {
        if (!typed.startsWith("/") || typed.any { it.isWhitespace() }) return emptyList()
        val q = typed.drop(1).lowercase()
        return (list.filter { it.name.lowercase().startsWith(q) } + list.filter { !it.name.lowercase().startsWith(q) && q in it.name.lowercase() }).take(8)
    }

    /** True if [text] is one line "/name" or "/name argument" of a known command: this goes into the session as a command, not as a message. */
    fun isCommand(text: String, list: List<SlashCommand>): Boolean {
        if ('\n' in text || !text.startsWith("/")) return false
        val name = text.drop(1).substringBefore(' ')
        val rest = text.drop(1).substringAfter(' ', "")
        val c = list.firstOrNull { it.name == name } ?: return false
        return rest.isBlank() || c.takesArg
    }

    /** A shell command that prints the commands and skills of the session: the folder it works in, then the user's home. */
    fun listCustomCommand(socket: String, session: String): String = inSh(
        "P=\$(tmux -L ${shq(socket)} display-message -p -t ${shq("=$session:")} '#{pane_current_path}' 2>/dev/null); " +
            "for d in \"\$P/.claude/commands\" \"\$HOME/.claude/commands\"; do [ -d \"\$d\" ] && ls -1 \"\$d\" | sed 's/^/C:/'; done; " +
            "for d in \"\$P/.claude/skills\" \"\$HOME/.claude/skills\"; do [ -d \"\$d\" ] && ls -1 \"\$d\" | sed 's/^/S:/'; done; true",
    )

    /** Types [text] into the session like [sendCommand] (with Enter), waits [waitSeconds] and prints what the screen shows: for answers like /cost that the session only shows on its screen. */
    fun runAndLook(socket: String, session: String, text: String, bufferId: String, waitSeconds: Int): String = inSh(
        "( " + sendCommand(socket, session, text, true, bufferId) + " ); sleep $waitSeconds; tmux -L ${shq(socket)} capture-pane -p -t ${shq("=$session:")} -S -80",
    )

    /** Prints what the session's screen shows now (with a little of what scrolled off). */
    fun peekCommand(socket: String, session: String): String = inSh("tmux -L ${shq(socket)} capture-pane -p -t ${shq("=$session:")} -S -40")

    /** The last [maxLines] lines of a screen: no marker lines of [sendCommand], no blank lines at the edges, no trailing blanks. */
    fun screenTail(output: String, maxLines: Int): String =
        output.lines().map { it.trimEnd() }.filter { it != "HC_SENT" && it != "HC_FAILED" }.dropWhile { it.isEmpty() }.dropLastWhile { it.isEmpty() }.takeLast(maxLines).joinToString("\n")
}
