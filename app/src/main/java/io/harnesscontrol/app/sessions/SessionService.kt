package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.ssh.ExecResult

sealed interface StartOutcome {
    class Started(val name: String, val tmux: TmuxRef) : StartOutcome

    /** Not started: [why] says what the server reported, or a reason of the app (BAD_ARGS: an open quote in the parameters, NOT_INSTALLED, BAD_NAME). */
    class Failed(val why: String) : StartOutcome
}

/** What the screens do with a server's sessions; [exec] runs one command on the server (over the open SSH connection) and returns null if that is not possible. */
class SessionService(private val exec: suspend (String) -> ExecResult?, private val now: () -> Long = { System.currentTimeMillis() / 1000 }) {
    /** Runs one command and returns its output; null if the server cannot be asked. */
    suspend fun run(command: String): String? = exec(command)?.output

    /** True if the last [detect] did not get the whole answer of the server (too long, or cut off on the way): some sessions may be missing. */
    @Volatile var detectCut = false
        private set

    /** Running assistants of the user on the server: tmux sessions of all sockets, and processes outside tmux. Empty if the server cannot be asked. */
    suspend fun detect(): List<DetectedSession> {
        val r = exec(inSh(DETECT_COMMAND)) ?: return emptyList()
        val out = r.output
        detectCut = r.truncated || !detectComplete(out) // a cut list is told to the user, not shown as if it were whole
        val serverNow = exec(inSh("date +%s"))?.output?.trim()?.toLongOrNull() ?: now()
        val found = parseDetect(out, serverNow)
        val noFolder = found.filter { it.folder == null }.map { it.pid }
        return if (noFolder.isEmpty()) found else withFolders(found, parseCwds(exec(inSh(cwdCommand(noFolder)))?.output.orEmpty()))
    }

    /** Which harnesses (and tmux, hc-run) are installed: name -> absolute path. */
    suspend fun installed(): Map<String, String> = exec(installedCommand())?.output?.let(::parseInstalled).orEmpty()

    suspend fun ourNames(): Set<String> = exec(listOurSessionsCommand())?.output?.let(::parseOurSessions).orEmpty()

    /**
     * Starts [harness] in [folder] in a new session `hc-<name>` with what the start dialog collected ([options], see [agentWords]). Claude always gets its channel parameter
     * ([withChannelFlag]) and, if missing, `.mcp.json` and the hooks in the folder. The options are remembered for the session ([remember], see [Remembered]) so that a restart repeats them.
     */
    suspend fun start(harness: HarnessProfile, installed: Map<String, String>, folder: String, options: StartOptions, name: String, remember: ((Remembered) -> Unit)? = null): StartOutcome {
        val path = if (harness.generic) null else installed[harness.binary] ?: return StartOutcome.Failed("NOT_INSTALLED")
        if (!validSessionName(name)) return StartOutcome.Failed("BAD_NAME")
        if (agentWords(harness, path, options) == null) return StartOutcome.Failed("BAD_ARGS")
        val r = StartRequest(harness, path, folder, options, name, installed["hc-run"])
        val result = parseStart(exec(buildStartCommand(r))?.output.orEmpty())
        return if (result == StartResult.STARTED) { remember?.invoke(Remembered(harness.id, folder, options)); StartOutcome.Started(name, TmuxRef(HC_SOCKET, "hc-$name", 0)) } else StartOutcome.Failed(result.name)
    }

    /**
     * A session is ended and started again in the same folder under the same name, now under the chat service and with `--continue` (the agent takes up its last conversation of the folder). What was typed
     * and not sent is lost, the chat keeps its history. [was] are the switches the session had (what [Remembered] kept); without them it is Claude with nothing but `--continue`.
     */
    suspend fun restartWithChannel(name: String, installed: Map<String, String>, knownFolder: String? = null, was: Remembered? = null, remember: ((Remembered) -> Unit)? = null): StartOutcome {
        if (!validSessionName(name)) return StartOutcome.Failed("BAD_NAME")
        val h = (HARNESSES + GENERIC_PROFILE).firstOrNull { it.id == was?.harness } ?: HARNESSES.first { it.id == "claude" }
        // the pane says where it runs; a session that ended has no pane any more: then the folder the service knew
        val folder = exec(paneFolderCommand(name))?.output?.trim()?.takeIf { it.startsWith("/") } ?: knownFolder?.takeIf { it.startsWith("/") } ?: was?.folder?.takeIf { it.startsWith("/") } ?: return StartOutcome.Failed("NO_FOLDER")
        exec(killSessionCommand(name))
        return start(h, installed, folder, (was?.options ?: StartOptions()).toggled("continue", h.option("continue") != null), name, remember)
    }

    /** A running session that is not under the chat service: [session] ends (a tmux session only; one that runs outside tmux cannot be taken over) and starts again in its folder under the name [name] with `--continue`. */
    suspend fun takeOver(s: DetectedSession, installed: Map<String, String>, name: String, was: Remembered?, remember: ((Remembered) -> Unit)? = null): StartOutcome {
        val t = s.tmux ?: return StartOutcome.Failed("NOT_TMUX")
        val folder = s.folder?.takeIf { it.startsWith("/") } ?: return StartOutcome.Failed("NO_FOLDER")
        if (!validSessionName(name) || !Regex("[A-Za-z0-9_.-]{1,64}").matches(t.socket)) return StartOutcome.Failed("BAD_NAME")
        val h = s.harness
        val o = (was?.options ?: StartOptions()).toggled("continue", h.option("continue") != null)
        if (installed[h.binary] == null) return StartOutcome.Failed("NOT_INSTALLED")
        exec(killTmuxSessionCommand(t.socket, t.session))
        return start(h, installed, folder, o, name, remember)
    }
}

/** What a session was started with, kept per session name so that a new start of it knows the switches ([StartPrefs]). */
data class Remembered(val harness: String, val folder: String, val options: StartOptions)
