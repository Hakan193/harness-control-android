package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem

/** One message of the conversation as the hand-over sees it: [user] wrote it, else the agent did. */
data class HandoverMsg(val user: Boolean, val text: String)

/** The words of the hand-over text, in the language of the app: [omitted] says how many older messages are left out. */
class HandoverLabels(val header: String, val goal: String, val user: String, val agent: String, val omitted: (Int) -> String)

const val HANDOVER_LAST_N = 12
const val HANDOVER_BUDGET = 8000
private const val GOAL_CHARS = 600
private const val MESSAGE_CHARS = 2000

/** Only the words of the conversation: text entries of either side (a file without text is shown as `[name]`); notes and cards are not part of what another agent needs. */
fun handoverMessages(items: List<Item>): List<HandoverMsg> = items.filterIsInstance<TextItem>().mapNotNull { t ->
    val text = t.text.trim().ifEmpty { t.attachment?.let { "[${it.name}]" }.orEmpty() }
    if (text.isEmpty()) null else HandoverMsg(t.sender == Sender.USER, text)
}

/** [s] cut to at most [max] characters, ending in `…` if something was cut; never inside a surrogate pair. */
fun clipText(s: String, max: Int): String {
    if (s.length <= max) return s
    if (max <= 0) return ""
    var end = max - 1
    if (end > 0 && Character.isHighSurrogate(s[end - 1])) end--
    return s.substring(0, end) + "…"
}

/**
 * The text that goes to the other agent as its first message: the [HandoverLabels.header], the goal (the first request of the user, if it is not among the kept messages; at most a quarter of the
 * budget), a note how many older messages are left out, then the last [lastN] messages, oldest first. Every message is cut to 2000 characters; the whole text never exceeds [budget] characters:
 * the newest messages are kept first, older ones drop out, and a newest message that alone is too long is cut, not dropped.
 */
fun buildHandover(msgs: List<HandoverMsg>, l: HandoverLabels, lastN: Int = HANDOVER_LAST_N, budget: Int = HANDOVER_BUDGET): String {
    val all = msgs.filter { it.text.isNotBlank() }
    val tail = all.takeLast(lastN.coerceAtLeast(1))
    val goal = all.firstOrNull { it.user }?.takeIf { g -> tail.none { it === g } }?.let { l.goal + " " + clipText(it.text.trim(), minOf(GOAL_CHARS, budget / 4)) }
    val head = clipText(listOfNotNull(l.header, goal).joinToString("\n\n"), budget)
    val lines = tail.map { (if (it.user) l.user else l.agent) + " " + clipText(it.text.trim(), MESSAGE_CHARS) }
    fun cost(j: Int) = (if (all.size > j) l.omitted(all.size - j).length + 2 else 0) + lines.takeLast(j).sumOf { it.length + 2 } // the messages and, if some are left out, the note about it
    var j = lines.size
    while (j > 0 && head.length + cost(j) > budget) j--
    val keep = if (j > 0) lines.takeLast(j) else {
        // not even the newest message fits whole: it is cut, not dropped
        val room = budget - head.length - (if (all.size > 1) l.omitted(all.size - 1).length + 2 else 0) - 2
        if (lines.isEmpty() || room <= 1) emptyList() else listOf(clipText(lines.last(), room))
    }
    val note = if (all.size > keep.size) l.omitted(all.size - keep.size) else null
    return clipText((listOf(head) + listOfNotNull(note) + keep).joinToString("\n\n"), budget)
}
