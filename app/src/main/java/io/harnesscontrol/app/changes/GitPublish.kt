package io.harnesscontrol.app.changes

import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq

/**
 * Push of the branch and pull request: the only place in the app that sends anything to a remote. [Git.kt] stays what its comment says (nothing in there can push);
 * everything that leaves the machine is built here and is run only after the user confirmed a dialog that shows branch, target and commits (ui/GitPublishUi.kt) - never by itself.
 * Every word goes through [shq]; remote and branch must be able to stand as plain words ([safeRef]). Hooks of the repository (`pre-push`) are off unless the user asks for them,
 * git never asks for a password on a terminal that is not there, and a push is only that one branch, never forced.
 */

/** Where programs of the user usually live; an SSH command does not read the profile files that would add these (same list as the start of a session). */
private const val PATH_PREFIX = "PATH=\"\$HOME/.local/bin:\$HOME/.npm-global/bin:\$HOME/.cargo/bin:\$HOME/bin:/usr/local/bin:\$PATH\"; export PATH; "

/** The file channel answers within 30 s; the program is ended a little before so that nothing is left running on the server. */
private const val LIMIT = "T=; command -v timeout >/dev/null 2>&1 && T='timeout 25'; "

enum class GhState { OK, MISSING, NOT_LOGGED_IN }

data class Commit(val hash: String, val subject: String)

/** [toPush]: commits the remote does not have under this branch yet (all since the target if the branch is new there). [forPr]: commits since the target. [gh]: null if it was not asked for. */
data class PublishInfo(val branch: String, val remote: String, val remoteUrl: String, val base: String?, val toPush: List<Commit>, val forPr: List<Commit>, val gh: GhState?)

private const val SHOWN = 30

/** What a push or a pull request would do, read from the repository (no network; with [checkGh] also whether `gh` is there and logged in). */
fun publishInfoCommand(root: String, checkGh: Boolean): String = inSh(
    PATH_PREFIX + LIMIT +
        "cd ${shq(root)} 2>/dev/null || exit 0; " +
        "export GIT_OPTIONAL_LOCKS=0; " +
        "b=\$(git symbolic-ref --short -q HEAD) || { echo HC_DETACHED; exit 0; }; " +
        "r=\$(git config --get \"branch.\$b.remote\"); { [ -n \"\$r\" ] && [ \"\$r\" != . ]; } || r=\$(git remote | head -n 1); " +
        "[ -n \"\$r\" ] || { echo HC_NOREMOTE; exit 0; }; " +
        "echo \"HC_BRANCH \$b\"; echo \"HC_REMOTE \$r\"; echo \"HC_URL \$(git remote get-url \"\$r\" 2>/dev/null)\"; " +
        "base=\$(git symbolic-ref --short -q \"refs/remotes/\$r/HEAD\" 2>/dev/null); base=\${base#\"\$r\"/}; " +
        "if [ -z \"\$base\" ]; then for c in main master; do git show-ref --verify --quiet \"refs/remotes/\$r/\$c\" && { base=\$c; break; }; done; fi; " +
        "echo \"HC_BASE \$base\"; " +
        "if [ -n \"\$base\" ] && git show-ref --verify --quiet \"refs/remotes/\$r/\$base\"; then pr=\"refs/remotes/\$r/\$base..HEAD\"; else pr=HEAD; fi; " +
        "if git show-ref --verify --quiet \"refs/remotes/\$r/\$b\"; then pu=\"refs/remotes/\$r/\$b..HEAD\"; else pu=\$pr; fi; " +
        "git --no-pager log -n $SHOWN --format='HC_P %h%x09%s' \"\$pu\" -- 2>/dev/null; " +
        "git --no-pager log -n $SHOWN --format='HC_C %h%x09%s' \"\$pr\" -- 2>/dev/null; " +
        (if (checkGh) "if command -v gh >/dev/null 2>&1; then if \$T gh auth status >/dev/null 2>&1; then echo HC_GH_OK; else echo HC_GH_NOLOGIN; fi; else echo HC_GH_MISSING; fi; " else "") +
        "true",
)

