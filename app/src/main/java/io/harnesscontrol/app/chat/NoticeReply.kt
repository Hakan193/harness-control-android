package io.harnesscontrol.app.chat

/** Why a text typed into a notification was not sent. */
enum class ReplyBlock { SECRET, DANGER, GUARD }

sealed interface ReplyOutcome {
    data object Sent : ReplyOutcome
    data object Empty : ReplyOutcome
    class Blocked(val why: ReplyBlock, val message: String? = null) : ReplyOutcome
    class Failed(val reason: String) : ReplyOutcome
}

/** What the notification says after a reply that did not go out (null = it went out: the notification goes away). */
enum class ReplyNote { SECRET, DANGER, GUARD, EMPTY, FAILED }

fun noteOf(out: ReplyOutcome): ReplyNote? = when (out) {
    ReplyOutcome.Sent -> null
    ReplyOutcome.Empty -> ReplyNote.EMPTY
    is ReplyOutcome.Failed -> ReplyNote.FAILED
    is ReplyOutcome.Blocked -> when (out.why) { ReplyBlock.SECRET -> ReplyNote.SECRET; ReplyBlock.DANGER -> ReplyNote.DANGER; ReplyBlock.GUARD -> ReplyNote.GUARD }
}

/**
 * The one sentence typed into a notification. It goes the way of every text of the chat screen: first the guard slot ([slotGuard] returns the message of a block, or null),
 * then the secret and danger guard. A notification cannot ask a question, so what the chat screen would ask about is not sent here.
 */
suspend fun replyFromNotification(raw: String, slotGuard: suspend (String) -> String?, send: suspend (String) -> SendOutcome): ReplyOutcome {
    val text = raw.trim()
    if (text.isEmpty()) return ReplyOutcome.Empty
    slotGuard(text)?.let { return ReplyOutcome.Blocked(ReplyBlock.GUARD, it) }
    when (Guard.check(text)) { // never a word of the text in the outcome: it may be the secret
        is Verdict.Secret -> return ReplyOutcome.Blocked(ReplyBlock.SECRET)
        is Verdict.Danger -> return ReplyOutcome.Blocked(ReplyBlock.DANGER)
        Verdict.Fine -> Unit
    }
    return when (val out = send(text)) { is SendOutcome.Sent -> ReplyOutcome.Sent; is SendOutcome.Failed -> ReplyOutcome.Failed(out.reason) }
}
