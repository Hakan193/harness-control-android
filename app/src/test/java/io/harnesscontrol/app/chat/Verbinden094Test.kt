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
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

/** 0.9.4: after a long time away the chat must connect again by itself ("connect now": back in front, new network, tap on "disconnected"), and never stay on "disconnected". */
class Verbinden094Test {
    // --- what to do with the connection of one server
    private fun d(exists: Boolean = true, active: Boolean = true, closed: Boolean = false, wasOn: Boolean = true, silent: Boolean = true, manual: Boolean = false) =
        ChatReconnect.decide(exists, active, closed, wasOn, silent, manual)

    @Test fun aRunningLoopIsNudgedNotRestarted() = assertEquals(ChatAction.NUDGE, d())

    @Test fun aLoopThatEndedStartsAgain() = assertEquals(ChatAction.RESTART, d(active = false))

    @Test fun aRefusedLoginOnlyTriesAgainOnATap() {
        assertEquals(ChatAction.NOTHING, d(active = false, closed = true))
        assertEquals(ChatAction.RESTART, d(active = false, closed = true, manual = true))
    }

    @Test fun afterTheSystemEndedTheProcessAChatThatWasOnConnectsAgainWhenTheLoginNeedsNoTyping() {
        assertEquals(ChatAction.START, d(exists = false, active = false))
        assertEquals("a password is typed by the user, not by the app on its own", ChatAction.NOTHING, d(exists = false, active = false, silent = false))
        assertEquals("a chat the user switched off stays off", ChatAction.NOTHING, d(exists = false, active = false, wasOn = false))
        assertEquals("but a tap always starts it", ChatAction.START, d(exists = false, active = false, wasOn = false, silent = false, manual = true))
    }

    // --- the connection object
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val opens = AtomicInteger()
    private val waits = CopyOnWriteArrayList<Long>()
    private val chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-v094").toFile(), AesGcmBox { key }),
        { opens.incrementAndGet(); SshConn.Opened(null, OpenResult.Failed("none")) }, wait = { ms -> waits += ms; awaitCancellation() })
    @After fun end() { chat.stop(); scope.cancel() }

    private fun until(what: String, cond: () -> Boolean) = runBlocking { withTimeout(5_000) { while (!cond()) delay(10) } }

    @Test fun connectNowEndsTheWaitAtOnce() {
        chat.start()
        until("waiting after two tries") { opens.get() == 2 && waits.size == 1 }
        assertTrue(chat.reconnectNow())
        until("tried again at once") { opens.get() >= 4 }
    }

    @Test fun connectNowOnAnEndedLoopSaysSoSoThatTheCallerStartsANewOne() {
        assertFalse("never started", chat.reconnectNow())
        chat.start(); until("running") { opens.get() >= 1 }
        chat.stop(); until("ended") { !chat.active }
        assertFalse(chat.reconnectNow())
    }

    // --- where it is wired (source lines): back in front, new network, tap on "disconnected"
    private fun src(rel: String) = File("src/main/java/io/harnesscontrol/app/$rel").readText()

    @Test fun theWiresAreThere() {
        assertTrue(src("MainActivity.kt").substringAfter("override fun onResume()").substringBefore("override fun onStart").contains("vm.reconnectChats()"))
        assertTrue(src("ui/AppViewModel.kt").contains("NetWatch.start(app) { ChatHub.onNetworkChanged(); viewModelScope.launch { reconnectChats() } }"))
        assertTrue(src("ui/ChatScreens.kt").contains("if (showLinkBanner) Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().clickable { vm.server(ref.serverId)?.let { vm.reconnectChats(it) } })"))
    }
}
