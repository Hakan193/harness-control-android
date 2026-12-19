package io.harnesscontrol.app.core

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** How long the app may be out of sight before the lock closes. [ms] is -1 for "never". */
enum class LockAfter(val ms: Long) { NOW(0), SEC_30(30_000), MIN_2(120_000), MIN_5(300_000), MIN_15(900_000), NEVER(-1) }

interface LockSettings {
    /** (after, lock the whole app, screen lock as a fallback) */
    fun load(): Triple<LockAfter, Boolean, Boolean>
    fun save(after: LockAfter, lockApp: Boolean, credential: Boolean)

    /** the question "switch the app lock on?" is due (an install from before the lock was on by default, not answered yet). */
    fun askPending(): Boolean = false
    fun answered() {}

    /** The very first start of a new install: nothing to protect yet, so the cover does not close at once. */
    val firstRun: Boolean get() = false
}

/**
 * [existing] says whether this phone had the app before this version (the tour was seen, or servers exist): asked once, on the first load; the answer is kept as "lock_origin" so that it does not change when the user goes on.
 * The app lock is on from the factory on a new install; an old install is asked once (see [LockPolicy]).
 */
class PrefsLockSettings(private val prefs: SharedPreferences, existing: () -> Boolean = { false }) : LockSettings {
    override val firstRun = prefs.getString("lock_origin", null) == null
    private val oldInstall: Boolean = if (firstRun) (existing() || prefs.contains("lock_app") || prefs.contains("lock_after")).also { prefs.edit().putString("lock_origin", if (it) "old" else "new").apply() } else prefs.getString("lock_origin", null) == "old"
    private val start = LockPolicy.initial(if (prefs.contains("lock_app")) prefs.getBoolean("lock_app", false) else null, oldInstall, prefs.getBoolean("lock_asked", false))

    override fun load() = Triple(
        prefs.getString("lock_after", null)?.let { n -> LockAfter.entries.firstOrNull { it.name == n } } ?: LockAfter.MIN_2,
        if (prefs.contains("lock_app")) prefs.getBoolean("lock_app", false) else start.lockApp,
        prefs.getBoolean("lock_credential", false),
    )

    override fun save(after: LockAfter, lockApp: Boolean, credential: Boolean) {
        prefs.edit().putString("lock_after", after.name).putBoolean("lock_app", lockApp).putBoolean("lock_credential", credential).apply()
    }

    override fun askPending() = start.ask
    override fun answered() { prefs.edit().putBoolean("lock_asked", true).apply() }
}

/**
 * The auto lock: the vault closes (and, if the user wants, a cover hides the whole app) when the app has been out of sight for [after].
 * Connections and sessions are not touched: they run on, only the way to the secrets is shut. The process starts locked: nothing stays open across a restart.
 * [clock] must go on while the phone sleeps (SystemClock.elapsedRealtime).
 */
class AutoLock(private val clock: () -> Long, private val store: LockSettings, val guard: UnlockGuard = UnlockGuard(clock, object : TryStore {
    private var f = 0; private var u = 0L
    override fun load() = f to u
    override fun save(fails: Int, until: Long) { f = fails; u = until }
})) {
    private val initial = store.load()
    var after by mutableStateOf(initial.first)
        private set
    var lockApp by mutableStateOf(initial.second)
        private set

    /** Allow the screen lock (PIN, pattern) instead of the fingerprint when the vault or the cover is opened. Off unless the user switches it on. */
    var credential by mutableStateOf(initial.third)
        private set
    var vaultUnlocked by mutableStateOf(false)
        private set
    var appLocked by mutableStateOf(initial.second && !store.firstRun)
        private set

    private var since: Long? = null
    private val lockers = mutableListOf<() -> Unit>()

    private fun save() = store.save(after, lockApp, credential)

    fun changeAfter(a: LockAfter) { after = a; save() }
    fun changeLockApp(b: Boolean) { lockApp = b; if (!b) appLocked = false; save() }
    fun changeCredential(b: Boolean) { credential = b; save() }

    var askPending by mutableStateOf(store.askPending())
        private set

    /** The question was answered (either way): it is never asked again. */
    fun answerAsk() { askPending = false; store.answered() }

    /** Switches the cover on if the phone has a way to open it (see [LockPolicy.coverWay]); false and nothing changed otherwise: the caller leads to the screen lock setup. */
    fun tryEnableApp(way: CoverWay): Boolean {
        if (way == CoverWay.NO_METHOD) return false
        if (way == CoverWay.ALLOW_SCREEN_LOCK) changeCredential(true)
        changeLockApp(true)
        return true
    }

    /** Called when something should be wiped as soon as the lock closes (the clipboard). */
    fun onLock(r: () -> Unit) { lockers += r }

    /** The app left the screen. */
    fun stopped() {
        since = clock()
        if (after == LockAfter.NOW) lock()
    }

    /** The app is back: close the lock if it was away long enough. */
    fun started() {
        val s = since ?: return
        since = null
        if (after != LockAfter.NEVER && clock() - s >= after.ms) lock()
    }

    fun lock() {
        vaultUnlocked = false
        if (lockApp) appLocked = true
        lockers.forEach { it() }
    }

    /**
     * Opens the vault ([forApp] false) or the app cover ([forApp] true) if [confirm] (the fingerprint check) says yes. While [guard] is shut, [confirm] is not even called.
     */
    suspend fun tryUnlock(forApp: Boolean, confirm: suspend () -> Boolean): Boolean {
        if (guard.waitMs() > 0) return false
        val ok = confirm()
        if (ok) { guard.succeeded(); if (forApp) unlockApp() else unlockVault() } else guard.failed()
        return ok
    }

    fun unlockVault() { vaultUnlocked = true }
    fun unlockApp() { appLocked = false }
}
