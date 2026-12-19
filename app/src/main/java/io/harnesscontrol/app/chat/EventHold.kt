package io.harnesscontrol.app.chat

/**
 * 0.9.5: while a page, the keyboard or another thing slides, the data messages of the stream are held back and applied together afterwards,
 * so that no new message makes the list recompose in the middle of a movement. The UI tells [UiMotion] that something moves; [EventHold] keeps the events in order and gives them back.
 *
 * Nothing may be lost or hang:
 *  - cards (approvals), errors, notices, snapshots, ends and removals are never held: they flush everything held before them first (the order of the stream stays, the replay position `lastSeq` stays right) and go on at once;
 *  - a hold never lasts longer than [UiMotion.MAX_HOLD_MS] from the start of the movement, whatever the UI says afterwards. The longest movement of the app is the page change (NAV_MS = 250 ms); 750 ms is three times that, so a movement
 *    whose end the UI forgot to report can delay the chat by 1.2 s at most, and a UI that keeps reporting movement forever holds nothing after that second;
 *  - at most [EventHold.MAX_HELD] events wait; the hundredth flushes all (a burst after a long absence is applied at once rather than kept growing).
 * With nothing moving, every event passes through at once: the behaviour of 0.9.4.
 */
object UiMotion {
    const val MAX_HOLD_MS = 750L
    const val PAGE_MS = 250L // = NAV_MS of ui/NavMotion.kt (a test keeps the two equal)
    const val KEYBOARD_MS = 350L

    private var since = 0L
    private var until = 0L
    @Volatile internal var clock: () -> Long = { System.nanoTime() / 1_000_000L }

    fun now(): Long = clock()

    /** Something moves for the next [ms]. A call while it already moves extends it; the first call after a rest starts a new stretch (the cap counts from there). */
    @Synchronized fun moveFor(ms: Long) {
        val now = clock()
        if (now >= until) since = now
        until = maxOf(until, now + ms)
    }

    /** The moment (on [now]'s clock) until which events are held; 0 = nothing is held. */
    @Synchronized fun holdUntil(): Long {
        val end = minOf(until, since + MAX_HOLD_MS)
        return if (end > clock()) end else 0L
    }

    @Synchronized internal fun reset(clock: () -> Long = { System.nanoTime() / 1_000_000L }) { since = 0L; until = 0L; this.clock = clock }
}

/** Which events may wait for a movement to end: the ones that only change what the list shows. Everything that asks the user something, tells a failure or ends something goes on at once. */
fun holdable(e: ChannelEvent): Boolean = when (e) {
    is ChannelEvent.Message, is ChannelEvent.ToolStarted -> true // 0.9.5 Aussehen: a change of state (working, waits, ended: "session ended at HH:MM") and of the instance never waits, the coordinator's rule
    else -> false
}

class EventHold<T> {
    companion object { const val MAX_HELD = 100 }

    private val queue = ArrayList<T>()

    val waiting: Int get() = synchronized(this) { queue.size }

    /** The events to apply now, in order: [e] itself unless it is held ([holdEnd] 0 or past, or not [holdable]: then everything held comes first). */
    fun offer(e: T, holdable: Boolean, holdEnd: Long, now: Long): List<T> = synchronized(this) {
        if (!holdable || holdEnd <= now) return drainWith(e)
        queue += e
        if (queue.size >= MAX_HELD) drainWith(null) else emptyList()
    }

    /** What is due when [holdEnd] has passed (called by the timer); nothing before. */
    fun due(holdEnd: Long, now: Long): List<T> = synchronized(this) { if (queue.isNotEmpty() && holdEnd <= now) drainWith(null) else emptyList() }

    /** Everything, at once (the connection ends: what was seen must be in the state before the replay position is used again). */
    fun drain(): List<T> = synchronized(this) { drainWith(null) }

    private fun drainWith(last: T?): List<T> { val out = ArrayList<T>(queue); queue.clear(); if (last != null) out += last; return out }
}
