package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.chat.Instance
import io.harnesscontrol.app.chat.RunState
import kotlinx.coroutines.delay

/** True when a session that was just started can take its first message: the service knows it, it has not ended, and Claude has its channel (without it the text would go nowhere). */
fun instanceReady(inst: Instance?): Boolean = inst != null && inst.state != RunState.ENDED && (!inst.tool.lowercase().startsWith("claude") || inst.channel)

/** Polls [ready] every [intervalMs] until it is true or [timeoutMs] is over; returns whether it became true. */
suspend fun awaitReady(intervalMs: Long = 1500, timeoutMs: Long = 90_000, ready: () -> Boolean): Boolean {
    var waited = 0L
    while (true) {
        if (ready()) return true
        if (waited >= timeoutMs) return false
        delay(intervalMs); waited += intervalMs
    }
}
