package io.harnesscontrol.app.subagents

import io.harnesscontrol.app.sessions.usageReadCommand

enum class Problem { NO_DATA, UNREADABLE }

/** What one round of asking the server brought: [list] of the subagents, [detail] of the open one, or the [problem] why not. [dir] is kept for the next round. */
data class AgentsSnapshot(val dir: String?, val list: List<AgentInfo>?, val detail: AgentDetail?, val problem: Problem?)

private fun problem(dir: String?, p: Problem) = AgentsSnapshot(dir, null, null, p)

/**
 * One round: the folder (from the usage file of the session, unless [dir] is known), the list, and the transcript of [open] if one is open. [run] runs a command on the server and returns its
 * output, or null if that is not possible. NO_DATA: the session does not say where its transcript lies (no status line); UNREADABLE: the server did not answer.
 */
suspend fun pollSubagents(run: suspend (String) -> String?, session: String, dir: String?, open: String?, reported: Int?, nowMs: Long): AgentsSnapshot {
    var d = dir
    if (d == null) {
        val cmd = usageReadCommand(session) ?: return problem(null, Problem.NO_DATA)
        val out = run(cmd) ?: return problem(null, Problem.UNREADABLE)
        d = transcriptPathOf(out)?.let(::subagentsDir) ?: return problem(null, Problem.NO_DATA)
    }
    val list = listCommand(d)?.let { run(it) }?.let { parseList(it, nowMs, reported) } ?: return problem(d, Problem.UNREADABLE)
    val detail = open?.let { detailCommand(d, it) }?.let { run(it) }?.let(::parseDetail)
    return AgentsSnapshot(d, list, detail, null)
}
