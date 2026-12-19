package io.harnesscontrol.app.core

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

interface TryStore {
    /** (failed tries in a row, the wall-clock time until which unlocking is shut; 0 = not shut) */
    fun load(): Pair<Int, Long>
    fun save(fails: Int, until: Long)
}

class PrefsTryStore(private val prefs: SharedPreferences) : TryStore {
    override fun load() = prefs.getInt("tries_failed", 0) to prefs.getLong("tries_until", 0L)
    override fun save(fails: Int, until: Long) { prefs.edit().putInt("tries_failed", fails).putLong("tries_until", until).apply() }
}

/**
 * "After 5 failed tries everything is shut", as far as the app can see it: five tries in a row to open the vault or the app cover that were cancelled
 * or failed shut both for [WAIT_MS]. The count and the end of the wait are kept on the phone, so killing the app does not reset them. The phone's own screen lock
 * counts its wrong tries itself; this does not replace that. [clock] is wall-clock time (it must survive a restart of the app).
 */
class UnlockGuard(private val clock: () -> Long, private val store: TryStore) {
    private var fails = store.load().first
    private var until = store.load().second

    /** For the screens: true while shut (set when a try fails, refreshed by [waitMs]). */
    var shut by mutableStateOf(until != 0L)
        private set

    /** Milliseconds left until the next try is allowed; 0 = a try may be made. */
    fun waitMs(): Long {
        val now = clock()
        if (until != 0L && now >= until) { fails = 0; until = 0; store.save(0, 0) }
        shut = until != 0L
        return if (until == 0L) 0 else minOf(until - now, WAIT_MS) // a clock set back cannot stretch the wait
    }

    fun failed() {
        fails++
        if (fails >= MAX_TRIES) until = clock() + WAIT_MS
        store.save(fails, until)
        waitMs()
    }

    fun succeeded() { fails = 0; until = 0; store.save(0, 0); shut = false }

    companion object {
        const val MAX_TRIES = 5
        const val WAIT_MS = 5 * 60_000L
    }
}
