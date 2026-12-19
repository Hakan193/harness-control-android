package io.harnesscontrol.app.chat

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** W3 (0.9.2): the chips above the chat list. */
enum class ListFilter { ALL, UNREAD, WAITING, WORKING, ARCHIVE }

/**
 * One chat as the list logic sees it. [texts]: every message text of the chat (for the search over all chats); [unread]: unread messages of the assistant plus open cards, as the badge counts them;
 * [waitingCards]: open cards that wait for an answer; [markedUnread]: the user marked the chat as unread by hand.
 */
class ListEntry(val key: String, val label: String, val texts: List<String>, val unread: Int, val waitingCards: Int, val working: Boolean, val archived: Boolean, val markedUnread: Boolean)

object ListLogic {
    /** The number in the badge: a chat marked as unread shows at least 1. */
    fun badge(base: Int, marked: Boolean): Int = if (marked && base == 0) 1 else base

    /**
     * Whether a chat belongs to [f]. A chat with a card that waits for an answer is NEVER hidden by the archive: it shows under "all" and "waiting" as well (nothing the user is needed for may sit in the archive unseen).
     */
    fun matches(f: ListFilter, e: ListEntry): Boolean = when (f) {
        ListFilter.ALL -> !e.archived || e.waitingCards > 0
        ListFilter.UNREAD -> (!e.archived || e.waitingCards > 0) && (e.unread > 0 || e.markedUnread)
        ListFilter.WAITING -> e.waitingCards > 0
        ListFilter.WORKING -> !e.archived && e.working
        ListFilter.ARCHIVE -> e.archived
    }

    /** The part of [text] around the first place where [word] stands, with "..." where it was cut. */
    fun snippet(text: String, word: String, radius: Int = 28): String {
        val flat = text.replace(Regex("\\s+"), " ").trim()
        val at = flat.lowercase().indexOf(word.lowercase())
        if (at < 0) return flat.take(radius * 2)
        val from = (at - radius).coerceAtLeast(0); val to = (at + word.length + radius).coerceAtMost(flat.length)
        return (if (from > 0) "\u2026" else "") + flat.substring(from, to) + (if (to < flat.length) "\u2026" else "")
    }

    /**
     * The chats the list shows and, for a search, the line that says where the words are found (null = the name matched, or no search). With a search the chips do not apply (the search is over ALL chats, the archive included):
     * every word of the search must be in the name or in one message of the chat; the line is the newest message that holds the first word. [keep]: the chat open on the right in the two-pane view; without a search it stays in the list although it no longer fits the chip.
     */
    fun visible(f: ListFilter, query: String, entries: List<ListEntry>, keep: String? = null): Map<String, String?> {
        val words = query.trim().lowercase().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return entries.filter { matches(f, it) || it.key == keep }.associate { it.key to null }
        val out = LinkedHashMap<String, String?>()
        for (e in entries) {
            val name = e.label.lowercase()
            if (!words.all { w -> w in name || e.texts.any { w in it.lowercase() } }) continue
            val first = words.first()
            out[e.key] = if (first in name) null else e.texts.lastOrNull { first in it.lowercase() }?.let { snippet(it, first) }
        }
        return out
    }

    /** The chats that wait for the user (an open card), the ones with most cards first. Archived ones too. */
    fun waiting(entries: List<ListEntry>): List<ListEntry> = entries.filter { it.waitingCards > 0 }.sortedByDescending { it.waitingCards }

    /** How many chats each chip would show (the chip says it). */
    fun counts(entries: List<ListEntry>): Map<ListFilter, Int> = ListFilter.entries.associateWith { f -> entries.count { matches(f, it) } }
}

/** What the user did to the list by hand: chats in the archive, chats marked as unread. Preferences file "hc" like the rest; a change counts [tick] up so that the list is drawn again. */
class ListMarks private constructor(private val ctx: Context) {
    private val p get() = ctx.getSharedPreferences("hc", Context.MODE_PRIVATE)
    var tick by mutableStateOf(0)
        private set

    private fun set(name: String): Set<String> = p.getStringSet(name, emptySet()).orEmpty().toSet()
    private fun flip(name: String, key: String, on: Boolean) {
        val now = set(name); val next = if (on) now + key else now - key
        if (next != now) { p.edit().putStringSet(name, next).apply(); tick++ }
    }

    fun archived(key: String): Boolean { tick; return key in set(ARCHIVED) }
    fun unread(key: String): Boolean { tick; return key in set(UNREAD) }
    fun setUnread(key: String, on: Boolean) = flip(UNREAD, key, on)

    /** The next state of a group of chats: all archived -> take them out, else put them all in (the same rule as the pin). */
    fun allIn(name: String, keys: Collection<String>): Boolean = keys.isNotEmpty() && keys.all { it in set(name) }

    fun toggleArchive(keys: Collection<String>) { val out = allIn(ARCHIVED, keys); keys.forEach { flip(ARCHIVED, it, !out) } }
    fun toggleUnread(keys: Collection<String>) { val out = allIn(UNREAD, keys); keys.forEach { flip(UNREAD, it, !out) } }

    companion object {
        const val ARCHIVED = "c_chat_archived"
        const val UNREAD = "c_chat_unread_mark"
        @Volatile private var one: ListMarks? = null
        fun of(ctx: Context): ListMarks = one ?: synchronized(this) { one ?: ListMarks(ctx.applicationContext).also { one = it } }
    }
}
