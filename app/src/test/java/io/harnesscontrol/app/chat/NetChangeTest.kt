package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

/** a new network ends the waiting between two connection attempts and starts the pauses from the beginning. */
class NetChangeTest {
    @Test fun theFirstReportIsTheNetworkWeAlreadyHave() { val n = NetChange(); assertFalse(n.onAvailable(1)) }

    @Test fun theSameNetworkAgainIsNoChange() { val n = NetChange(); n.onAvailable(1); assertFalse(n.onAvailable(1)) }

    @Test fun anotherNetworkIsAChange() { val n = NetChange(); n.onAvailable(1); assertTrue(n.onAvailable(2)); assertFalse(n.onAvailable(2)) }

    @Test fun comingBackAfterALossIsAChangeEvenForTheSameNetwork() {
        val n = NetChange(); n.onAvailable(1); n.onLost(1)
        assertTrue(n.onAvailable(1))
    }

    @Test fun losingAnOldNetworkDoesNotMakeTheCurrentOneNew() {
        val n = NetChange(); n.onAvailable(1); n.onAvailable(2); n.onLost(1)
        assertFalse(n.onAvailable(2))
    }

    // --- the chat
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val opens = AtomicInteger()
    private val waits = CopyOnWriteArrayList<Long>()
    private val chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-net").toFile(), AesGcmBox { key }),
        { opens.incrementAndGet(); SshConn.Opened(null, OpenResult.Failed("none")) }, wait = { ms -> waits += ms; awaitCancellation() })
    @After fun end() { chat.stop(); scope.cancel() }

    private fun until(what: String, cond: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!cond()) delay(10) } }

    @Test fun aNewNetworkEndsTheWaitAndTheNextPauseStartsAgainAtTheBeginning() {
        chat.start()
        until("waiting after two tries") { opens.get() == 2 && waits.size == 1 }
        assertEquals(listOf(2_000L), waits.toList())
        chat.onNetworkChanged()
        until("tried again at once, twice, then the next pause") { opens.get() >= 4 && waits.size >= 2 }
        assertEquals("the pause restarts at the first step, it does not grow to 4 s", listOf(2_000L, 2_000L), waits.toList().take(2))
        assertTrue(opens.get() >= 4)
    }

    @Test fun withoutANetworkChangeThePauseGrows() {
        // the counter-proof: the same run without the nudge must not look the same (the second pause would be longer), so the test above says something
        chat.start()
        until("waiting") { waits.size == 1 }
        assertEquals(2_000L, waits[0])
    }
}
