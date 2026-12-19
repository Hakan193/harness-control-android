package io.harnesscontrol.app.chat

const val NOTIFY_LINE_MAX = 200
const val NOTIFY_LINES_MAX = 5

/** The words of a notification, in the language of the app (the Android side fills them from the resources; the tests give their own). */
class NotifyWords(val reply: String, val choice: String, val done: String, val messagesFrom: (Int, String) -> String, val chatsSummary: (Int, Int) -> String)

class NotifyLine(val text: String, val whenMs: Long)

/** What one chat notification says. [lines] empty = no text (switch off, or nothing to show); [publicText] is for the lock screen and never holds any of the text. */
class NotifyModel(val title: String, val lines: List<NotifyLine>, val headline: String, val subText: String, val count: Int, val publicText: String)

private const val MASK = "\u2022\u2022\u2022"
private val BLANKS = Regex("\\s+")

/** One line of a notification: whitespace flattened, a secret the guard recognises replaced by dots (the text is looked at whole, then the cut part again: a cut can leave the start of a key), cut at [NOTIFY_LINE_MAX]. */
fun notifySafeText(raw: String): String {
    val masked = mask(raw.replace(BLANKS, " ").trim())
    return if (masked.length > NOTIFY_LINE_MAX) mask(masked.take(NOTIFY_LINE_MAX)) + "\u2026" else masked
}

private fun mask(text: String): String {
    val found = SecretGuard.find(text)
    if (found.isEmpty()) return text
    val sb = StringBuilder(); var at = 0
    for (f in found.sortedBy { it.start }) { sb.append(text, at, f.start).append(MASK); at = f.end }
    return sb.append(text, at, text.length).toString()
}

/** What the notification held before plus this message (null: nothing there). */
fun nextCount(previous: Int?): Int = (previous ?: 0) + 1

/** The question of a card for a notification: its title and what it asks about (for a tool: the call). */
fun questionText(card: Card): String = (listOf(card.title) + card.context).joinToString(" ").trim()

/** The last [count] (at most [NOTIFY_LINES_MAX]) bubbles of the assistant in a chat, oldest first. */
fun recentTexts(items: List<Item>, count: Int): List<NotifyLine> =
    items.filterIsInstance<TextItem>().filter { it.sender == Sender.ASSISTANT }.takeLast(minOf(count, NOTIFY_LINES_MAX)).map { NotifyLine(it.text, (it.ts * 1000).toLong()) }

fun notificationModel(bot: String, server: String, kind: NoticeKind, count: Int, recent: List<NotifyLine>, options: List<String>, showContent: Boolean, words: NotifyWords): NotifyModel {
    val what = when (kind) { NoticeKind.REPLY -> words.reply; NoticeKind.CHOICE -> words.choice; NoticeKind.DONE -> words.done }
    if (!showContent) return NotifyModel(bot, emptyList(), "$what \u00b7 $count", "$what \u00b7 $server", count, what)
    val lines = recent.takeLast(NOTIFY_LINES_MAX).mapNotNull { l -> notifySafeText(l.text).takeIf { it.isNotEmpty() }?.let { NotifyLine(it, l.whenMs) } }.toMutableList()
    val choices = if (kind == NoticeKind.CHOICE) notifySafeText(options.joinToString(" / ")) else ""
    if (choices.isNotEmpty()) {
        val last = lines.removeLastOrNull()
        lines += NotifyLine(if (last == null) choices else last.text + "\n" + choices, last?.whenMs ?: 0L)
    }
    val public = if (kind == NoticeKind.CHOICE) "$what \u00b7 $bot" else words.messagesFrom(count, bot)
    return NotifyModel(bot, lines, lines.lastOrNull()?.text ?: "$what \u00b7 $count", "$what \u00b7 $server", count, public)
}

/** One notification as the system lists it: [key] names the chat, [count] the messages it holds. */
class Posted(val id: Int, val key: String, val name: String, val count: Int)

class SummaryModel(val messages: Int, val chats: Int, val lines: List<String>, val text: String)

/** The summary over all chats: [active] as the system lists them, with [add] (the one just posted, it may be listed already: same id) and without [gone] (just dismissed; the list is late). */
fun summaryModel(active: Collection<Posted>, add: Posted?, gone: Collection<Int>, words: NotifyWords): SummaryModel {
    val all = (active.filter { it.id !in gone && it.id != add?.id } + listOfNotNull(add))
    val perChat = all.groupBy { it.key }
    return SummaryModel(all.sumOf { it.count }, perChat.size, perChat.values.map { "${it.first().name} (${it.sumOf { p -> p.count }})" }, words.chatsSummary(all.sumOf { it.count }, perChat.size))
}
