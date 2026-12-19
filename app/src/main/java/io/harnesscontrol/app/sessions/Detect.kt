package io.harnesscontrol.app.sessions

/** A tmux session of the user, as `tmux -L <socket>` names it. [attached]: how many terminals look at it right now. */
data class TmuxRef(val socket: String, val session: String, val attached: Int)

/** A running assistant: which one, where, since when, and the tmux session it lives in (null = started outside tmux). */
data class DetectedSession(val harness: HarnessProfile, val folder: String?, val ageSeconds: Long?, val pid: Int, val tmux: TmuxRef?) {
    /** The sessions the app starts itself: tmux socket "hc", session "hc-<name>". */
    val isOurs get() = tmux?.socket == HC_SOCKET && tmux.session.startsWith("hc-")
}

const val HC_SOCKET = "hc"

private const val SEP = "\u001f"

/** tmux prints control characters as \\037 in its own output, so its fields are separated by this printable text instead. */
const val TMUX_SEP = "@@HC@@"

/**
 * One command that lists, in plain lines: the tmux servers of this user (sockets under /tmp/tmux-UID) with all their panes, and the user's processes that matter.
 * Lines: `S<sep>socket`, `P<sep>socket<sep>session<sep>created<sep>attached<sep>panePid<sep>cwd<sep>command`, `X<sep>pid ppid seconds args` (or `Y` with ps' [[dd-]hh:]mm:ss), at the end `E` (all of it came).
 * Of the processes only the ones of an agent ([harnessWords]) with their arguments (cut at 400 characters) and their parents (without arguments, for the way up to the tmux pane) are printed:
 * on a server with a long process list the two complete `ps` listings were 459 412 bytes and the app kept 64 KiB of them.
 */
fun detectCommand(profiles: List<HarnessProfile> = HARNESSES): String {
    val words = profiles.flatMap { listOf(it.binary) + it.packages }.filter { Regex("[A-Za-z0-9_-]+").matches(it) }.distinct().joinToString("|")
    fun pick(tag: String, field: String) = "ps -u \"${'$'}(id -un)\" -o pid=,ppid=,$field=,args= 2>/dev/null | awk -v S=\"${'$'}S\" -v T=$tag -v RE='$words' '" +
        "{ p=${'$'}1; pp[p]=${'$'}2; tm[p]=${'$'}3; a=${'$'}0; sub(/^ *[0-9]+ +[0-9]+ +[^ ]+ */, \"\", a); ar[p]=substr(a, 1, 400); if (a ~ RE) { m[++n]=p; hit[p]=1 } } " +
        "END { for (i=1; i<=n; i++) { p=m[i]; h=0; while (p != \"\" && (p in pp) && !(p in seen) && h++ < 40) { seen[p]=1; print T S p \" \" pp[p] \" \" tm[p] \" \" (p in hit ? ar[p] : \"\"); p=pp[p] } } }'"
    return """TS='@@HC@@'; S=${'$'}(printf '\037'); d="${'$'}{TMUX_TMPDIR:-/tmp}/tmux-${'$'}(id -u)"
for f in "${'$'}d"/*; do [ -S "${'$'}f" ] || continue; k=${'$'}(basename "${'$'}f"); printf 'S%s%s\n' "${'$'}S" "${'$'}k"
tmux -L "${'$'}k" list-panes -a -F "P${'$'}{TS}${'$'}k${'$'}{TS}#{session_name}${'$'}{TS}#{session_created}${'$'}{TS}#{session_attached}${'$'}{TS}#{pane_pid}${'$'}{TS}#{pane_current_path}${'$'}{TS}#{pane_current_command}" 2>/dev/null; done
${pick("X", "etimes")}
${pick("Y", "etime")}
printf 'E\n'"""
}

val DETECT_COMMAND = detectCommand()

/** True if the output of [DETECT_COMMAND] came to its end (the line `E`): it was not cut off on the way. */
fun detectComplete(output: String): Boolean = output.trimEnd().lineSequence().lastOrNull() == "E"

