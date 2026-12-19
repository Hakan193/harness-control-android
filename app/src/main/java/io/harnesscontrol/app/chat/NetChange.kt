package io.harnesscontrol.app.chat

/** tells a real change of the network from the first report at registration and from repeats. Ids are the system's network handles. */
class NetChange {
    private var seen = false
    private var current: Long? = null

    /** True if this is a network other than the one we had, or the same one coming back after a loss. The first report ever is the network we already have. */
    fun onAvailable(id: Long): Boolean {
        val change = seen && id != current
        seen = true; current = id
        return change
    }

    fun onLost(id: Long) { if (id == current) current = null }
}
