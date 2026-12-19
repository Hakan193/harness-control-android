package io.harnesscontrol.app.ui

/**
 * Feinschliff 4: what the chat list does when entries are added. Fed with every layout of the list (how many entries it has, whether it shows its very end, see [ChatReverse.atEnd]).
 * At the end the list follows a new entry; somebody reading the history is not pulled down: the entries that came meanwhile are counted for the "N new" button. A text of one's own always goes to the end.
 */
class ChatFollow {
    /** [scrollToEnd]: put the list at its end now. [atEnd]: the end is on the screen. [below]: entries that came since the end was left. */
    class Step(val scrollToEnd: Boolean, val atEnd: Boolean, val below: Int)

    private var total = -1
    private var wasAtEnd = true
    private var seen = 0
    private var own = false

    /** The user sent something: the next new entry takes the list to the end wherever it stands. ponytail: a send that never shows up (waiting in the outbox) lets the sign wait for the next entry. */
    fun sentByMe() { own = true }

    fun onLayout(newTotal: Int, atEnd: Boolean): Step {
        val grew = newTotal > total
        var scroll = false
        if (grew) { // the new entry pushes the end away: this layout says nothing about where the reader was, the one before does
            scroll = newTotal > 0 && (total < 0 || wasAtEnd || own)
            own = false
            if (scroll) { wasAtEnd = true; seen = newTotal }
        } else { wasAtEnd = atEnd; if (atEnd) seen = newTotal }
        if (seen > newTotal) seen = newTotal
        total = newTotal
        return Step(scroll, wasAtEnd, if (wasAtEnd) 0 else newTotal - seen)
    }
}
