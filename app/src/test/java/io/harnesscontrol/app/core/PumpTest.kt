package io.harnesscontrol.app.core

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class PumpTest {
    @Test fun aChunkTheScreenRefusesDoesNotEndTheLoop() = runBlocking {
        val ch = Channel<ByteArray>(Channel.UNLIMITED)
        listOf("a", "BOOM", "c", "d").forEach { ch.trySend(it.toByteArray()) }
        ch.close()
        val got = mutableListOf<String>()
        val r = pumpOutput(ch) { b ->
            val s = String(b)
            if (s == "BOOM") throw IllegalStateException("terminal closed")
            got += s
        }
        assertEquals(listOf("a", "c", "d"), got) // everything after the bad chunk still arrives
        assertEquals(4, r.chunks)
        assertEquals(1, r.renderErrors)
        assertEquals("IllegalStateException: terminal closed", r.firstRenderError)
        assertNull(r.endCause)
    }

    @Test fun aChannelClosedWithAnExceptionNamesIt() = runBlocking {
        val ch = Channel<ByteArray>(Channel.UNLIMITED)
        ch.trySend("x".toByteArray())
        ch.close(IOException("Connection reset"))
        val r = pumpOutput(ch) { }
        assertEquals(1, r.chunks)
        assertEquals("IOException: Connection reset", r.endCause)
    }

    @Test fun aNormalEndHasNoCause() = runBlocking {
        val ch = Channel<ByteArray>()
        ch.close()
        val r = pumpOutput(ch) { }
        assertNull(r.endCause)
        assertTrue(r.chunks == 0 && r.renderErrors == 0)
    }
}
