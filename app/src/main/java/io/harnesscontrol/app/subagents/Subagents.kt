package io.harnesscontrol.app.subagents

import io.harnesscontrol.app.chat.SecretGuard
import io.harnesscontrol.app.sessions.inSh
import io.harnesscontrol.app.sessions.shq
import org.json.JSONObject
import java.time.Instant

enum class AgentState { RUNNING, DONE, ABORTED }

/** One subagent of a session as the list shows it. [startMs]: first entry of its transcript; [lastMs]: last write to it (for a finished or aborted one that is its end). */
data class AgentInfo(val id: String, val type: String, val description: String, val model: String?, val state: AgentState, val startMs: Long?, val lastMs: Long?)

/** One tool call of a subagent: [text] is already masked and clipped. */
data class AgentStep(val timeMs: Long?, val tool: String, val text: String)

/** What the detail view shows: the last [steps] and, if the subagent ended with an answer, that [report] (masked). */
data class AgentDetail(val model: String?, val steps: List<AgentStep>, val report: String?)

private const val TAIL_BYTES = 65536
private const val LIST_MAX = 30
private const val STEPS_MAX = 40
private const val STEP_CLIP = 200
private const val REPORT_CLIP = 20000
private const val SILENT_MS = 600_000L        // an unfinished subagent that wrote nothing for 10 minutes is taken as aborted (a crash writes no end)
private const val SILENT_MS_NONE_RUNNING = 30_000L // ... after 30 seconds if the channel says that none is running

private val MAIN_TRANSCRIPT = Regex("/(?:[A-Za-z0-9_.-]+/)*projects/[A-Za-z0-9_.-]+/[A-Za-z0-9_-]+\\.jsonl")
private val AGENT_ID = Regex("[A-Za-z0-9_-]{1,64}")
private val STEP_KEYS = listOf("file_path", "command", "pattern", "url", "query", "path", "skill", "description", "prompt")

/** `transcript_path` of the main transcript from the usage file of the session (the status line passes it on); null if it is not there. */
fun transcriptPathOf(usageJson: String): String? = try {
    JSONObject(usageJson.trim()).optString("transcript_path", "").takeIf { it.isNotEmpty() }
} catch (_: Exception) {
    null
}

/** The folder of the subagent transcripts: `<main transcript without .jsonl>/subagents`. Null unless the path has the form `<..>/projects/<project>/<session>.jsonl` (no `..`, no odd characters). */
fun subagentsDir(transcriptPath: String): String? =
    if (MAIN_TRANSCRIPT.matches(transcriptPath) && ".." !in transcriptPath && "/./" !in transcriptPath) transcriptPath.removeSuffix(".jsonl") + "/subagents" else null

private fun dirOk(dir: String) = dir.endsWith("/subagents") && subagentsDir(dir.removeSuffix("/subagents") + ".jsonl") == dir

/**
 * One line `@@<TAB>id<TAB>modified (Unix s)<TAB>first timestamp<TAB>interrupted (0/1)` and under it the meta file (at most 2 KiB) for the 30 newest subagents; of a transcript it reads
 * the first 64 KiB (only for the first timestamp) and the last 4 KiB (only to see whether it ended with the interrupt note), nothing of it is sent.
 */
fun listCommand(dir: String): String? = if (!dirOk(dir)) null else inSh(
    "d=" + shq(dir) + "; ls -t \"\$d\" 2>/dev/null | grep '^agent-[A-Za-z0-9_-]*\\.jsonl\$' | head -$LIST_MAX | while read -r n; do f=\"\$d/\$n\"; id=\${n#agent-}; id=\${id%.jsonl}; " +
        "printf '@@\\t%s\\t%s\\t%s\\t%s\\n' \"\$id\" \"\$(stat -c %Y \"\$f\")\" \"\$(head -c $TAIL_BYTES \"\$f\" | grep -o '\"timestamp\":\"[^\"]*\"' | head -1 | cut -d'\"' -f4)\" " +
        "\"\$(tail -c 4096 \"\$f\" | tail -n 1 | grep -c '\"text\":\"\\[Request interrupted')\"; head -c 2048 \"\${f%.jsonl}.meta.json\" 2>/dev/null | tr '\\n\\r' '  '; echo; done; true",
)

/** The last 64 KiB of the transcript of one subagent; null for a folder or id that does not have the expected form. */
fun detailCommand(dir: String, id: String): String? =
    if (dirOk(dir) && AGENT_ID.matches(id)) inSh("tail -c $TAIL_BYTES " + shq("$dir/agent-$id.jsonl") + " 2>/dev/null; true") else null

/** Finished (meta file) beats everything; an interrupt note at the end means aborted; no write for [SILENT_MS] (or [SILENT_MS_NONE_RUNNING] if the channel [reported] 0 running) also. */
fun agentState(finished: Boolean?, interrupted: Boolean, lastMs: Long?, nowMs: Long, reported: Int?): AgentState = when {
    finished == true -> AgentState.DONE
    interrupted -> AgentState.ABORTED
    lastMs != null && nowMs - lastMs > (if (reported == 0) SILENT_MS_NONE_RUNNING else SILENT_MS) -> AgentState.ABORTED
    else -> AgentState.RUNNING
}

private fun parseTime(s: String?): Long? = try { s?.takeIf { it.isNotEmpty() }?.let { Instant.parse(it).toEpochMilli() } } catch (_: Exception) { null }

