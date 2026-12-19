package io.harnesscontrol.app.chat

/** The colour of the status dot. Every colour also has its own shape (filled circle, two bars, struck-through circle, ring), for people who cannot tell the colours apart. */
enum class Light { GREEN, ORANGE, RED, GREY }

enum class Why { WORKING, WAITS_FOR_YOU, WAITS_FOR_SUBAGENTS, DISCONNECTED, UNCHECKED, ENDED, UNKNOWN }

/**
 * [estimated]: the app is not sure (the channel has not reported a state of this instance yet). [openCard]: a card of this session is still unanswered; a sign of its own beside the dot, never a reason for the colour (0.9.2).
 * [atMs] (0.9.5): for DISCONNECTED and UNCHECKED the last time the link was proven, for ENDED the time the session ended; null = not known.
 */
data class Traffic(val light: Light, val why: Why, val estimated: Boolean = false, val openCard: Boolean = false, val atMs: Long? = null)

/**
 * The status light of one instance, from what the channel reported and the state of the connection:
 *  green   Claude itself is working;
 *  orange  connected and waiting: for an answer of ours (an open card or question, or an idle prompt after an answer) or for subagents and background tasks;
 *  red     not connected, or the session is gone or ended;
 *  grey    nothing loaded yet.
 * An open card never changes the colour of a working Claude (0.9.2: the agent goes on while a card waits; the card has its own sign, [Traffic.openCard]); with Claude waiting it means "waits for you", before "waits for subagents". Working beats waiting for subagents (it is Claude who works). Without a report about subagents
 * ([Instance.subagents] null) a waiting instance might in truth wait for subagents; as soon as the channel reports states (hook events: working, ready, approval open) the light is
 * taken from them and no longer called estimated. Before that report it is a guess and says so.
 * 0.9.5: with a [link] ([ServerChat.link]) the light says what is proven: lost = red "disconnected, last state HH:MM", unchecked = grey ring "unchecked" (never "working" or "waiting" as the current state); while the link counts as live the state is shown even if [status] has just
 * dropped (a short gap does not flicker, see [LinkTracker.GRACE_MS]). Without a [link] the [status] alone decides, as before. [endedAtMs]: when the session ended, if known.
 */
fun trafficOf(status: ChatStatus, instance: Instance?, openCards: Int, link: Link? = null, endedAtMs: Long? = null): Traffic = when {
    status == ChatStatus.Connecting && instance == null -> Traffic(Light.GREY, Why.UNKNOWN)
    link is Link.Lost -> Traffic(Light.RED, Why.DISCONNECTED, atMs = link.lastMs)
    link is Link.Unchecked -> Traffic(Light.GREY, Why.UNCHECKED, atMs = link.lastMs)
    link == null && status != ChatStatus.Online -> Traffic(Light.RED, Why.DISCONNECTED)
    instance == null -> Traffic(Light.RED, Why.DISCONNECTED) // online, but the session is not (or no longer) listed
    instance.state == RunState.ENDED -> Traffic(Light.RED, Why.ENDED, atMs = endedAtMs) // the session is over: nothing waits for anybody
    instance.state == RunState.WORKING -> Traffic(Light.GREEN, Why.WORKING, estimated = !instance.stateKnown, openCard = openCards > 0)
    openCards > 0 -> Traffic(Light.ORANGE, Why.WAITS_FOR_YOU, openCard = true)
    (instance.subagents ?: 0) > 0 -> Traffic(Light.ORANGE, Why.WAITS_FOR_SUBAGENTS)
    else -> Traffic(Light.ORANGE, Why.WAITS_FOR_YOU, estimated = !instance.stateKnown)
}
