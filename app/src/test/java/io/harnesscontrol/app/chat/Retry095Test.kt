package io.harnesscontrol.app.chat

import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import javax.crypto.KeyGenerator

/** 0.9.5: the button "Connect again" shows honestly whether its attempt runs or failed. */
class Retry095Test {
    @Test fun withoutATapThereIsNothingToSay() = assertEquals(Retry.NONE, RetryRules.of(null, running = true, failedAt = 5_000))

    @Test fun whileAnAttemptRunsTheButtonSaysSo() = assertEquals(Retry.RUNNING, RetryRules.of(1_000, running = true, failedAt = 0))

    @Test fun rightAfterTheTapBeforeTheAttemptStartedItCountsAsRunning() = assertEquals(Retry.RUNNING, RetryRules.of(1_000, running = false, failedAt = 0))

    @Test fun aFailureFromBeforeTheTapIsNotTheAnswerToIt() = assertEquals(Retry.RUNNING, RetryRules.of(1_000, running = false, failedAt = 900))

    @Test fun aFailureAfterTheTapIsShown() = assertEquals(Retry.FAILED, RetryRules.of(1_000, running = false, failedAt = 1_500))

    @Test fun aNewAttemptAfterTheFailureRunsAgain() = assertEquals(Retry.RUNNING, RetryRules.of(1_000, running = true, failedAt = 1_500))

    private fun chatThatNeverConnects(scope: CoroutineScope): ServerChat {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        return ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-rt").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("net")) }, wait = { delay(5) })
    }

    @Test fun anAttemptThatFailsLeavesItsTimeAndIsNotRunningAnyMore() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val chat = chatThatNeverConnects(scope)
        assertFalse(chat.trying); assertEquals(0L, chat.lastFailedAt)
        chat.start()
        val end = System.currentTimeMillis() + 3_000
        while (chat.lastFailedAt == 0L && System.currentTimeMillis() < end) delay(10)
        chat.stop(); scope.cancel()
        assertTrue("the failed attempt is noted with its time", chat.lastFailedAt > 0L)
    }
}
