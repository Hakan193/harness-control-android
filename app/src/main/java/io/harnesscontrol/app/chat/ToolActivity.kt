package io.harnesscontrol.app.chat

/** W1 (0.9.2): the tool the agent started last in a session: [tool] as Claude names it ("Edit"), [target] a file name or a short description (may be empty), [at] when (ms). */
class ToolActivity(val tool: String, val target: String, val at: Long)

/** The kinds of tool the screens have a word for; every other tool shows under its own name. */
enum class ToolKind { READ, EDIT, WRITE, RUN, SEARCH, WEB, TASK, OTHER }

object ToolActivityRules {
    fun kindOf(tool: String): ToolKind = when (tool) {
        "Read", "NotebookRead" -> ToolKind.READ
        "Edit", "MultiEdit", "NotebookEdit" -> ToolKind.EDIT
        "Write" -> ToolKind.WRITE
        "Bash" -> ToolKind.RUN
        "Grep", "Glob" -> ToolKind.SEARCH
        "WebFetch", "WebSearch" -> ToolKind.WEB
        "Task", "Agent" -> ToolKind.TASK
        else -> ToolKind.OTHER
    }

    /**
     * Keeps [map] (session -> last tool) in step with [e]: a tool event sets it, everything that says "not working any more" (or that the session is gone) clears it.
     * 0.9.5: so does a snapshot or a session event that does not list the session as working: the end may have come while the app was not connected, and the tool line of a turn that is over would stay for ever.
     * A session that the snapshot still lists as working keeps its line (tool events are not replayed).
     */
    fun apply(map: MutableMap<String, ToolActivity>, e: ChannelEvent, now: Long) {
        when (e) {
            is ChannelEvent.Snapshot -> { val working = e.instances.filter { it.state == RunState.WORKING }.map { it.name }.toSet(); map.keys.toList().filter { it !in working }.forEach { map.remove(it) } }
            is ChannelEvent.InstanceChanged -> if (e.instance.state != RunState.WORKING) map.remove(e.instance.name)
            is ChannelEvent.ToolStarted -> if (e.tool.isNotBlank()) map[e.session] = ToolActivity(e.tool, e.target, now)
            is ChannelEvent.StateChanged -> if (e.state != RunState.WORKING) map.remove(e.session)
            is ChannelEvent.Done -> map.remove(e.session)
            is ChannelEvent.SessionRemoved -> map.remove(e.session)
            else -> Unit
        }
    }

    /** What is shown under the chat while the agent works: the tool kind's word is added by the screen; null = nothing to show (not working, or no tool event came). */
    fun shown(a: ToolActivity?, working: Boolean): ToolActivity? = if (working) a else null
}
