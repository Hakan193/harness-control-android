package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** the app lock is on from the factory, asks once on an old install, and never locks the user out. */
class LockPolicyTest {
    private fun d(stored: Boolean?, existing: Boolean, asked: Boolean) = LockPolicy.initial(stored, existing, asked)

    @Test fun aNewInstallStartsWithTheLockOnAndAsksNothing() {
        val x = d(null, existing = false, asked = false)
        assertTrue(x.lockApp); assertFalse(x.ask)
    }

    @Test fun aNewInstallWhereTheUserSwitchedItOffStaysOff() {
        val x = d(false, existing = false, asked = false)
        assertFalse(x.lockApp); assertFalse(x.ask)
    }

    @Test fun anOldInstallIsNeverSwitchedOnQuietlyButAskedOnce() {
        for (stored in listOf(null, false)) {
            val x = d(stored, existing = true, asked = false)
            assertFalse("not on by itself", x.lockApp); assertTrue("asked", x.ask)
        }
    }

    @Test fun afterTheAnswerTheQuestionNeverComesAgain() {
        val x = d(false, existing = true, asked = true)
        assertFalse(x.lockApp); assertFalse(x.ask)
    }

    @Test fun anOldInstallWithTheLockOnKeepsItAndIsNotAsked() {
        val x = d(true, existing = true, asked = false)
        assertTrue(x.lockApp); assertFalse(x.ask)
    }

    // --- never locked out
    @Test fun withAFingerprintTheCoverCanBeUsed() = assertEquals(CoverWay.READY, LockPolicy.coverWay(biometric = true, credentialAllowed = false, credentialAvailable = false))

    @Test fun withTheScreenLockAllowedTheCoverCanBeUsed() = assertEquals(CoverWay.READY, LockPolicy.coverWay(biometric = false, credentialAllowed = true, credentialAvailable = true))

    @Test fun aPhoneWithOnlyAScreenLockThatIsNotAllowedYetGetsItAllowed() = assertEquals(CoverWay.ALLOW_SCREEN_LOCK, LockPolicy.coverWay(biometric = false, credentialAllowed = false, credentialAvailable = true))

    @Test fun aPhoneWithNothingHasNoWayAndTheCoverMustNotClose() {
        assertEquals(CoverWay.NO_METHOD, LockPolicy.coverWay(biometric = false, credentialAllowed = false, credentialAvailable = false))
        assertEquals(CoverWay.NO_METHOD, LockPolicy.coverWay(biometric = false, credentialAllowed = true, credentialAvailable = false))
    }

    // --- the lock itself
    private class Mem(var app: Boolean = false, var ask: Boolean = false, override val firstRun: Boolean = false) : LockSettings {
        var answered = false
        override fun load() = Triple(LockAfter.MIN_2, app, false)
        override fun save(after: LockAfter, lockApp: Boolean, credential: Boolean) { app = lockApp }
        override fun askPending() = ask && !answered
        override fun answered() { answered = true }
    }

    @Test fun switchingTheCoverOnWithoutAnyWayChangesNothing() {
        val m = Mem(); val l = AutoLock({ 0 }, m)
        assertFalse(l.tryEnableApp(CoverWay.NO_METHOD))
        assertFalse(l.lockApp); assertFalse(m.app)
    }

    @Test fun switchingTheCoverOnWithAWayWorksAndAllowsTheScreenLockWhereNeeded() {
        val l = AutoLock({ 0 }, Mem())
        assertTrue(l.tryEnableApp(CoverWay.ALLOW_SCREEN_LOCK))
        assertTrue(l.lockApp); assertTrue("the screen lock is the way", l.credential)
        val k = AutoLock({ 0 }, Mem()); assertTrue(k.tryEnableApp(CoverWay.READY)); assertTrue(k.lockApp); assertFalse(k.credential)
    }

    @Test fun theQuestionIsShownOnceAndAnswering_NotNow_KeepsTheLockOffForGood() {
        val m = Mem(ask = true); val l = AutoLock({ 0 }, m)
        assertTrue(l.askPending); l.answerAsk()
        assertFalse(l.askPending); assertTrue(m.answered); assertFalse(l.lockApp)
        assertFalse(AutoLock({ 0 }, m).askPending) // the next start
    }

    @Test fun theVeryFirstStartDoesNotCloseTheCoverButTheNextOneDoes() {
        assertFalse(AutoLock({ 0 }, Mem(app = true, firstRun = true)).appLocked)
        assertTrue(AutoLock({ 0 }, Mem(app = true, firstRun = false)).appLocked)
    }
}