/** Seconds of ps' `etime` ([[dd-]hh:]mm:ss). */
fun parseEtime(s: String): Long? {
    val days = if ('-' in s) s.substringBefore('-').toLongOrNull() ?: return null else 0L
    val p = s.substringAfter('-').split(':').map { it.toLongOrNull() ?: return null }
    return days * 86400 + when (p.size) { 3 -> p[0] * 3600 + p[1] * 60 + p[2]; 2 -> p[0] * 60 + p[1]; else -> return null }
}

private class Proc(val pid: Int, val ppid: Int, val age: Long?, val args: String)
private class Pane(val socket: String, val session: String, val created: Long?, val attached: Int, val pid: Int, val cwd: String?)

/**
 * Reads the output of [DETECT_COMMAND]. A harness process is tied to the tmux pane whose process is it or one of its parents; per tmux session one entry
 * (the process closest to the pane). [now] is the server's time in Unix seconds when the output was made, for the age of a session from tmux's creation time.
 */
fun parseDetect(output: String, now: Long, profiles: List<HarnessProfile> = HARNESSES): List<DetectedSession> {
    val panes = mutableListOf<Pane>()
    val procs = LinkedHashMap<Int, Proc>()
    for (line in output.lineSequence()) {
        if (line.startsWith("P$TMUX_SEP")) {
            val f = line.split(TMUX_SEP)
            if (f.size == 8) panes += Pane(f[1], f[2], f[3].toLongOrNull(), f[4].toIntOrNull() ?: 0, f[5].toIntOrNull() ?: continue, f[6].ifEmpty { null })
            continue
        }
        val f = line.split(SEP)
        when (f.firstOrNull()) {
            "X", "Y" -> if (f.size >= 2) {
                val m = Regex("^\\s*(\\d+)\\s+(\\d+)\\s+(\\S+)\\s*(.*)$").find(f[1]) ?: continue
                val age = if (f[0] == "X") m.groupValues[3].toLongOrNull() else parseEtime(m.groupValues[3])
                val pid = m.groupValues[1].toInt()
                if (f[0] == "X" || pid !in procs) procs[pid] = Proc(pid, m.groupValues[2].toInt(), age, m.groupValues[4])
            }
        }
    }
    val byPanePid = panes.groupBy { it.pid }
    fun paneOf(p: Proc): Pane? {
        var cur: Proc? = p; var hops = 0
        while (cur != null && hops++ < 30) { byPanePid[cur.pid]?.firstOrNull()?.let { return it }; cur = procs[cur.ppid] }
        return null
    }
    val found = LinkedHashMap<String, DetectedSession>()
    for (p in procs.values) {
        val h = matchHarness(p.args, profiles) ?: continue
        val pane = paneOf(p)
        val key = if (pane != null) "t:${pane.socket}:${pane.session}" else "p:${p.pid}"
        val old = found[key]
        if (old != null && (old.ageSeconds ?: 0) >= (p.age ?: 0)) continue // keep the older process (the parent), not its helpers
        found[key] = DetectedSession(h, pane?.cwd, pane?.created?.let { (now - it).coerceAtLeast(0) } ?: p.age, p.pid, pane?.let { TmuxRef(it.socket, it.session, it.attached) })
    }
    return found.values.sortedWith(compareBy({ !it.isOurs }, { it.tmux == null }, { it.tmux?.socket }, { it.tmux?.session }, { it.pid }))
}

/** Folder of each process that has none yet (`readlink /proc/<pid>/cwd`); the pids are numbers, so nothing here needs quoting. */
fun cwdCommand(pids: List<Int>): String = "for p in ${pids.joinToString(" ")}; do printf '%s\\037%s\\n' \"${'$'}p\" \"${'$'}(readlink /proc/${'$'}p/cwd 2>/dev/null)\"; done"

fun parseCwds(output: String): Map<Int, String> = output.lineSequence().mapNotNull { l -> l.split(SEP).takeIf { it.size == 2 && it[1].isNotEmpty() }?.let { (it[0].toIntOrNull() ?: return@mapNotNull null) to it[1] } }.toMap()

fun withFolders(list: List<DetectedSession>, cwds: Map<Int, String>) = list.map { if (it.folder == null) it.copy(folder = cwds[it.pid]) else it }
