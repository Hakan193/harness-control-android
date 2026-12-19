package io.harnesscontrol.app.chat

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Small pure helpers of the Messenger-like chat: quotes, day separators, ticks, unread counts, order of the list, the picture of a harness. */

private const val QUOTE_MAX = 120

/** A reply is sent as a quote: the quoted text on its first line (at most 120 characters), a blank line, then the answer. */
fun withReply(quoted: String, text: String): String {
    val line = quoted.trim().lines().firstOrNull { it.isNotBlank() }?.removePrefix("> ")?.trim().orEmpty().let { if (it.length > QUOTE_MAX) it.take(QUOTE_MAX).trimEnd() + "…" else it }
    return if (line.isEmpty()) text else "> $line\n\n$text"
}

/** The quote at the start of a message ("> " lines) and the rest; (null, text) if there is none. */
fun splitQuote(text: String): Pair<String?, String> {
    val lines = text.lines()
    val n = lines.takeWhile { it.startsWith("> ") || it == ">" }.size
    if (n == 0) return null to text
    val quote = lines.take(n).joinToString("\n") { it.removePrefix(">").removePrefix(" ") }
    return quote to lines.drop(n).dropWhile { it.isBlank() }.joinToString("\n")
}

fun hasTime(ts: Double) = ts > 0

fun clockText(ts: Double, zone: ZoneId = ZoneId.systemDefault()): String = io.harnesscontrol.app.core.TimeFormat.hm(ts, zone)

fun dayOf(ts: Double, zone: ZoneId = ZoneId.systemDefault()): LocalDate = Instant.ofEpochMilli((ts * 1000).toLong()).atZone(zone).toLocalDate()

enum class DayName { TODAY, YESTERDAY, DATE }

fun dayName(day: LocalDate, today: LocalDate): DayName = when (day) { today -> DayName.TODAY; today.minusDays(1) -> DayName.YESTERDAY; else -> DayName.DATE }

/** The ids of the items that a separator with the day is shown above: the first item with a time, and every item on another day than the one with a time before it. */
fun daySeparators(items: List<Item>, zone: ZoneId = ZoneId.systemDefault()): Set<String> {
    val out = LinkedHashSet<String>(); var last: LocalDate? = null
    for (it in items) {
        if (!hasTime(it.ts)) continue
        val d = dayOf(it.ts, zone)
        if (d != last) { out += it.id; last = d }
    }
    return out
}

/** 1 = sent, 2 = the assistant has answered since (read). Only for the user's own messages. */
fun ticks(items: List<Item>, index: Int): Int = if (items.drop(index + 1).any { it is TextItem && it.sender == Sender.ASSISTANT }) 2 else 1

/** Messages of the assistant that came after the chat was last looked at. [lastRead] in seconds; 0 = never. */
fun unreadCount(items: List<Item>, lastRead: Double): Int = items.count { it is TextItem && it.sender == Sender.ASSISTANT && hasTime(it.ts) && it.ts > lastRead }

/**
 * 0.9.4: the entries that came after the chat was last looked at ([lastRead] in seconds, taken when the chat is OPENED, before everything on the screen counts as read), in the order of the chat.
 * Texts of the assistant and cards. Never opened ([lastRead] 0): empty, there is no "since". The set is made once per opening: what arrives while the chat is open is read on the spot and is not marked.
 */
fun unreadIdsOf(items: List<Item>, lastRead: Double): List<String> =
    if (lastRead <= 0) emptyList() else items.filter { (it is TextItem && it.sender == Sender.ASSISTANT || it is CardItem) && hasTime(it.ts) && it.ts > lastRead }.map { it.id }

class ChatRow(val key: String, val lastTs: Double)

/** Pinned chats first, each group newest first; ties keep their order. */
fun orderChats(rows: List<ChatRow>, pinned: Set<String>): List<ChatRow> = rows.sortedWith(compareByDescending<ChatRow> { it.key in pinned }.thenByDescending { it.lastTs })

/** Search in the list: the name or the last message contains the words (case ignored); an empty search shows everything. */
fun matchesSearch(query: String, name: String, last: String?): Boolean {
    val q = query.trim().lowercase(); if (q.isEmpty()) return true
    return q.split(Regex("\\s+")).all { name.lowercase().contains(it) || (last?.lowercase()?.contains(it) == true) }
}

/** The mark on the picture of a bot without own picture: by harness (the screen draws it as an icon). */
enum class HarnessMark { CLAUDE, CODEX, GEMINI, AIDER }

/** The mark of a harness. Null: the first letter of the bot's name is used. */
fun harnessSymbol(tool: String): HarnessMark? = when (tool.trim().lowercase()) {
    "claude", "claude-code", "claude code" -> HarnessMark.CLAUDE
    "codex" -> HarnessMark.CODEX
    "gemini" -> HarnessMark.GEMINI
    "aider" -> HarnessMark.AIDER
    else -> null
}

/** A card that only shows what waits in the terminal (`actionable:false`, e.g. read off the screen: limit, model, login) is never answered from the chat: it has a button that opens the terminal. */
fun displayOnly(card: Card): Boolean = !card.actionable

/** the 5 hour limit menu of Claude Code is shown as the card "Claude waits in the terminal" and a tap on it opens the terminal (nothing is answered from the chat). */
fun waitsInTerminal(card: Card): Boolean = card.kind == "limit" && displayOnly(card)

