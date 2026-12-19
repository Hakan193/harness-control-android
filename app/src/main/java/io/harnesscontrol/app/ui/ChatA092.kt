package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.changes.LineKind
import io.harnesscontrol.app.changes.lineKind
import java.time.LocalDate

/**
 * The rules behind the chat view of 0.9.2, pure so that they can be tested. The screen only asks these functions.
 */

/** F2: the list of the chat is reversed (entry 0 = the newest, at the bottom): what shrinks the room (keyboard, a taller field) takes it from the top and the last message stays where it is. */
object ChatReverse {
    /** Pixels the end may be off by rounding and still count as "at the end". */
    const val TOLERANCE_PX = 2

    /** True if the newest entry is fully shown: nothing to show, or the list stands on entry 0 and has not been moved by more than the rounding gap. */
    fun atEnd(total: Int, firstVisibleIndex: Int, firstVisibleOffset: Int): Boolean = total == 0 || (firstVisibleIndex == 0 && firstVisibleOffset <= TOLERANCE_PX)

    /** The place of an entry in the reversed list (and, the same formula back, the place in the chat of an entry of the list). */
    fun flip(index: Int, size: Int): Int = size - 1 - index
}

/** F5: the slide-in of new messages is on when its switch is on and the phone's own "remove animations" (animator scale 0) is not set. */
object ChatMotion {
    fun animated(switchOn: Boolean, animatorScale: Float): Boolean = switchOn && animatorScale > 0f

    /** The newest entry slides in if the chat was already filled ([known] not empty: the first fill, a history arriving, does not move) and it was not there before. */
    fun isArrival(known: Set<String>, id: String): Boolean = known.isNotEmpty() && id !in known
}

/** W5: what a quote at the start of a message points to, the pinned message, the day shown while scrolling. */
object ChatMessages {
    /** The newest text before [before] (an index of [items]) whose first line is the quoted line; a quote cut with "…" matches by its start. Null if there is none. */
    fun quoteTarget(items: List<Item>, before: Int, quote: String): Int? {
        val q = quote.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        if (q.isEmpty()) return null
        val cut = q.endsWith("…"); val start = q.removeSuffix("…").trimEnd()
        for (i in minOf(before, items.size) - 1 downTo 0) {
            val t = items[i] as? TextItem ?: continue
            if (t.attachment != null) continue
            val first = t.text.trim().lines().firstOrNull { it.isNotBlank() }?.removePrefix("> ")?.trim().orEmpty()
            if (first.isNotEmpty() && (if (cut) first.startsWith(start) else first == q)) return i
        }
        return null
    }

    /** A tap on the pin of a message that is already pinned takes it off; any other message becomes the pinned one (one per chat). */
    fun togglePin(current: String?, id: String): String? = if (current == id) null else id

    /** The pinned message if it is still in the chat (a cleared history leaves the pin without a message). */
    fun pinned(items: List<Item>, id: String?): TextItem? = id?.let { p -> items.firstOrNull { it.id == p } as? TextItem }

    /** One line for the bar of the pinned message. */
    fun pinLine(t: TextItem, max: Int = 80): String = (t.attachment?.name ?: t.text).trim().lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty().let { if (it.length > max) it.take(max).trimEnd() + "…" else it }

    /** The day of the oldest entry on the screen ([top] = its index in [items]); entries without a time (ts 0) take the day of the next one before them. Null if none has a time. */
    fun floatingDay(items: List<Item>, top: Int, zone: java.time.ZoneId = java.time.ZoneId.systemDefault()): LocalDate? {
        for (i in minOf(top, items.lastIndex) downTo 0) if (items[i].ts > 0) return io.harnesscontrol.app.chat.dayOf(items[i].ts, zone)
        return null
    }
}

/** W6: the press on the microphone. Hold = record; a move up by [lockPx] locks (the finger may go); a move left by [cancelPx] cancels; a quick tap keeps the recording going until the stop button is tapped. */
class HoldMic(private val lockPx: Float, private val cancelPx: Float, private val tapMs: Long = TAP_MS) {
    enum class Phase { IDLE, HOLDING, LOCKED, CANCELLED }
    enum class Up { STOP, KEEP, NOTHING }

    var phase = Phase.IDLE
        private set

    fun down() { phase = Phase.HOLDING }

    /** The finger is [dx], [dy] away from where it went down (left and up are negative). Returns the new phase if it changed. */
    fun move(dx: Float, dy: Float): Phase? {
        if (phase != Phase.HOLDING) return null
        phase = when {
            dx <= -cancelPx -> Phase.CANCELLED
            dy <= -lockPx -> Phase.LOCKED
            else -> return null
        }
        return phase
    }

    /** The finger left the glass after [heldMs]. STOP: end the recording (the text stays in the field); KEEP: a locked recording or a quick tap goes on; NOTHING: it was cancelled already. */
    fun up(heldMs: Long): Up {
        val p = phase
        phase = Phase.IDLE
        return when (p) {
            Phase.HOLDING -> if (heldMs < tapMs) Up.KEEP else Up.STOP
            Phase.LOCKED -> Up.KEEP
            else -> Up.NOTHING
        }
    }

    companion object {
        const val TAP_MS = 350L
        const val LOCK_DP = 64f
        const val CANCEL_DP = 88f
    }
}

/** W10: a line of the difference as a quote for the message to the assistant. */
object DiffQuote {
    private const val MAX = 160

    /** The file a line belongs to: the nearest "+++ b/<file>" above it (or the "diff --git" line when the file is deleted). Null if the text has no file line above. */
    fun fileOf(lines: List<String>, index: Int): String? {
        for (i in minOf(index, lines.lastIndex) downTo 0) {
            val l = lines[i]
            if (l.startsWith("+++ b/")) return l.removePrefix("+++ b/").trim()
            if (l.startsWith("+++ ")) continue
            if (l.startsWith("diff --git ")) return l.substringAfterLast(" b/", "").trim().ifEmpty { null }
        }
        return null
    }

    /** Only lines of code can be quoted: added, removed, unchanged; not the file lines, not the "@@" lines, not empty ones. */
    fun quotable(line: String): Boolean = lineKind(line).let { it == LineKind.ADD || it == LineKind.REMOVE || it == LineKind.CONTEXT } && line.isNotBlank()

    fun quote(lines: List<String>, index: Int): String? {
        val l = lines.getOrNull(index)?.takeIf { quotable(it) } ?: return null
        val text = l.trimEnd().let { if (it.length > MAX) it.take(MAX) + "…" else it }
        return fileOf(lines, index)?.let { "$it: $text" } ?: text
    }
}
