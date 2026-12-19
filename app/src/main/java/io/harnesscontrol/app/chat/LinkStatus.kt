package io.harnesscontrol.app.chat

/**
 * 0.9.5 "honest status": what the screens may say about the link to the channel service of one server.
 * [Live]: the service sent or answered something lately (or the link broke only a moment ago, see [LinkTracker.GRACE_MS]): what is shown is current.
 * [Unchecked]: nothing was heard for longer than the keepalive of the service allows (the app was frozen in the background, or is just back in front): the last state may be old until the service answers.
 * [Lost]: no connection. [lastMs]: the last time the link was proven, null if it never was since the app started.
 */
sealed interface Link {
    data object Live : Link
    data class Unchecked(val lastMs: Long?) : Link
    data class Lost(val lastMs: Long?) : Link
}

/**
 * Pure bookkeeping of [Link]: no clock of its own, no Android. [heard] is called for everything that proves the link (an event, a keepalive line, an answer of the service);
 * [view] says what the screens may claim now.
 *
 * Why it exists: [ChatStatus.Online] is only set when the stream opens and only taken back when the read fails. A phone that freezes the app in the background neither reads nor fails,
 * so the old state stayed on the screen for hours (service journal 18.12.: app_closed 20:28, app_connected again 23:57; the app showed "working" the whole time).
 */
class LinkTracker(private val graceMs: Long = GRACE_MS, private val silenceMs: Long = SILENCE_MS) {
    @Volatile private var heardAt: Long? = null
    @Volatile private var downSince: Long? = null

    fun heard(now: Long) { heardAt = now }

    /**
     * [online]: the stream is open ([ChatStatus.Online]). [permanent]: the loop gave up or the service is missing ([ChatStatus.NoService], [ChatStatus.Closed]): no grace.
     * A break is held back as [Link.Live] for [graceMs] only if the link was proven shortly before it; a link that was silent for long is [Link.Lost] at once.
     */
    fun view(online: Boolean, permanent: Boolean, now: Long): Link {
        val heard = heardAt
        if (online) {
            downSince = null
            return if (heard == null || now - heard <= silenceMs) Link.Live else Link.Unchecked(heard)
        }
        val since = downSince ?: now.also { downSince = it }
        val held = !permanent && heard != null && since - heard <= silenceMs && now - since < graceMs
        return if (held) Link.Live else Link.Lost(heard)
    }

    companion object {
        /** Own choice, not measured: a short gap (a network change, a tunnel that comes back at the first try, see [io.harnesscontrol.app.core.ReconnectPolicy]) must not make the display flicker; longer is shown as lost. */
        const val GRACE_MS = 8_000L

        /** The service sends a keepalive every 15 s ([ChannelClient.STREAM_SILENCE_MS] is 45 s); 25 s allows one late line. Own choice. */
        const val SILENCE_MS = 25_000L
    }
}

/**
 * When a session ended, as far as the stream told it: the service's own time of the `state: ended` event, so a replay after a reconnect shows the real time and not the time of the replay.
 * No entry = not known (the end was only seen in a snapshot, or the event had no time).
 */
object EndedRules {
    fun apply(map: MutableMap<String, Long>, e: ChannelEvent) {
        when (e) {
            is ChannelEvent.StateChanged -> { if (e.state != RunState.ENDED) map.remove(e.session) else if (e.ts > 0) map[e.session] = (e.ts * 1000).toLong() }
            is ChannelEvent.InstanceChanged -> { if (e.instance.state != RunState.ENDED) map.remove(e.instance.name) }
            is ChannelEvent.Snapshot -> {
                val ended = e.instances.filter { it.state == RunState.ENDED }.map { it.name }.toSet()
                map.keys.toList().filter { it !in ended }.forEach { map.remove(it) }
            }
            is ChannelEvent.SessionRemoved -> { map.remove(e.session) }
            else -> Unit
        }
    }
}
