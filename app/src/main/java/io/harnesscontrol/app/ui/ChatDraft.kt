package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardItem
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.SecretGuard

/** Feinschliff 5 and 18: the draft of a chat (kept when the chat is left, even over a restart) and what the row of the chat list shows. */

/** A small key-value place (the phone's preferences in the app, a map in tests). */
interface DraftKv { fun get(key: String): String?; fun put(key: String, value: String?) }

/** What of the text in the field is kept: nothing when it is empty or the guard sees a secret in it (a secret is not written anywhere, not even as a draft). */
fun draftToKeep(text: String): String? = text.takeIf { it.isNotBlank() && SecretGuard.find(it).isEmpty() }

class DraftStore(private val kv: DraftKv) {
    fun load(key: String): String = kv.get(key).orEmpty()
    fun save(key: String, text: String) = kv.put(key, draftToKeep(text))
}

/** What the second line of a row says, strongest first: something waits for the user, an unsent draft, the assistant at work, the last message. */
enum class LineKind { WAITING, DRAFT, WORKING, LAST, NONE }
class ListLine(val kind: LineKind, val text: String)

private const val LINE_MAX = 120
private fun oneLine(s: String) = s.trim().replace(Regex("\\s*\\n\\s*"), " ").take(LINE_MAX)

fun listLine(waiting: String?, draft: String?, working: Boolean, last: String?): ListLine = when {
    waiting != null -> ListLine(LineKind.WAITING, oneLine(waiting))
    !draft.isNullOrBlank() -> ListLine(LineKind.DRAFT, oneLine(draft))
    working -> ListLine(LineKind.WORKING, "")
    last != null -> ListLine(LineKind.LAST, oneLine(last))
    else -> ListLine(LineKind.NONE, "")
}

/** The cards that wait for an answer of the user: open and answerable from the chat (a card that only shows what waits in the terminal is not counted). */
fun waitingCards(items: List<Item>): List<Card> = items.filterIsInstance<CardItem>().filter { it.resolution == null && it.card.actionable }.map { it.card }

fun waitingTitle(cards: List<Card>): String? = cards.firstOrNull()?.title?.let(::oneLine)

/** The counter of a row: unread messages and waiting cards. */
fun badgeCount(textUnread: Int, waiting: Int): Int = textUnread + waiting
