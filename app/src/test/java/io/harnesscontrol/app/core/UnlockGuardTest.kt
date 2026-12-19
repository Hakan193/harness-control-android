package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockGuardTest {
    private class Mem : TryStore {
        var fails = 0; var until = 0L
        override fun load() = fails to until
        override fun save(fails: Int, until: Long) { this.fails = fails; this.until = until }
    }
    private class NoSettings : LockSettings {
        override fun load() = Triple(LockAfter.MIN_2, false, false)
        override fun save(after: LockAfter, lockApp: Boolean, credential: Boolean) {}
    }
    private var t = 1_000_000L
    private val mem = Mem()
    private fun guard() = UnlockGuard({ t }, mem)
    private fun lock(g: UnlockGuard = guard()) = AutoLock({ t }, NoSettings(), g)

    @Test fun fourFailuresDoNotShut_theFifthDoes() {
        val g = guard()
        repeat(4) { g.failed() }
        assertEquals(0L, g.waitMs()); assertFalse(g.shut)
        g.failed()
        assertEquals(UnlockGuard.WAIT_MS, g.waitMs()); assertTrue(g.shut)
    }

    @Test fun aSuccessInBetweenStartsTheCountAgain() {
        val g = guard()
        repeat(4) { g.failed() }; g.succeeded(); repeat(4) { g.failed() }
        assertEquals(0L, g.waitMs())
    }

    @Test fun theWaitEndsAndFiveMoreTriesAreAllowed() {
        val g = guard(); repeat(5) { g.failed() }
        t += UnlockGuard.WAIT_MS - 1; assertEquals(1L, g.waitMs())
        t += 1; assertEquals(0L, g.waitMs()); assertFalse(g.shut)
        repeat(4) { g.failed() }; assertEquals(0L, g.waitMs())
    }

    @Test fun killingTheAppDoesNotResetTheCount() {
        repeat(5) { guard().failed() }
        assertTrue("restart keeps the wait", guard().waitMs() > 0)
        val g2 = UnlockGuard({ t }, Mem().also { it.fails = 3 }); g2.failed(); g2.failed()
        assertTrue("count from the store goes on", g2.waitMs() > 0)
    }

    @Test fun aClockSetBackCannotStretchTheWait() {
        val g = guard(); repeat(5) { g.failed() }
        t -= 10 * UnlockGuard.WAIT_MS
        assertEquals(UnlockGuard.WAIT_MS, g.waitMs())
    }

    @Test fun whileShutTheLockDoesNotEvenAskTheFingerprint() = runBlocking {
        val l = lock(); var asked = 0
        repeat(5) { assertFalse(l.tryUnlock(false) { asked++; false }) }
        assertEquals(5, asked)
        assertFalse(l.tryUnlock(false) { asked++; true })
        assertEquals("not asked while shut", 5, asked); assertFalse(l.vaultUnlocked)
        t += UnlockGuard.WAIT_MS
        assertTrue(l.tryUnlock(false) { true }); assertTrue(l.vaultUnlocked)
    }

    @Test fun theAppCoverIsShutByTheSameCount() = runBlocking {
        val l = AutoLock({ t }, object : LockSettings {
            override fun load() = Triple(LockAfter.MIN_2, true, false)
            override fun save(after: LockAfter, lockApp: Boolean, credential: Boolean) {}
        }, guard())
        assertTrue(l.appLocked)
        repeat(5) { l.tryUnlock(true) { false } }
        assertFalse(l.tryUnlock(true) { true }); assertTrue(l.appLocked)
    }

    @Test fun theWaitIsExactlyFiveMinutesAfterFiveTries() {
        assertEquals(300_000L, UnlockGuard.WAIT_MS); assertEquals(5, UnlockGuard.MAX_TRIES)
        val g = guard(); repeat(5) { g.failed() }
        assertEquals(300_000L, g.waitMs())
    }
}
