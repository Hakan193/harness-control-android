package io.harnesscontrol.app.changes

import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq
import io.harnesscontrol.app.sessions.validSessionName

/**
 * Own working copy per session (`git worktree`): the session runs in `<repository>.worktrees/<name>` on its own branch `hc/<name>`, cut from the commit the repository is on,
 * so the files the user has open in the original folder stay as they are. Made only when the user switched it on in the start dialog. Nothing is deleted here.
 * Every folder and name goes through [shq]; the name is a session name (letters, digits, - and _), so it is also a safe branch name.
 */

/** The id of the switch in the start dialog. It lives in [io.harnesscontrol.app.sessions.StartOptions] only until the session starts; it is never a parameter of an agent and never remembered. */
const val WORKTREE_OPT = "worktree"

enum class WorktreeFailure { NO_FOLDER, NO_REPO, EXISTS, BRANCH_TAKEN, FAILED }

sealed class WorktreeResult {
    /** [folder] is where the session starts: the same sub-folder of the working copy as the one asked for, if it exists there. */
    data class Created(val folder: String) : WorktreeResult()
    data class Failed(val why: WorktreeFailure, val text: String = "") : WorktreeResult()
}

fun worktreeBranch(name: String) = "hc/$name"

/** Makes the working copy for the session [name] of the repository that [folder] is in. Hooks of the repository are off (`post-checkout` is a program of the repository, not ours to run). */
fun worktreeAddCommand(folder: String, name: String): String {
    require(validSessionName(name)) { "bad session name" }
    return inSh(
        "cd ${shq(folder)} 2>/dev/null || { echo HC_WT_NODIR; exit 0; }; " +
            "root=\$(git rev-parse --show-toplevel 2>/dev/null) && [ -n \"\$root\" ] || { echo HC_WT_NOREPO; exit 0; }; " +
            "pre=\$(git rev-parse --show-prefix 2>/dev/null); " +
            "wt=\"\$root.worktrees/\"${shq(name)}; " +
            "[ -e \"\$wt\" ] && { echo HC_WT_EXISTS; exit 0; }; " +
            "git show-ref --verify --quiet ${shq("refs/heads/" + worktreeBranch(name))} && { echo HC_WT_BRANCH; exit 0; }; " +
            "out=\$(git -c core.hooksPath=/dev/null worktree add -b ${shq(worktreeBranch(name))} \"\$wt\" HEAD 2>&1) || { printf '%s\\n' \"\$out\"; echo HC_WT_FAILED; exit 0; }; " +
            "d=\"\$wt/\$pre\"; [ -d \"\$d\" ] || d=\"\$wt\"; printf 'HC_WT_PATH %s\\n' \"\$d\"",
    )
}

fun parseWorktree(output: String): WorktreeResult {
    output.lineSequence().firstOrNull { it.startsWith("HC_WT_PATH /") }?.let { return WorktreeResult.Created(it.removePrefix("HC_WT_PATH ").trimEnd('/')) }
    val why = when {
        "HC_WT_NODIR" in output -> WorktreeFailure.NO_FOLDER
        "HC_WT_NOREPO" in output -> WorktreeFailure.NO_REPO
        "HC_WT_EXISTS" in output -> WorktreeFailure.EXISTS
        "HC_WT_BRANCH" in output -> WorktreeFailure.BRANCH_TAKEN
        else -> WorktreeFailure.FAILED
    }
    return WorktreeResult.Failed(why, gitMessage(output))
}

/** [run] runs one command on the server (null: it cannot be asked). */
suspend fun createWorktree(run: suspend (String) -> String?, folder: String, name: String): WorktreeResult =
    parseWorktree(run(worktreeAddCommand(folder, name)) ?: return WorktreeResult.Failed(WorktreeFailure.FAILED))