private fun metaOf(line: String?): JSONObject = try { JSONObject(line ?: "") } catch (_: Exception) { JSONObject() }

private fun parseRecord(head: List<String>, metaLine: String?, nowMs: Long, reported: Int?): AgentInfo? {
    val id = head.getOrNull(1)?.takeIf { AGENT_ID.matches(it) } ?: return null
    val m = metaOf(metaLine)
    val last = head.getOrNull(2)?.toLongOrNull()?.times(1000)
    val state = agentState(if (m.has("finished")) m.optBoolean("finished") else null, (head.getOrNull(4)?.trim()?.toIntOrNull() ?: 0) > 0, last, nowMs, reported)
    return AgentInfo(id, clip(maskSecrets(m.optString("agentType", "")), 60), clip(maskSecrets(m.optString("description", "")), 120), m.optString("model", "").takeIf { it.isNotEmpty() }, state, parseTime(head.getOrNull(3)), last)
}

/** The output of [listCommand] as a list: those that run first, then the newest. A line that does not fit is skipped. */
fun parseList(out: String, nowMs: Long, reported: Int?): List<AgentInfo> {
    val lines = out.lines()
    val list = lines.indices.filter { lines[it].startsWith("@@\t") }.mapNotNull { i ->
        parseRecord(lines[i].split('\t'), lines.getOrNull(i + 1)?.takeIf { !it.startsWith("@@\t") }, nowMs, reported)
    }
    return list.sortedWith(compareBy<AgentInfo> { it.state != AgentState.RUNNING }.thenByDescending { it.lastMs ?: Long.MIN_VALUE })
}

/** [text] with every secret the guard of the chat finds replaced by `***`. */
fun maskSecrets(text: String): String {
    var t = text
    for (f in SecretGuard.find(text).sortedByDescending { it.start }) t = t.substring(0, f.start) + "***" + t.substring(f.end)
    return t
}

/** At most [max] characters; a longer text ends with `…`. */
fun clip(text: String, max: Int): String = if (text.length <= max) text else text.take(max - 1) + "…"

/** "Read /a.kt", "Bash ls -la": the first of the usual arguments of the call, in one line, masked first and clipped after (so a cut cannot leave half a secret). */
private fun stepText(input: JSONObject?): String {
    val key = STEP_KEYS.firstOrNull { input?.optString(it, "")?.isNotEmpty() == true } ?: return ""
    return clip(maskSecrets(input!!.optString(key).replace(Regex("\\s+"), " ").trim()), STEP_CLIP)
}

private class Entry(val time: Long?, val model: String?, val tools: List<JSONObject>, val text: String, val thinkingOnly: Boolean, val assistant: Boolean)

private fun entryOf(line: String): Entry? {
    if (!line.startsWith("{")) return null
    val o = try { JSONObject(line) } catch (_: Exception) { return null }
    val type = o.optString("type")
    val msg = o.optJSONObject("message")
    if ((type != "assistant" && type != "user") || msg == null) return null
    val blocks = msg.optJSONArray("content")?.let { a -> (0 until a.length()).mapNotNull { a.optJSONObject(it) } }.orEmpty()
    val kinds = blocks.map { it.optString("type") }
    return Entry(
        parseTime(o.optString("timestamp", "")), msg.optString("model", "").takeIf { it.isNotEmpty() && !it.startsWith("<") },
        blocks.filter { it.optString("type") == "tool_use" }, blocks.filter { it.optString("type") == "text" }.joinToString("\n") { it.optString("text") },
        kinds.isNotEmpty() && kinds.all { it == "thinking" }, type == "assistant",
    )
}

/** The steps (tool calls) and the final answer out of the tail of a transcript. The first line of the tail is usually cut and the last one may still be written: lines that are no JSON are skipped. */
fun parseDetail(out: String): AgentDetail {
    val steps = mutableListOf<AgentStep>()
    var model: String? = null
    var report: String? = null
    for (e in out.lineSequence().mapNotNull(::entryOf)) {
        if (e.model != null) model = e.model
        for (t in e.tools) steps += AgentStep(e.time, t.optString("name"), stepText(t.optJSONObject("input")))
        if (!e.thinkingOnly) report = if (e.assistant && e.tools.isEmpty() && e.text.isNotBlank()) clip(maskSecrets(e.text.trim()), REPORT_CLIP) else null
    }
    return AgentDetail(model, steps.takeLast(STEPS_MAX), report)
}

/** How long it ran: a running one until now, an ended one until its last write; null if the start or end is not known. */
fun durationMs(a: AgentInfo, nowMs: Long): Long? {
    val end = if (a.state == AgentState.RUNNING) nowMs else a.lastMs
    return if (a.startMs == null || end == null) null else maxOf(0L, end - a.startMs)
}

/** "45 s", "3 min 12 s", "1 h 05 min". */
fun formatDuration(ms: Long): String {
    val s = maxOf(0L, ms) / 1000
    return when {
        s < 60 -> "$s s"
        s < 3600 -> "${s / 60} min ${s % 60} s"
        else -> "${s / 3600} h ${(s % 3600 / 60).toString().padStart(2, '0')} min"
    }
}

/** "HH:mm:ss" for a time of today (in [zone]), else "d.M. HH:mm:ss". */
fun clockLabel(ms: Long, nowMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): String {
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    val today = t.toLocalDate() == Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    return java.time.format.DateTimeFormatter.ofPattern(if (today) "HH:mm:ss" else "d.M. HH:mm:ss").format(t)
}