/** Null if there is nothing to publish from: no repository, a detached head, no remote. */
fun parsePublishInfo(output: String): PublishInfo? {
    val lines = output.lines()
    fun field(k: String) = lines.firstOrNull { it.startsWith("$k ") }?.removePrefix("$k ")
    fun commits(k: String) = lines.filter { it.startsWith("$k ") }.mapNotNull { l -> l.removePrefix("$k ").split('\t', limit = 2).takeIf { it.size == 2 }?.let { Commit(it[0], it[1]) } }
    val branch = field("HC_BRANCH")?.takeIf { it.isNotEmpty() } ?: return null
    val remote = field("HC_REMOTE")?.takeIf { it.isNotEmpty() } ?: return null
    val gh = when {
        "HC_GH_OK" in lines -> GhState.OK; "HC_GH_NOLOGIN" in lines -> GhState.NOT_LOGGED_IN; "HC_GH_MISSING" in lines -> GhState.MISSING; else -> null
    }
    return PublishInfo(branch, remote, field("HC_URL").orEmpty(), field("HC_BASE")?.takeIf { it.isNotEmpty() }, commits("HC_P"), commits("HC_C"), gh)
}

/** A remote or branch name that can stand as one plain word: not empty, no blank or control character, not the start of an option. */
private fun safeRef(s: String) = s.isNotEmpty() && !s.startsWith("-") && s.none { it.isWhitespace() || it.isISOControl() }

/** Pushes the branch [branch] (that one, as it is, no force) to [remote] and makes it the upstream. [hooks]: let the repository's own hooks run. Ends with HC_PUSHED or HC_PUSH_FAILED. */
fun pushCommand(root: String, remote: String, branch: String, hooks: Boolean = false): String {
    require(safeRef(remote) && safeRef(branch)) { "bad remote or branch" }
    val h = if (hooks) "" else "-c core.hooksPath=/dev/null "
    return inSh(
        PATH_PREFIX + LIMIT + "cd ${shq(root)} && GIT_TERMINAL_PROMPT=0 \$T git ${h}push --set-upstream -- ${shq(remote)} ${shq("refs/heads/$branch:refs/heads/$branch")} 2>&1 && echo HC_PUSHED || echo HC_PUSH_FAILED",
    )
}

fun pushed(output: String) = output.lines().any { it.trim() == "HC_PUSHED" }

/** The title the user typed: trimmed, one line, not empty. Null if it cannot be one. */
fun prTitleOk(title: String): String? = title.trim().takeIf { it.isNotEmpty() && it.none { c -> c.isISOControl() } }

/** The text of the pull request: the commits as a list. */
fun prBody(commits: List<Commit>): String = commits.reversed().joinToString("\n") { "- ${it.subject}" }

/** Opens the pull request of [head] against [base] (the repository's own default if null) with `gh`, which takes every word as a plain argument. Ends with HC_PR_DONE or HC_PR_FAILED. */
fun prCommand(root: String, base: String?, head: String, title: String, body: String, hooks: Boolean = false): String {
    require(safeRef(head) && (base == null || safeRef(base))) { "bad branch" }
    require(prTitleOk(title) != null) { "bad title" }
    val b = if (base != null) "--base ${shq(base)} " else ""
    return inSh(PATH_PREFIX + LIMIT + "cd ${shq(root)} && GH_PROMPT_DISABLED=1 GH_NO_UPDATE_NOTIFIER=1 \$T gh pr create $b--head ${shq(head)} --title ${shq(title.trim())} --body ${shq(body)} 2>&1 && echo HC_PR_DONE || echo HC_PR_FAILED")
}

/** The address of the new pull request: the last line that is one. */
fun prUrl(output: String): String? = output.lines().map { it.trim() }.lastOrNull { Regex("https?://\\S+").matches(it) }
