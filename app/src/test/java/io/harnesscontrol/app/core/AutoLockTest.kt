package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoLockTest {
    private class Mem : LockSettings {
        var after = LockAfter.MIN_2; var app = false; var cred = false
        override fun load() = Triple(after, app, cred)
        override fun save(after: LockAfter, lockApp: Boolean, credential: Boolean) { this.after = after; app = lockApp; cred = credential }
    }
    private var t = 0L
    private val mem = Mem()
    private fun lock() = AutoLock({ t }, mem)

    @Test fun theDefaultIsTwoMinutesAndTheVaultStartsClosed() {
        val l = lock()
        assertEquals(LockAfter.MIN_2, l.after); assertFalse(l.vaultUnlocked); assertFalse(l.appLocked)
        assertEquals(120_000L, LockAfter.MIN_2.ms)
    }

    @Test fun backAfterTheTimeCloses_backEarlierDoesNot() {
        val l = lock(); l.unlockVault()
        t = 1000; l.stopped(); t = 1000 + 119_999; l.started()
        assertTrue("still open before 2 minutes", l.vaultUnlocked)
        t += 10; l.stopped(); t += 120_000; l.started()
        assertFalse("closed at 2 minutes", l.vaultUnlocked)
    }

    @Test fun immediatelyClosesOnLeaving_neverNeverCloses() {
        val l = lock(); l.changeAfter(LockAfter.NOW); l.unlockVault(); l.stopped()
        assertFalse(l.vaultUnlocked)
        l.changeAfter(LockAfter.NEVER); l.unlockVault(); l.stopped(); t += 10_000_000; l.started()
        assertTrue(l.vaultUnlocked)
    }

    @Test fun theAppCoverFollowsTheSameClockOnlyIfSwitchedOn() {
        val l = lock(); l.unlockVault(); l.stopped(); t += 200_000; l.started()
        assertFalse(l.appLocked)
        l.changeLockApp(true); l.stopped(); t += 200_000; l.started()
        assertTrue(l.appLocked); l.unlockApp(); assertFalse(l.appLocked)
    }

    @Test fun aColdStartWithTheAppLockOnStartsLocked() {
        mem.app = true
        assertTrue(lock().appLocked)
    }

    @Test fun lockingRunsTheCleanUpsAndLocksTheVaultToo() {
        val l = lock(); var cleared = 0; l.onLock { cleared++ }
        l.unlockVault(); l.lock()
        assertFalse(l.vaultUnlocked); assertEquals(1, cleared)
    }

    @Test fun settingsAreKept() {
        val l = lock(); l.changeAfter(LockAfter.MIN_15); l.changeLockApp(true); l.changeCredential(true)
        val again = lock()
        assertEquals(LockAfter.MIN_15, again.after); assertTrue(again.lockApp); assertTrue(again.credential)
    }

    /** SharedPreferences as a plain map, made with a proxy (the Android class has no body on the JVM). */
    private fun fakePrefs(map: MutableMap<String, Any?>): android.content.SharedPreferences {
        lateinit var self: android.content.SharedPreferences
        val editor = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.content.SharedPreferences.Editor::class.java)) { e, m, a ->
            when (m.name) {
                "putString", "putBoolean" -> { map[a[0] as String] = a[1]; e }
                else -> e // apply(), commit() and the rest: nothing to do (commit would return a boolean, not used here)
            }
        } as android.content.SharedPreferences.Editor
        self = java.lang.reflect.Proxy.newProxyInstance(javaClass.classLoader, arrayOf(android.content.SharedPreferences::class.java)) { _, m, a ->
            when (m.name) {
                "getString", "getBoolean" -> map[a[0] as String] ?: a[1]
                "contains" -> map.containsKey(a[0] as String)
                "edit" -> editor
                else -> null
            }
        } as android.content.SharedPreferences
        return self
    }

    @Test fun withNothingSavedTheStoredSettingsAreTwoMinutesAndTheAppLockIsOnFromTheFactory() {
        val s = PrefsLockSettings(fakePrefs(mutableMapOf())).load()
        assertEquals(Triple(LockAfter.MIN_2, true, false), s) // on from the factory (rule: functions are on, switchable off)
    }

    @Test fun anInstallFromBeforeIsNotSwitchedOnQuietlyButAskedOnce() {
        val map = mutableMapOf<String, Any?>()
        val s = PrefsLockSettings(fakePrefs(map)) { true }
        assertEquals(false, s.load().second); assertTrue(s.askPending()); assertTrue(s.firstRun)
        s.answered()
        assertFalse(PrefsLockSettings(fakePrefs(map)) { true }.askPending())
        assertEquals("the answer is no switch-on", false, PrefsLockSettings(fakePrefs(map)) { true }.load().second)
    }

    @Test fun aNewInstallStaysNewWhenTheUserGoesOnAndSavesSomething() {
        val map = mutableMapOf<String, Any?>()
        val first = PrefsLockSettings(fakePrefs(map)) { false }
        assertTrue(first.firstRun); assertFalse(first.askPending())
        first.save(LockAfter.MIN_5, true, false)
        val again = PrefsLockSettings(fakePrefs(map)) { true } // the tour is seen by now: that must not make it an old install
        assertFalse(again.firstRun); assertFalse(again.askPending()); assertEquals(true, again.load().second)
    }

    @Test fun anInstallWithTheLockSwitchedOffByTheUserOnANewInstallStaysOff() {
        val map = mutableMapOf<String, Any?>()
        PrefsLockSettings(fakePrefs(map)) { false }.save(LockAfter.MIN_2, false, false)
        assertEquals(false, PrefsLockSettings(fakePrefs(map)) { false }.load().second)
    }

    @Test fun theStoredSettingsComeBackAsSaved() {
        val map = mutableMapOf<String, Any?>()
        PrefsLockSettings(fakePrefs(map)).save(LockAfter.SEC_30, true, true)
        assertEquals(Triple(LockAfter.SEC_30, true, true), PrefsLockSettings(fakePrefs(map)).load())
        map["lock_after"] = "NONSENSE"
        assertEquals(LockAfter.MIN_2, PrefsLockSettings(fakePrefs(map)).load().first)
    }

    @Test fun startedWithoutStoppedDoesNothing() {
        val l = lock(); l.unlockVault(); t += 10_000_000; l.started()
        assertTrue(l.vaultUnlocked)
    }

    @Test fun theFourChoicesOtherThanNowAndNeverAreThirtySecondsTwoFiveAndFifteenMinutes() {
        assertEquals(listOf(0L, 30_000L, 120_000L, 300_000L, 900_000L, -1L), LockAfter.entries.map { it.ms })
    }

    @Test fun switchingTheAppLockOffUncoversTheApp() {
        val l = lock(); l.changeLockApp(true); l.lock(); assertTrue(l.appLocked)
        l.changeLockApp(false); assertFalse(l.appLocked)
    }

    @Test fun aSecondStartedWithoutStoppedDoesNotCloseAgain() {
        val l = lock(); l.stopped(); t += 200_000; l.started(); assertFalse(l.vaultUnlocked)
        l.unlockVault(); l.started()
        assertTrue(l.vaultUnlocked)
    }

    @Test fun aSuccessThroughTryUnlockStartsTheFailedCountAgain() = runBlocking {
        val l = lock()
        repeat(4) { l.tryUnlock(false) { false } }; l.tryUnlock(false) { true }; repeat(4) { l.tryUnlock(false) { false } }
        assertEquals(0L, l.guard.waitMs())
    }
}
