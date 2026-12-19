package io.harnesscontrol.app.sessions

import org.json.JSONObject

/**
 * Earlier conversations of a folder, to pick one instead of only `--continue`. [entries] counts the user and assistant lines of the transcript (an approximate length,
 * tool results included); [first] is the first real message of the user, or null if none could be read. The transcript format is no stable contract of the agents:
 * whatever cannot be read leaves a field empty, and the entry is still listed by id and time.
 */
data class ResumeEntry(val id: String, val modified: Long, val bytes: Long, val entries: Int, val first: String?)

const val RESUME_LIMIT = 15

/** Agents whose earlier conversations the app can list and resume by id: Claude (`--resume <id>`) and Codex (`resume <id>`). */
fun supportsResume(h: HarnessProfile): Boolean = h.id == "claude" || h.id == "codex"

private val RESUME_ID = Regex("[A-Za-z0-9][A-Za-z0-9._-]{7,79}")

/** An id that may go to the command line: letters, digits, `.`, `_`, `-`; 8 to 80 characters, no leading dash (it must never read as a switch). */
fun validResumeId(id: String) = RESUME_ID.matches(id)

/** The name of Claude Code's transcript folder for a working folder: every character that is not a letter or digit becomes `-` (`/home/a_b` -> `-home-a-b`). */
fun claudeProjectDirName(folder: String): String = folder.map { if (it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9') it else '-' }.joinToString("")

/** What a line of the list output starts with: `S` a session (`S<TAB>id<TAB>mtime<TAB>bytes<TAB>entries`), `U` a line of the transcript with a user message. */
private fun userLines(grep: String) = "$grep | awk 'length(\$0)<=20000 {print \"U\\t\" \$0}' | head -n 6"

/**
 * Lists up to [limit] conversations of [dir], newest first, read only: for Claude the transcripts `~/.claude/projects/<folder name>/<id>.jsonl` (not the `agent-*` files of helper agents),
 * for Codex `~/.codex/sessions/YYYY/MM/DD/rollout-*.jsonl` whose first line names the folder. Null for an agent without a list; a slash at the end of [dir] does not matter. The folder only ever appears as one quoted word.
 */
fun listResumeCommand(h: HarnessProfile, dir: String, limit: Int = RESUME_LIMIT): String? = dir.trimEnd('/').ifEmpty { "/" }.let { folder -> when (h.id) {
    "claude" -> inSh(
        "d=\"\$HOME/.claude/projects/\"${shq(claudeProjectDirName(folder))}; [ -d \"\$d\" ] || exit 0; " +
            "ls -t \"\$d\"/*.jsonl 2>/dev/null | grep -v '/agent-' | head -n $limit | while IFS= read -r f; do " +
            "id=\$(basename \"\$f\" .jsonl); m=\$(stat -c %Y \"\$f\" 2>/dev/null || stat -f %m \"\$f\" 2>/dev/null); b=\$(wc -c < \"\$f\" | tr -d ' '); " +
            "n=\$(grep -E '\"type\": ?\"(user|assistant)\"' \"\$f\" | grep -vcE '\"isMeta\": ?true'); " +
            "printf 'S\\t%s\\t%s\\t%s\\t%s\\n' \"\$id\" \"\$m\" \"\$b\" \"\$n\"; " +
            userLines("grep -m 8 -E '\"type\": ?\"user\"' \"\$f\"") + "; done; true",
    )
    "codex" -> inSh(
        "d=\"\$HOME/.codex/sessions\"; [ -d \"\$d\" ] || exit 0; c=0; " +
            "find \"\$d\" -type f -name 'rollout-*.jsonl' 2>/dev/null | sort -r | head -n 400 | while IFS= read -r f; do " +
            "head -n 1 \"\$f\" | grep -qF -- ${shq("\"cwd\":\"" + jsonEscape(folder) + "\"")} || continue; c=\$((c+1)); [ \$c -gt $limit ] && break; " +
            "b=\$(basename \"\$f\" .jsonl); id=\$(printf '%s' \"\$b\" | tail -c 36); m=\$(stat -c %Y \"\$f\" 2>/dev/null || stat -f %m \"\$f\" 2>/dev/null); s=\$(wc -c < \"\$f\" | tr -d ' '); " +
            "n=\$(grep -cE '\"type\": ?\"(user_message|agent_message)\"' \"\$f\"); printf 'S\\t%s\\t%s\\t%s\\t%s\\n' \"\$id\" \"\$m\" \"\$s\" \"\$n\"; " +
            "u=\$(grep -m 6 -E '\"type\": ?\"user_message\"' \"\$f\" | awk 'length(\$0)<=20000 {print \"U\\t\" \$0}'); " +
            "[ -n \"\$u\" ] || u=\$(grep -m 6 -E '\"role\": ?\"user\"' \"\$f\" | awk 'length(\$0)<=20000 {print \"U\\t\" \$0}'); [ -n \"\$u\" ] && printf '%s\\n' \"\$u\"; done; true",
    )
    else -> null
} }

