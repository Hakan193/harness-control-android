package io.harnesscontrol.app.chat

/**
 * W2 (0.9.2): what the live display of the status bar shows for a session. NONE = take the display away.
 * 0.9.5: LOST (no connection) and UNCHECKED (not heard for long, see [LinkTracker]) replace "working" while the link is not proven: no stop button, no chronometer, "disconnected, last state HH:MM".
 */
enum class LivePhase { WORKING, DONE, FAILED, ABORTED, LOST, UNCHECKED, NONE }

/** One change of the live display: [tool] is the last tool of a working session (the line under the title). [sinceMs]: when the turn began (the display counts from there). [atMs]: for LOST and UNCHECKED the last time the link was proven (0 = not known). */
class LiveUpdate(val serverId: String, val session: String, val phase: LivePhase, val tool: ToolActivity?, val sinceMs: Long, val atMs: Long = 0)

/**
 * Pure rules of the live display: from the events of a chat connection to "arbeitet / fertig / fehlgeschlagen / abgebrochen". No clock of its own, no Android.
 * A reply in the middle of a turn makes the service report "waiting" for a moment although the agent goes on: "waiting" alone is therefore not the end; it
 * becomes "done" only when no sign of work comes within [graceMs] ([tick]). The real end (`done`, or the outcome failed/aborted) counts at once.
 */
class LiveModel(private val graceMs: Long = 15_000) {
    private class Entry(var phase: LivePhase, val since: Long, var tool: ToolActivity?, var waitingSince: Long? = null)

    private val map = LinkedHashMap<String, Entry>()
    private fun key(serverId: String, session: String) = "$serverId|$session"

    /** A turn that is not over: working, or held back because the link is not proven (it may go on, see [restore]). */
    private fun LivePhase.open() = this == LivePhase.WORKING || this == LivePhase.LOST || this == LivePhase.UNCHECKED

    private fun upd(serverId: String, session: String, e: Entry, phase: LivePhase = e.phase) = LiveUpdate(serverId, session, phase, e.tool, e.since)

    private fun working(serverId: String, session: String, now: Long, tool: ToolActivity?): List<LiveUpdate> {
        val k = key(serverId, session)
        val old = map[k]
        if (old != null && old.phase.open()) {
            val changed = tool != null && (tool.tool != old.tool?.tool || tool.target != old.tool?.target)
            val back = old.phase != LivePhase.WORKING // a sign of work came in: the link is there again
            old.phase = LivePhase.WORKING
            old.waitingSince = null
            if (tool != null) old.tool = tool
            return if (changed || back) listOf(upd(serverId, session, old)) else emptyList()
        }
        val e = Entry(LivePhase.WORKING, now, tool).also { map[k] = it }
        return listOf(upd(serverId, session, e))
    }

    private fun finish(serverId: String, session: String, phase: LivePhase, now: Long, seenAsWorking: Boolean): List<LiveUpdate> {
        val k = key(serverId, session)
        val old = map[k]
        if (old == null && !seenAsWorking) return emptyList()
        if (old != null && !old.phase.open()) return emptyList() // already told
        val e = Entry(phase, old?.since ?: now, old?.tool).also { map[k] = it }
        return listOf(upd(serverId, session, e))
    }

