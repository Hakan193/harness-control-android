package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReconnectTest {
    @Test fun backoffDoublesFromTwoSecondsAndIsCapped() {
        val p = ReconnectPolicy()
        assertEquals(listOf(0L, 2_000L, 4_000L, 8_000L, 16_000L), (1..5).map { p.delayBeforeMs(it) })
        assertEquals(30_000L, p.delayBeforeMs(6)) // 32 s would be next, the cap holds
        assertEquals(30_000L, p.delayBeforeMs(500)) // no overflow
    }

    @Test fun succeedsOnTheThirdTryAndReportsEveryAttemptWithPauses() = runBlocking {
        val states = mutableListOf<LinkState>()
        val pauses = mutableListOf<Long>()
        var calls = 0
        val got = Reconnector(wait = { pauses += it }).run(states::add) { if (++calls < 3) Try.Retry else Try.Success("link") }
        assertEquals("link", got)
        assertEquals(listOf(LinkState.Reconnecting(1, 5), LinkState.Reconnecting(2, 5), LinkState.Reconnecting(3, 5)), states)
        assertEquals(listOf(2_000L, 4_000L), pauses)
    }

    @Test fun givesUpAfterFiveAttemptsAndWaitsFourTimes() = runBlocking {
        val pauses = mutableListOf<Long>()
        var calls = 0
        val got = Reconnector(wait = { pauses += it }).run({}) { calls++; Try.Retry }
        assertNull(got)
        assertEquals(5, calls)
        assertEquals(30_000L, pauses.sum()) // 2 + 4 + 8 + 16 s
    }

    @Test fun aWrongPasswordIsNotRetried() = runBlocking {
        var calls = 0
        assertNull(Reconnector(wait = {}).run({}) { calls++; Try.GiveUp })
        assertEquals(1, calls)
    }
}
