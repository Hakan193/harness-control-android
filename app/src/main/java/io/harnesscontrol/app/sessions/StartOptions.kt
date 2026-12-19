package io.harnesscontrol.app.sessions

/** A free field of a profile ("+" in the start dialog): one piece of text with its own on/off switch. It is split into words like a shell would for quotes, nothing else ([splitArgs]). */
data class ExtraField(val id: String, val text: String, val on: Boolean = true)

/**
 * What the start dialog collects. [values]: option id -> "1" (toggle on) or the word of a value option; an id that is missing is off. [extras] are free fields in their order.
 * [pre]: the one place where real shell text is allowed (a "pre-command" such as `source ~/.env`), run before the agent and only if [preOn]. [command]: the command of a generic profile.
 */
data class StartOptions(
    val values: Map<String, String> = emptyMap(),
    val extras: List<ExtraField> = emptyList(),
    val pre: String = "",
    val preOn: Boolean = false,
    val command: String = "",
) {
    fun on(id: String) = values[id] == "1"
    fun value(id: String) = values[id]?.trim()?.takeIf { it.isNotEmpty() }
    fun with(id: String, v: String?) = copy(values = if (v.isNullOrBlank()) values - id else values + (id to v))
    fun toggled(id: String, on: Boolean) = with(id, if (on) "1" else null)
    val preCommand get() = pre.trim().takeIf { preOn && it.isNotEmpty() }
}

const val MAX_EXTRAS = 64
const val MAX_EXTRA_CHARS = 4096
private val SHELL_WORDS = setOf(";", "&&", "||", "|", ">", "<", "&")

/**
 * The words of one free field, or null if the field is refused: too long, a line break or another control character in it (a field is one line), an open quote, or a word that is nothing but a shell
 * operator (`;`, `&&`, `|`, `>` ... is never a parameter of an agent). Safety does not rest on this check but on the quoting of every word ([commandLine]).
 */
fun extraWords(text: String): List<String>? {
    if (text.length > MAX_EXTRA_CHARS || text.any { it.isISOControl() }) return null
    val w = splitArgs(text) ?: return null
    return if (w.any { it in SHELL_WORDS }) null else w
}

/** The ready command of an agent: [env] for `env K=V`, [words] the program and its parameters (each one word), [pre] shell text from the pre-command field. Null from [agentWords]: a quote in a field is open. */
class AgentWords(val env: Map<String, String>, val words: List<String>, val pre: String?)

/**
 * The program, then what only works right behind it (`resume --last`), then the switches that are on, then the model and effort, then the free fields. Every user text becomes
 * exactly one word (or the words of its own field); `;`, `&&` and `$(…)` stay plain text, because the words are quoted one by one later ([commandLine]).
 */
fun agentWords(h: HarnessProfile, program: String?, o: StartOptions, withChannel: Boolean = true): AgentWords? {
    val env = LinkedHashMap<String, String>()
    val lead = ArrayList<String>(); val rest = ArrayList<String>()
    for (opt in h.options) {
        val target = if (opt.lead) lead else rest
        when (opt.type) {
            OptType.TOGGLE -> if (o.on(opt.id)) { target += opt.args; env += opt.env }
            OptType.VALUE -> o.value(opt.id)?.let { v -> target += opt.args.map { it.replace("%s", v) } }
        }
    }
    val extras = ArrayList<String>()
    if (o.extras.size > MAX_EXTRAS) return null
    for (f in o.extras) if (f.on && f.text.isNotBlank()) extras += extraWords(f.text) ?: return null
    // `defaultMode` in the user's ~/.claude/settings.json beats the dialog, so with bypass off Claude is told the mode itself (unless a mode was chosen: the field "perm" or a free field)
    if (h.id == "claude" && !o.on("bypass") && o.value("perm") == null && extras.none { it == "--permission-mode" || it.startsWith("--permission-mode=") || it.startsWith("--dangerously-skip-permissions") }) rest += listOf("--permission-mode", "default")
    val base = if (h.generic) splitArgs(o.command) ?: return null else listOf(program ?: h.binary)
    if (base.isEmpty()) return null
    val tail = if (h.generic || !withChannel) extras else withChannelFlag(h, extras)
    return AgentWords(env, listOf(base.first()) + (if (h.generic) emptyList() else h.base) + lead + base.drop(1) + rest + tail, o.preCommand)
}