/** How a refused send is told to the user: BUSY (the assistant is at work: quiet hint, the draft stays), HOOKS (no status yet: the banner with the guide), else the plain refusal. */
enum class SendNote { BUSY, HOOKS, ENDED, OTHER }

fun sendNote(reason: String): SendNote = when (reason) {
    "refused:busy" -> SendNote.BUSY
    "refused:no_hook_state" -> SendNote.HOOKS
    "refused:session_ended" -> SendNote.ENDED
    else -> SendNote.OTHER
}

/**
 * "relay" (approvals from the phone) for a Claude instance whose service has seen a relay request; null otherwise: for other tools (they have no such choice), when the service does not say,
 * and for "terminal", which the service also reports before the first request, when the cards do come to the phone: nothing is claimed then.
 */
fun approvalsOf(i: Instance?): String? = if (i != null && harnessSymbol(i.tool) == HarnessMark.CLAUDE) i.approvals?.takeIf { it == "relay" } else null

/**
 * Why a file did not go (PROTOKOLL.md 7c), as the screen has to say it. EMPTY: nothing to send (the app does not even ask; the service answers 400 bad_field).
 * FILE: `file_refused` (looks like a key or password, hard links, empty, outside the working folder); WORKDIR: `workdir_refused` (the session was started in a protected folder).
 * The last two are answers to Claude's own `reply(files)`; they are told here too, should the service ever report them to the app.
 */
enum class FileRefusal { NO_CHANNEL, TOO_LARGE, QUOTA, UNSAFE, SESSION_GONE, EMPTY, FILE, WORKDIR, OTHER }

/** The refusal of a send reason like "refused:quota"; null for reasons that are no refusal of the service. */
fun fileRefusal(reason: String): FileRefusal? = if (!reason.startsWith("refused:")) null else when (reason.removePrefix("refused:")) {
    "no_channel" -> FileRefusal.NO_CHANNEL
    "too_large" -> FileRefusal.TOO_LARGE
    "quota" -> FileRefusal.QUOTA
    "files_unsafe" -> FileRefusal.UNSAFE
    "unknown_session" -> FileRefusal.SESSION_GONE
    "empty" -> FileRefusal.EMPTY
    "file_refused" -> FileRefusal.FILE
    "workdir_refused" -> FileRefusal.WORKDIR
    else -> FileRefusal.OTHER
}

/** The banner "N servers without chat connection": with exactly one such server a tap connects it, with several it opens the menu where each has its own button. */
fun awayTapConnects(count: Int) = count == 1

/** What the hint of a refused file says, by the service's `code` and `reason` (PROTOKOLL.md 3); the words are the app's own. */
enum class RefusedWhy { SECRET, OUTSIDE, SERVICE, MISSING, NOT_ABSOLUTE, NOT_REGULAR, HARDLINK, EMPTY, TOO_LARGE, CHANGED, SCAN_TIMEOUT, UNREADABLE, WORKDIR_SECRET, WORKDIR_SERVICE, QUOTA, FILE, WORKDIR }

fun refusedWhy(code: String, reason: String): RefusedWhy = when (reason) {
    "secret_name", "secret_content" -> RefusedWhy.SECRET
    "outside_workdir" -> RefusedWhy.OUTSIDE
    "service_state" -> RefusedWhy.SERVICE
    "not_found" -> RefusedWhy.MISSING
    "not_absolute" -> RefusedWhy.NOT_ABSOLUTE
    "not_regular" -> RefusedWhy.NOT_REGULAR
    "hardlink" -> RefusedWhy.HARDLINK
    "empty" -> RefusedWhy.EMPTY
    "too_large" -> RefusedWhy.TOO_LARGE
    "changed", "grew" -> RefusedWhy.CHANGED
    "scan_timeout" -> RefusedWhy.SCAN_TIMEOUT
    "unreadable" -> RefusedWhy.UNREADABLE
    "workdir_secret_folder" -> RefusedWhy.WORKDIR_SECRET
    "workdir_service_folder" -> RefusedWhy.WORKDIR_SERVICE
    "quota" -> RefusedWhy.QUOTA
    else -> if (code == "workdir_refused") RefusedWhy.WORKDIR else if (code == "quota") RefusedWhy.QUOTA else RefusedWhy.FILE
}

/**
 * The banner "without channel" (Claude session that was started without the channel): not while a card is open. Claude is then still at its first-start dialogs (login, trust this folder,
 * development channels) and has not loaded the channel yet; the banner would say something that is not true yet.
 */
fun noChannelBannerShown(online: Boolean, guest: Boolean, ended: Boolean, graceOver: Boolean, inst: Instance?, openCards: Int): Boolean =
    online && !guest && !ended && graceOver && inst != null && inst.tool.lowercase().startsWith("claude") && !inst.channel && openCards == 0

/** The long press of the send arrow stops the assistant and sends what is typed instead: only while the assistant works, with text in the field and while writing is possible (the screen also tells so, see `f_stop_send_hint`). */
fun stopAndSendOffered(working: Boolean, text: String, canWrite: Boolean, sending: Boolean): Boolean = stopAndSendOffered(working, text.isBlank(), canWrite, sending)

/** The same rule with only what it needs of the text: whether it is blank. The chat screen reads that fact and not the text, so that a letter does not compose the whole screen (0.9.5). */
fun stopAndSendOffered(working: Boolean, textBlank: Boolean, canWrite: Boolean, sending: Boolean): Boolean = working && !textBlank && canWrite && !sending
