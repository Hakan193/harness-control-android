package io.harnesscontrol.app.overview

import io.harnesscontrol.app.chat.Instance
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.sessions.HC_SOCKET
import io.harnesscontrol.app.sessions.TMUX_SEP
import io.harnesscontrol.app.sessions.TmuxRef
import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq

/**
 * What a session seems to be doing. **Only a guess** from the last lines of its screen and the time of its last output: the channel service will report
 * this properly later. The screens below are patterns known from the tools' documentation and from memory, not recordings; UNKNOWN is the honest answer when nothing fits.
 */
enum class SessionState { WORKING, WAITING, DONE, UNKNOWN }

private val WAITING = listOf(
    Regex("do you want to (proceed|make this edit|create|allow|run)", RegexOption.IGNORE_CASE), Regex("\\(y/n\\)|\\[y/n\\]|\\(Y\\)es/\\(N\\)o|\\[Y/n\\]|\\[y/N\\]", RegexOption.IGNORE_CASE),
    Regex("^\\s*[❯>›]?\\s*1\\.\\s+yes\\b", RegexOption.IGNORE_CASE), Regex("esc to cancel", RegexOption.IGNORE_CASE), Regex("press enter to (continue|confirm)", RegexOption.IGNORE_CASE),
    Regex("(allow|approve) (this )?(command|tool|edit|change)s?\\?", RegexOption.IGNORE_CASE), Regex("waiting for (your )?(approval|input|confirmation)", RegexOption.IGNORE_CASE),
)
private val WORKING = listOf(
    Regex("(esc|ctrl\\+c) to interrupt", RegexOption.IGNORE_CASE), Regex("^\\s*[✻✽✶✳✢·*]\\s+\\w+…"), Regex("\\b(thinking|working|running|generating)…", RegexOption.IGNORE_CASE),
    Regex("\\(\\d+s\\s*[·•]"), Regex("⠋|⠙|⠹|⠸|⠼|⠴|⠦|⠧|⠇|⠏"),
)
private val PROMPT = listOf(Regex("^\\s*[│|]?\\s*[>❯›]\\s*(\\S.*)?$"), Regex("^[A-Za-z0-9_.-]{1,20}>\\s*$"), Regex("[\$#%]\\s*$"), Regex("^\\s*[│|]\\s*>\\s"))

/** [lines]: the last lines of the screen; [idleSeconds]: seconds since the last output (null if not known). Output within [ACTIVE_SECONDS] counts as work, unless a question is on the screen. */
fun estimateState(lines: List<String>, idleSeconds: Long?): SessionState {
    val tail = lines.map { it.trimEnd() }.filter { it.isNotBlank() }.takeLast(12)
    if (tail.isEmpty()) return SessionState.UNKNOWN
    if (tail.any { l -> WAITING.any { it.containsMatchIn(l) } }) return SessionState.WAITING
    if (tail.any { l -> WORKING.any { it.containsMatchIn(l) } }) return SessionState.WORKING
    if (idleSeconds != null && idleSeconds < ACTIVE_SECONDS) return SessionState.WORKING
    if (tail.takeLast(4).any { l -> PROMPT.any { it.containsMatchIn(l) } }) return SessionState.DONE
    return SessionState.UNKNOWN
}

const val ACTIVE_SECONDS = 4L
private const val LINES = 14

/** One command that reads, for every session, the time of its last output and the last lines of its screen (read-only: capture-pane, display-message). */
fun captureCommand(refs: List<TmuxRef>): String {
    val sb = StringBuilder("printf 'N$TMUX_SEP%s\\n' \"\$(date +%s)\"; ")
    for (r in refs) {
        val target = shq("=${r.session}:")
        sb.append("printf 'B$TMUX_SEP%s$TMUX_SEP%s\\n' ${shq(r.socket)} ${shq(r.session)}; ")
        sb.append("tmux -L ${shq(r.socket)} display-message -p -t $target 'A$TMUX_SEP#{window_activity}' 2>/dev/null; ")
        sb.append("tmux -L ${shq(r.socket)} capture-pane -p -J -t $target -S -$LINES 2>/dev/null; printf 'E$TMUX_SEP\\n'; ")
    }
    return inSh(sb.toString())
}

/** Sessions by "socket/session": the state guess. [fallbackNow] is used if the server's time is missing in [output]. */
fun parseCaptures(output: String, fallbackNow: Long): Map<TmuxRef, SessionState> {
    val out = HashMap<String, SessionState>()
    var now = fallbackNow
    var cur: Pair<String, String>? = null
    var activity: Long? = null
    val lines = mutableListOf<String>()
    for (l in output.lineSequence()) {
        when {
            l.startsWith("N$TMUX_SEP") -> now = l.removePrefix("N$TMUX_SEP").trim().toLongOrNull() ?: now
            l.startsWith("B$TMUX_SEP") -> { val f = l.split(TMUX_SEP); cur = if (f.size == 3) f[1] to f[2] else null; activity = null; lines.clear() }
            l.startsWith("A$TMUX_SEP") && cur != null && activity == null && lines.isEmpty() -> activity = l.removePrefix("A$TMUX_SEP").trim().toLongOrNull()
            l.startsWith("E$TMUX_SEP") -> { cur?.let { (s, n) -> out["$s\u0000$n"] = estimateState(lines.toList(), activity?.let { (now - it).coerceAtLeast(0) }) }; cur = null }
            cur != null -> lines += l
        }
    }
    return out.entries.associate { (k, v) -> k.split('\u0000').let { TmuxRef(it[0], it[1], 0) } to v }
}

/**
 * What the session list says about a session: the state the channel service reports for it is exact (second value true, no "estimated"), only without such a report
 * the guess from the screen is shown (a session whose chat said "waiting for you" was listed as "state unknown (estimated)"). Idle, done and
 * waiting all mean "waiting for you", as in the traffic light of the chat; an ended session falls back to the guess.
 */
fun lineState(inst: Instance?, guess: SessionState?): Pair<SessionState?, Boolean> = when {
    inst == null || !inst.stateKnown || inst.state == RunState.ENDED -> guess to false
    inst.state == RunState.WORKING -> SessionState.WORKING to true
    else -> SessionState.WAITING to true
}

fun stateOf(map: Map<TmuxRef, SessionState>, r: TmuxRef?): SessionState? = r?.let { x -> map.entries.firstOrNull { it.key.socket == x.socket && it.key.session == x.session }?.value }
