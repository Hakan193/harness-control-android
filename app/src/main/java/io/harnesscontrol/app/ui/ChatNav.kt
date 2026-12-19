package io.harnesscontrol.app.ui

/** Feinschliff 22, 25, 26: the Back key, the hardware keyboard and the swipe threshold of the chat. */

/** What Back does in the chat, topmost layer first: the picture viewer covers everything, then the menu of the paper clip, the search, the selection, the quote of a reply; only then the chat is left. */
enum class BackStep { CLOSE_VIEWER, CLOSE_ATTACH, CLOSE_SEARCH, END_SELECTION, DROP_REPLY, LEAVE }
class BackState(val viewer: Boolean = false, val attachMenu: Boolean = false, val search: Boolean = false, val selecting: Boolean = false, val replying: Boolean = false)

fun backStep(s: BackState): BackStep = when {
    s.viewer -> BackStep.CLOSE_VIEWER
    s.attachMenu -> BackStep.CLOSE_ATTACH
    s.search -> BackStep.CLOSE_SEARCH
    s.selecting -> BackStep.END_SELECTION
    s.replying -> BackStep.DROP_REPLY
    else -> BackStep.LEAVE
}

/** The terminal of the chat goes back to the chat; the one of the server list goes back to the list (Back must not throw the user out of the app, the session stays open there). */
enum class TerminalBack { TO_CHAT, TO_LIST }
fun terminalBack(fromChat: Boolean): TerminalBack = if (fromChat) TerminalBack.TO_CHAT else TerminalBack.TO_LIST

/** Enter of a hardware keyboard sends (Ctrl+Enter too), Shift+Enter is a new line (the field does that itself: PASS). Taps of the on-screen keyboard are not touched. */
enum class KeyAct { SEND, PASS }
class KeyInfo(val down: Boolean, val enter: Boolean, val shift: Boolean, val ctrl: Boolean, val hardware: Boolean)

fun keyAction(e: KeyInfo): KeyAct = if (e.hardware && e.down && e.enter && !e.shift) KeyAct.SEND else KeyAct.PASS

/** A swipe to the right answers a message after this many pixels; the arrow appears (and the phone ticks once) as it is passed. */
const val REPLY_DRAG = 120f
fun replyArmed(drag: Float): Boolean = drag > REPLY_DRAG
fun crossedReply(before: Float, now: Float): Boolean = !replyArmed(before) && replyArmed(now)