private fun jsonEscape(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")

/** Texts that are the harness talking, not the user: slash command echoes, hints, the context a tool puts in front of the first prompt. */
private val NOT_A_PROMPT = listOf("<command-name>", "<command-message>", "<local-command", "<system-reminder", "<environment_context", "<user_instructions", "<INSTRUCTIONS>", "# AGENTS.md", "Caveat:", "[Request interrupted")

/** The text of the user in one transcript line (either agent's shape), or null if the line holds none (tool result, meta line, not JSON). */
private fun promptOf(line: String): String? = runCatching {
    val j = JSONObject(line)
    val viaChannel = j.optJSONObject("origin")?.optString("kind") == "channel" // a text from the app: Claude Code files it as a meta line, inside <channel ...>
    if (j.optBoolean("isMeta") && !viaChannel) return null
    val msg = j.optJSONObject("message"); val pay = j.optJSONObject("payload")
    val content: Any? = when {
        msg != null -> msg.opt("content")
        pay != null && pay.has("message") -> pay.opt("message")
        pay != null -> pay.opt("content")
        else -> null
    }
    val text = when (content) {
        is String -> content
        is org.json.JSONArray -> (0 until content.length()).mapNotNull { content.optJSONObject(it)?.takeIf { p -> p.optString("type") in setOf("text", "input_text") }?.optString("text") }.joinToString(" ")
        else -> ""
    }
    text.trim().let { t -> CHANNEL_TEXT.matchEntire(t)?.groupValues?.get(1) ?: t }.takeIf { t -> t.isNotEmpty() && t != "(file)" && NOT_A_PROMPT.none { t.startsWith(it) } }
}.getOrNull()

/** `<channel source="harness-control" ...>` + the text + `</channel>`: how a message of the app reaches Claude Code (the list found no text in it). */
private val CHANNEL_TEXT = Regex("^<channel\\s[^>]*>\\s*([\\s\\S]*?)\\s*</channel>$")

/** One line of text: white space (also line breaks) as one blank, cut to [max] characters with `…` (never inside a surrogate pair). */
fun shortFirst(text: String, max: Int = 90): String = clipText(text.trim().replace(Regex("\\s+"), " "), max)

/** The output of [listResumeCommand] as entries, newest first. Lines it does not understand are skipped; a bad number reads as 0; a bad id drops the entry. */
fun parseResumeList(h: HarnessProfile, output: String): List<ResumeEntry> {
    class Acc(val id: String, val m: Long, val b: Long, val n: Int) { var first: String? = null }
    val out = ArrayList<Acc>()
    for (line in output.lineSequence()) {
        val p = line.split('\t', limit = 6)
        when {
            p[0] == "S" && p.size >= 5 -> out += Acc(p[1].takeIf { validResumeId(it) } ?: "", p[2].trim().toLongOrNull() ?: 0, p[3].trim().toLongOrNull() ?: 0, p[4].trim().toIntOrNull() ?: 0)
            p[0] == "U" && p.size >= 2 && out.isNotEmpty() && out.last().first == null -> out.last().first = promptOf(line.substring(2))?.let { shortFirst(it) }
        }
    }
    return out.filter { it.id.isNotEmpty() }.map { ResumeEntry(it.id, it.m, it.b, it.n, it.first) }.sortedByDescending { it.modified }
}

/** The choice of one conversation in the start options (a value `resume`, which [resumeProfile] turns into the agent's own switch). Replaces Continue; an id that may not go on a command line changes nothing. */
fun withResume(o: StartOptions, id: String): StartOptions = if (validResumeId(id)) o.toggled("continue", false).with("resume", id) else o

/**
 * The profile to start with: if the options name a conversation, `--resume <id>` (Claude) or `resume <id>` right behind the program (Codex) takes the place of Continue, so the two never meet
 * (`codex resume --last resume <id>` would not start). Unchanged for any other agent, no choice, or an id that is not valid.
 */
fun resumeProfile(h: HarnessProfile, o: StartOptions): HarnessProfile {
    o.value("resume")?.takeIf { validResumeId(it) } ?: return h
    val opt = when (h.id) {
        "claude" -> ProfileOption("resume", OptType.VALUE, listOf("--resume", "%s"))
        "codex" -> ProfileOption("resume", OptType.VALUE, listOf("resume", "%s"), lead = true)
        else -> return h
    }
    return h.copy(options = h.options.filter { it.id != "continue" && it.id != "resume" } + opt)
}

/** The earlier conversations of [folder] on the server; empty if the agent has no list or the server cannot be asked. */
suspend fun listResumable(svc: SessionService, h: HarnessProfile, folder: String): List<ResumeEntry> =
    listResumeCommand(h, folder)?.let { cmd -> svc.run(cmd)?.let { parseResumeList(h, it) } }.orEmpty()
