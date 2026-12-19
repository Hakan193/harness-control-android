package io.harnesscontrol.app.changes

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq

/**
 * What one answer of the assistant changed in the folder, and putting those files back. The channel service writes the folder as a git commit at the start and
 * the end of every turn: `refs/hc/turns/<session>/<n>` is the state at the end, its parent the state at the start (server/PROTOKOLL.md 7i). Everything here only builds the
 * commands for that (run over SSH like [commitCommand]) and reads their output; nothing can push, and a reset never touches a commit or the branch, only the files of that turn.
 */
private const val READ = "GIT_OPTIONAL_LOCKS=0 git --no-pager -c core.fsmonitor=false -c core.pager=cat -c color.ui=never -c core.quotepath=off"
private const val REFS = "refs/hc/turns"
const val TURN_DIFF_LIMIT = 120_000

/** The same name the service uses in the ref: everything but letters, digits, `_` and `-` becomes `_`. */
fun turnRefSession(session: String): String = session.replace(Regex("[^A-Za-z0-9_-]"), "_").ifEmpty { "_" }

private fun ref(session: String, n: Int) = "$REFS/${turnRefSession(session)}/$n"

/** One turn that changed something: [start]/[end] are server clock seconds (start 0 = not known), the rest what `git diff --numstat` said. */
data class Turn(val n: Int, val start: Double, val end: Double, val files: Int, val added: Int, val removed: Int)

fun turnsCommand(root: String, session: String): String =
    inSh("$READ -C ${shq(root)} for-each-ref --format='%(refname:lstrip=4)%09%(contents:subject)' ${shq("$REFS/${turnRefSession(session)}/")} 2>/dev/null; true")

/** Lines `<n><TAB>hc-turn n=3 start=.. end=.. files=.. added=.. removed=..`; anything else (the `undo-n` safety refs, foreign refs) is skipped. Oldest first. */
fun parseTurns(output: String): List<Turn> = output.lines().mapNotNull { line ->
    val (name, subject) = line.split('\t', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
    val n = name.toIntOrNull() ?: return@mapNotNull null
    if (!subject.startsWith("hc-turn ")) return@mapNotNull null
    val f = subject.removePrefix("hc-turn ").split(' ').mapNotNull { p -> p.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }.toMap()
    fun d(k: String) = f[k]?.toDoubleOrNull()
    Turn(n, d("start") ?: 0.0, d("end") ?: return@mapNotNull null, d("files")?.toInt() ?: return@mapNotNull null, d("added")?.toInt() ?: 0, d("removed")?.toInt() ?: 0)
}.sortedBy { it.n }

/** A reply that arrives a little after the snapshot (a session without channel gets its bubble from `done`) still belongs to the turn. */
private const val SLACK = 5.0

/** The turn a message of time [ts] belongs to: after its start (or, without a known start, after the turn before ended) and not later than shortly after its end. */
fun turnAt(turns: List<Turn>, ts: Double): Turn? {
    if (ts <= 0.0) return null
    return turns.withIndex().lastOrNull { (i, t) ->
        val from = if (t.start > 0) t.start - 1.0 else turns.getOrNull(i - 1)?.end ?: 0.0
        ts >= from && ts <= t.end + SLACK
    }?.value
}

/** The turn whose changes are shown under the entry [idx]: only under the LAST text of the assistant of that turn (one chip per answer), and only if it changed something. */
fun chipTurn(items: List<Item>, idx: Int, turns: List<Turn>): Turn? {
    val me = items.getOrNull(idx) as? TextItem ?: return null
    if (me.sender != Sender.ASSISTANT || me.attachment != null) return null
    val t = turnAt(turns, me.ts)?.takeIf { it.files > 0 } ?: return null
    for (j in idx + 1 until items.size) {
        val x = items[j]
        if (x.ts > t.end + SLACK) break
        if (x is TextItem && x.sender == Sender.ASSISTANT && x.attachment == null && turnAt(turns, x.ts)?.n == t.n) return null
    }
    return t
}

/** The difference of the turn: what the answer changed, the states in the commit and its parent. At most [TURN_DIFF_LIMIT] bytes. */
fun turnDiffCommand(root: String, session: String, n: Int): String {
    val r = ref(session, n)
    return inSh("cd ${shq(root)} && $READ diff --no-color --no-ext-diff --no-textconv --no-renames ${shq("$r^")} ${shq(r)} 2>&1 | head -c ${TURN_DIFF_LIMIT + 1}; true")
}

fun parseTurnDiff(output: String): DiffText = if (output.length > TURN_DIFF_LIMIT) DiffText(output.take(TURN_DIFF_LIMIT), true) else DiffText(output, false)

/** A file of a turn: [status] is git's letter (M changed, A new in this turn, D deleted in this turn, T type changed), [path] relative to the repository's top folder. */
data class TurnFile(val status: Char, val path: String) {
    val isNew get() = status == 'A'
}

fun turnFilesCommand(root: String, session: String, n: Int): String {
    val r = ref(session, n)
    return inSh("cd ${shq(root)} && $READ diff --name-status -z --no-renames ${shq("$r^")} ${shq(r)} 2>&1; true")
}

fun parseTurnFiles(output: String): List<TurnFile> {
    val parts = output.split('\u0000')
    val out = mutableListOf<TurnFile>()
    var i = 0
    while (i + 1 < parts.size) {
        val s = parts[i]; val p = parts[i + 1]
        if (s.length == 1 && s[0] in "MADT" && p.isNotEmpty()) { out += TurnFile(s[0], p); i += 2 } else return emptyList() // not what git says: show nothing rather than guess
    }
    return out
}

/** A path from [parseTurnFiles] is safe to put into a command: relative (an empty first part is a leading `/`), inside the repository (git never says otherwise; this is the second lock before `rm`). */
fun safeRelative(p: String) = p.isNotEmpty() && p.split('/').none { it == ".." || it.isEmpty() } && '\u0000' !in p

/**
 * Puts the files of the turn back to the state before it: changed and deleted files are restored from the parent commit (the index is not touched), new files only
 * if [removeNew]. Before that the tracked changes of the folder are kept in `refs/hc/turns/<session>/undo-<n>` (`git stash create` writes a commit and changes nothing).
 * Null if there is nothing to do. Output: HC_DONE or HC_FAILED.
 */
fun resetCommand(root: String, session: String, n: Int, files: List<TurnFile>, removeNew: Boolean): String? {
    val back = files.filter { !it.isNew && safeRelative(it.path) }.map { shq(it.path) }
    val gone = if (removeNew) files.filter { it.isNew && safeRelative(it.path) }.map { shq(it.path) } else emptyList()
    if (back.isEmpty() && gone.isEmpty()) return null
    val r = ref(session, n)
    val undo = "$REFS/${turnRefSession(session)}/undo-$n"
    val restore = if (back.isEmpty()) "true" else "git --literal-pathspecs restore --source=${shq("$r^")} --worktree -- ${back.joinToString(" ")}"
    val remove = if (gone.isEmpty()) "true" else "rm -f -- ${gone.joinToString(" ")}"
    return inSh(
        "cd ${shq(root)} && { U=\$(git -c user.name=hc -c user.email=hc@localhost stash create 2>/dev/null); [ -z \"\$U\" ] || git update-ref ${shq(undo)} \"\$U\"; } ; " +
            "$restore 2>&1 && $remove 2>&1 && echo HC_DONE || echo HC_FAILED",
    )
}

fun resetDone(output: String) = output.lines().any { it.trim() == "HC_DONE" }
