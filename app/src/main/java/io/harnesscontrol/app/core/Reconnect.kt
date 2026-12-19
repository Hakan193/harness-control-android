package io.harnesscontrol.app.core

import kotlinx.coroutines.delay

/** What the connection of an open terminal is doing. Shown as a banner; never only as a colour. */
sealed interface LinkState {
    data object Connected : LinkState

    /** Attempt [attempt] of [of] is waiting or running: "reconnecting 2 of 5". */
    data class Reconnecting(val attempt: Int, val of: Int) : LinkState

    /** All attempts failed (or retrying cannot help, e.g. wrong password); the user decides. */
    data object Lost : LinkState

    /** The shell on the server ended by itself (exit, detach); nothing to reconnect. */
    data object Ended : LinkState
}

/** Waiting time before each attempt: none, then 2 s, 4 s, 8 s, 16 s ... but never more than [capMs]. */
class ReconnectPolicy(val maxAttempts: Int = 5, private val baseMs: Long = 2_000, private val capMs: Long = 30_000) {
    fun delayBeforeMs(attempt: Int): Long = if (attempt <= 1) 0 else minOf(baseMs shl (attempt - 2).coerceAtMost(20), capMs)
}

sealed interface Try<out T> {
    class Success<T>(val value: T) : Try<T>

    /** Failed, but another try may work (network still down). */
    data object Retry : Try<Nothing>

    /** Failed in a way that more tries cannot fix (wrong password, changed host key). */
    data object GiveUp : Try<Nothing>
}

class Reconnector(private val policy: ReconnectPolicy = ReconnectPolicy(), private val wait: suspend (Long) -> Unit = { delay(it) }) {
    /** Runs up to [ReconnectPolicy.maxAttempts] attempts with growing pauses; returns the result or null if given up. */
    suspend fun <T> run(report: (LinkState) -> Unit, attempt: suspend () -> Try<T>): T? {
        for (n in 1..policy.maxAttempts) {
            report(LinkState.Reconnecting(n, policy.maxAttempts))
            val pause = policy.delayBeforeMs(n)
            if (pause > 0) wait(pause)
            when (val r = attempt()) {
                is Try.Success -> return r.value
                Try.GiveUp -> return null
                Try.Retry -> Unit
            }
        }
        return null
    }
}