    /** The updates the event [e] of server [serverId] causes (usually none or one). [ts] of the events is not used: the display runs on the phone's clock [now] (ms). */
    fun apply(serverId: String, e: ChannelEvent, now: Long): List<LiveUpdate> = when (e) {
        is ChannelEvent.ToolStarted -> if (e.tool.isBlank()) emptyList() else working(serverId, e.session, now, ToolActivity(e.tool, e.target, now))
        is ChannelEvent.StateChanged -> when {
            e.state == RunState.WORKING -> working(serverId, e.session, now, null)
            e.state == RunState.DONE -> finish(serverId, e.session, LivePhase.DONE, now, false)
            e.state == RunState.WAITING && e.outcome == "failed" -> finish(serverId, e.session, LivePhase.FAILED, now, true)
            e.state == RunState.WAITING && e.outcome == "aborted" -> finish(serverId, e.session, LivePhase.ABORTED, now, true)
            e.state == RunState.WAITING -> { map[key(serverId, e.session)]?.takeIf { it.phase == LivePhase.WORKING && it.waitingSince == null }?.waitingSince = now; emptyList() }
            else -> drop(serverId, e.session) // ended / idle: nothing to show any more
        }
        is ChannelEvent.Done -> finish(serverId, e.session, LivePhase.DONE, now, false)
        is ChannelEvent.SessionRemoved -> drop(serverId, e.session)
        // 0.9.5: the end of a turn may have come while the app was not connected. What the service lists as not working any more is taken away quietly: no "done" that nobody saw happen.
        is ChannelEvent.Snapshot -> forget(serverId, e.instances.filter { it.state == RunState.WORKING }.map { it.name }.toSet())
        is ChannelEvent.InstanceChanged -> if (e.instance.state == RunState.WORKING) emptyList() else drop(serverId, e.instance.name)
        else -> emptyList()
    }

    /** Takes away every open display of [serverId] whose session is not in [working]; a display that was told as finished stays as it is. */
    private fun forget(serverId: String, working: Set<String>): List<LiveUpdate> {
        val prefix = "$serverId|"
        return map.filter { (k, e) -> k.startsWith(prefix) && e.phase.open() && k.removePrefix(prefix) !in working }.keys.toList().flatMap { drop(serverId, it.removePrefix(prefix)) }
    }

    /** 0.9.5: the link to [serverId] is not proven ([phase] LOST or UNCHECKED, last proof [atMs]): what looked like work is not shown as current any more. [restore] or a snapshot brings it back or takes it away. */
    fun hold(serverId: String, phase: LivePhase, atMs: Long): List<LiveUpdate> {
        require(phase == LivePhase.LOST || phase == LivePhase.UNCHECKED)
        val prefix = "$serverId|"
        return map.filter { (k, e) -> k.startsWith(prefix) && e.phase.open() && e.phase != phase }.map { (k, e) ->
            e.phase = phase
            LiveUpdate(serverId, k.removePrefix(prefix), phase, null, e.since, atMs)
        }
    }

    /** 0.9.5: the link to [serverId] is proven again without a snapshot that says otherwise: what was held back works as before. */
    fun restore(serverId: String): List<LiveUpdate> {
        val prefix = "$serverId|"
        return map.filter { (k, e) -> k.startsWith(prefix) && (e.phase == LivePhase.LOST || e.phase == LivePhase.UNCHECKED) }.map { (k, e) ->
            e.phase = LivePhase.WORKING
            upd(serverId, k.removePrefix(prefix), e)
        }
    }

    private fun drop(serverId: String, session: String): List<LiveUpdate> =
        if (map.remove(key(serverId, session)) != null) listOf(LiveUpdate(serverId, session, LivePhase.NONE, null, 0)) else emptyList()

    /** Call every few seconds while something works: a turn that has been "waiting" for [graceMs] without a sign of work is over. */
    fun tick(now: Long): List<LiveUpdate> = map.entries.filter { (_, e) -> e.phase == LivePhase.WORKING && e.waitingSince?.let { now - it >= graceMs } == true }.map { (k, e) ->
        e.phase = LivePhase.DONE
        val (server, session) = k.split("|", limit = 2)
        upd(server, session, e)
    }

    /** True while at least one session works (the caller keeps its clock running). */
    val busy: Boolean get() = map.values.any { it.phase == LivePhase.WORKING }

    /** The sessions that work now, as "server|session". */
    fun workingKeys(): List<String> = map.filterValues { it.phase == LivePhase.WORKING }.keys.toList()
}
