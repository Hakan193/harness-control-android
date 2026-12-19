package io.harnesscontrol.app.changes

import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq

/**
 * What changed in the folder of a session, and the two things the user may do about it: commit chosen files, discard one file. All commands are built here,
 * every folder, file name and message goes through [shq], and nothing in here can push. Read-only commands take no locks, never page, never color,
 * and switch off the file-system monitor, external diff and text conversion programs that a repository's own configuration could name.
 */
private const val READ = "GIT_OPTIONAL_LOCKS=0 git --no-pager -c core.fsmonitor=false -c core.pager=cat -c color.ui=never -c core.quotepath=off"

enum class ChangeKind { MODIFIED, ADDED, DELETED, RENAMED, UNTRACKED, CONFLICT, OTHER }

/** One line of `git status`: [index] and [work] are the two status letters, [orig] the old path of a rename or copy. */
data class FileChange(val path: String, val index: Char, val work: Char, val orig: String? = null) {
    val kind: ChangeKind get() = when {
        index == '?' -> ChangeKind.UNTRACKED
        index == 'U' || work == 'U' || (index == 'A' && work == 'A') || (index == 'D' && work == 'D') -> ChangeKind.CONFLICT
        index == 'R' || index == 'C' -> ChangeKind.RENAMED
        index == 'A' -> ChangeKind.ADDED
        index == 'D' || work == 'D' -> ChangeKind.DELETED
        index == 'M' || work == 'M' || index == 'T' || work == 'T' -> ChangeKind.MODIFIED
        else -> ChangeKind.OTHER
    }

    /** Every path a commit of this change has to name (a rename touches two). */
    val paths: List<String> get() = listOfNotNull(path, orig)
}

class GitStatus(val branch: String?, val files: List<FileChange>)

/** The top folder of the repository the session's folder is in; the answer is empty if it is none. */
fun repoRootCommand(dir: String): String = inSh("$READ -C ${shq(dir)} rev-parse --show-toplevel 2>/dev/null; true")

fun parseRoot(output: String): String? = output.trim().lines().firstOrNull()?.takeIf { it.startsWith("/") }

fun statusCommand(root: String): String = inSh("$READ -C ${shq(root)} status --porcelain=v1 -z --untracked-files=all -b 2>&1; true")

/** Reads `status --porcelain=v1 -z -b`: NUL-separated, so file names with blanks, quotes or newlines are what they are. */
fun parseStatus(output: String): GitStatus? {
    if (!output.startsWith("## ")) return null
    val parts = output.split('\u0000')
    val branch = parts[0].removePrefix("## ").substringBefore("...").substringBefore(" [").takeIf { it.isNotBlank() }
    val files = mutableListOf<FileChange>()
    var i = 1
    while (i < parts.size) {
        val e = parts[i]
        if (e.length < 4 || e[2] != ' ') { i++; continue }
        val x = e[0]; val y = e[1]; val p = e.substring(3)
        if (x == 'R' || x == 'C') { files += FileChange(p, x, y, parts.getOrNull(i + 1)); i += 2 } else { files += FileChange(p, x, y); i++ }
    }
    return GitStatus(branch, files)
}

/** the files the channel service puts into a working copy; as long as they are new and untracked they are not the user's change. */
fun withoutServiceFiles(files: List<FileChange>): List<FileChange> =
    files.filterNot { it.kind == ChangeKind.UNTRACKED && (it.path == ".claude/settings.json" || it.path == ".mcp.json") }

const val DIFF_LIMIT = 40_000

/** The difference of one file against the last commit, staged and not staged together; for a new file its whole content as a difference. At most [DIFF_LIMIT] bytes. */
fun diffCommand(root: String, c: FileChange): String {
    val f = shq(c.path)
    val body = if (c.kind == ChangeKind.UNTRACKED) "$READ diff --no-index --no-color --no-ext-diff --no-textconv -- /dev/null $f"
    else "$READ diff --no-color --no-ext-diff --no-textconv --cached -- ${c.paths.joinToString(" ") { shq(it) }}; $READ diff --no-color --no-ext-diff --no-textconv -- ${c.paths.joinToString(" ") { shq(it) }}"
    return inSh("cd ${shq(root)} && ( $body ) 2>&1 | head -c ${DIFF_LIMIT + 1}; true")
}

class DiffText(val text: String, val truncated: Boolean)

fun parseDiff(output: String): DiffText = if (output.length > DIFF_LIMIT) DiffText(output.take(DIFF_LIMIT), true) else DiffText(output, false)

enum class LineKind { ADD, REMOVE, HUNK, META, CONTEXT }

/** For simple colouring: what a line of a diff is. */
fun lineKind(l: String): LineKind = when {
    l.startsWith("+++") || l.startsWith("---") || l.startsWith("diff ") || l.startsWith("index ") || l.startsWith("new file") || l.startsWith("deleted file") || l.startsWith("similarity") || l.startsWith("rename ") -> LineKind.META
    l.startsWith("@@") -> LineKind.HUNK
    l.startsWith("+") -> LineKind.ADD
    l.startsWith("-") -> LineKind.REMOVE
    else -> LineKind.CONTEXT
}

/** A message the user typed: trimmed, not empty, no NUL. Null if it cannot be a commit message. */
fun cleanMessage(m: String): String? = m.trim().takeIf { it.isNotEmpty() && '\u0000' !in it }

/** Commits [files] (and only those: other staged changes stay as they are) with [message]. No push. */
fun commitCommand(root: String, files: List<FileChange>, message: String): String {
    val msg = requireNotNull(cleanMessage(message)) { "empty message" }
    require(files.isNotEmpty()) { "nothing to commit" }
    val paths = files.flatMap { it.paths }.distinct().joinToString(" ") { shq(it) }
    // only what is not staged yet has to be added (git refuses to add a path that is already staged as deleted or renamed away)
    val add = files.filter { it.work != ' ' || it.index == '?' }.map { it.path }.distinct()
    val stage = if (add.isEmpty()) "" else "git add -A -- ${add.joinToString(" ") { shq(it) }} && "
    return inSh("cd ${shq(root)} && ${stage}git commit -m ${shq(msg)} -- $paths 2>&1 && echo HC_COMMITTED || echo HC_COMMIT_FAILED")
}

fun committed(output: String) = output.lines().any { it.trim() == "HC_COMMITTED" }

/** What to show when it failed: git's own words without the marker. */
fun gitMessage(output: String) = output.lines().filter { it.isNotBlank() && !it.startsWith("HC_") }.joinToString("\n").take(600)

/** Throws away the changes of one file: back to the last commit; a new, untracked file is deleted. Null where it is not safe to do it for the user (renames, copies, merge conflicts). */
fun discardCommand(root: String, c: FileChange): String? {
    val f = shq(c.path)
    val body = when (c.kind) {
        ChangeKind.UNTRACKED -> "git clean -f -- $f"
        ChangeKind.ADDED -> "git rm -f -- $f"
        ChangeKind.RENAMED, ChangeKind.CONFLICT -> return null
        else -> "( git restore --source=HEAD --staged --worktree -- $f 2>/dev/null || git checkout HEAD -- $f )"
    }
    return inSh("cd ${shq(root)} && $body 2>&1 && echo HC_DONE || echo HC_FAILED")
}

fun discarded(output: String) = output.lines().any { it.trim() == "HC_DONE" }
