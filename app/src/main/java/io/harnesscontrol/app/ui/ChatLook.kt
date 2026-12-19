package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem

/** Feinschliff 7, 27, 28, 29: how the chat looks and what a message offers. */

/** The widest a bubble gets, in dp: 80 % of the window, at least the 320 dp of a phone, at most 560 dp (tablet, landscape). */
fun bubbleMaxWidth(widthDp: Int): Int = (widthDp * 0.8f).toInt().coerceIn(320, 560)

/** What an empty list says: nothing while it has entries or while the banner already tells the connection is down, "loading" while the connection is built or has not delivered yet, "no messages" only when it stands and is synced. */
enum class EmptyView { NONE, LOADING, EMPTY }

fun emptyView(empty: Boolean, online: Boolean, synced: Boolean, connecting: Boolean): EmptyView = when {
    !empty -> EmptyView.NONE
    online && synced -> EmptyView.EMPTY
    online || connecting -> EmptyView.LOADING
    else -> EmptyView.NONE
}

/** The entries of the menu of a long press on a message. */
enum class MsgAction { COPY, REPLY, FORWARD, READ_FROM, MARK, PIN }

fun msgActions(text: String, hasAttachment: Boolean, canWrite: Boolean): List<MsgAction> = when {
    hasAttachment -> listOf(MsgAction.FORWARD) // a picture or a file: only the file can go on
    text.isBlank() -> emptyList()
    else -> listOfNotNull(MsgAction.COPY, MsgAction.REPLY.takeIf { canWrite }, MsgAction.FORWARD, MsgAction.READ_FROM, MsgAction.MARK)
}

/** What a screen reader says for a bubble: who, when, then the text (or the name of the file); one sentence, so that nothing is read twice. */
fun bubbleDescription(who: String, time: String?, text: String, attachment: String?): String =
    (if (time != null) "$who, $time" else who) + ". " + (attachment ?: text.trim())

/** The new answer the screen reader should say: the last entry, if it is a message of the assistant that was not announced yet ([seenId] = the last one announced or present at the start). */
fun announcement(items: List<Item>, seenId: String?, who: String): String? =
    (items.lastOrNull() as? TextItem)?.takeIf { it.sender == Sender.ASSISTANT && it.id != seenId }?.let { bubbleDescription(who, null, it.text, it.attachment?.name) }
