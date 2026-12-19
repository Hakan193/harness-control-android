package io.harnesscontrol.app.core

/** The tmux session the app attaches to or creates, so a dropped connection loses nothing that runs on the server. */
object Tmux {
    const val SESSION = "harness"

    /** Only letters, digits, - and _ survive: the name ends up in a shell command line. */
    fun safeName(raw: String): String = raw.filter { it.isLetterOrDigit() && it.code < 128 || it == '-' || it == '_' }.ifEmpty { SESSION }

    /** Exit status 0 = tmux is installed (and found the way the next command will find it). */
    fun probeCommand(binary: String = "tmux") = "command -v $binary >/dev/null 2>&1"

    /** Attach to the session, or create it if it does not exist (-A). */
    /** -u: this terminal is UTF-8 whatever the server says; without it tmux draws every umlaut as "_" if the exec channel has no LANG. */
    fun attachCommand(name: String = SESSION, binary: String = "tmux") = "$binary -u new-session -A -s ${safeName(name)}"

    /** Attach to the tmux session of a chat instance (made by hc-run on its own tmux server "hc"); null if the name is not one hc-run makes. */
    fun attachInstance(name: String, binary: String = "tmux"): String? =
        if (Regex("[A-Za-z0-9_-]{1,56}").matches(name)) "$binary -u -L hc attach-session -t =hc-$name" else null

    /** Attach to any tmux session of the user: [socket] is the `-L` name, [session] the exact session name. Both are quoted, so odd names are only names. */
    fun attach(socket: String, session: String, binary: String = "tmux"): String? =
        if (Regex("[A-Za-z0-9_.-]{1,64}").matches(socket) && session.isNotEmpty() && session.none { it.isISOControl() }) "$binary -u -L ${io.harnesscontrol.app.sessions.shq(socket)} attach-session -t ${io.harnesscontrol.app.sessions.shq("=$session")}" else null

    /** The sessions of the user's own (default) tmux server, one name per line; says nothing (and fails quietly) if there is no tmux or no server running. */
    fun listCommand(binary: String = "tmux") = "$binary list-sessions -F '#{session_name}' 2>/dev/null; true"

    /** The names out of [listCommand]'s output: one per line, no empty ones, no control characters, none twice. */
    fun parseSessionNames(output: String): List<String> = output.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && it.none { c -> c.isISOControl() } && it.length <= 100 }.distinct().toList()

    /** What the chip types into the shell for a session: `tmux attach -t NAME`, the name quoted if it has anything but plain characters. No Enter: the user sends it himself. */
    fun attachTyped(name: String, binary: String = "tmux"): String = "$binary attach -t " + if (Regex("[A-Za-z0-9_.-]+").matches(name)) name else io.harnesscontrol.app.sessions.shq(name)
}
