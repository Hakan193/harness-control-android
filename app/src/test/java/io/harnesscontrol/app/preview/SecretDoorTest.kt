package io.harnesscontrol.app.preview

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList

/** The door against a stand-in for the server side: what is let through, what is dropped, what the server gets to see. */
class SecretDoorTest {
    private val opened = CopyOnWriteArrayList<Int>()
    private val seenByServer = CopyOnWriteArrayList<String>()
    private var proxy: SecretDoor? = null

    private fun start(answer: String = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nhi"): SecretDoor {
        val p = SecretDoor(8765) { port ->
            opened += port
            object : RemoteStream {
                var sent = false
                override suspend fun read(): ByteArray? = if (sent) null else { sent = true; answer.toByteArray() }
                override suspend fun write(data: ByteArray) { seenByServer += String(data, Charsets.ISO_8859_1) }
                override suspend fun close() {}
            }
        }
        proxy = p
        return p
    }

    @After fun stop() { proxy?.close() }

    private fun ask(p: SecretDoor, host: String): String = Socket("127.0.0.1", p.port).use { s ->
        s.soTimeout = 5000
        s.getOutputStream().write("GET /a HTTP/1.1\r\nHost: $host\r\nAccept: */*\r\n\r\n".toByteArray())
        String(s.getInputStream().readBytes())
    }

    @Test fun withTheSecretHostTheAnswerOfTheServerComesBack() {
        val p = start()
        assertTrue(ask(p, previewHost(p.token, p.port)).endsWith("hi"))
        assertEquals(listOf(8765), opened.toList())
        assertTrue(seenByServer.single().startsWith("GET /a HTTP/1.1\r\nHost: localhost:8765\r\n"))
        assertFalse(seenByServer.single().contains(p.token))
    }

    @Test fun withoutTheSecretNothingReachesTheServer() {
        val p = start()
        for (host in listOf("127.0.0.1:${p.port}", "localhost:${p.port}", "wrong.localhost:${p.port}", p.token + ".localhost", "${p.token}.example.org:${p.port}")) assertEquals("dropped for host $host", "", ask(p, host))
        Socket("127.0.0.1", p.port).use { s -> s.getOutputStream().write("GET / HTTP/1.1\r\n\r\n".toByteArray()); s.shutdownOutput(); assertEquals("", String(s.getInputStream().readBytes())) } // no Host at all
        assertTrue("the server side was never opened", opened.isEmpty())
        assertTrue(seenByServer.isEmpty())
        assertEquals(6, p.refused)
    }

    @Test fun onlyTheLoopbackAddressListensAndTheSecretDiffersEachTime() {
        val a = start(); val b = SecretDoor(1) { null }
        try {
            assertNotEquals(a.token, b.token); assertEquals(32, a.token.length)
            assertTrue(a.origin.startsWith("http://${a.token}.localhost:"))
        } finally { b.close() }
    }

    @Test fun theDoorIsNotReachableFromOtherAddressesOfThePhone() {
        val p = start()
        val others = java.net.NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }.filter { it is java.net.Inet4Address && !it.isLoopbackAddress }
        org.junit.Assume.assumeTrue("no network address besides loopback on this machine", others.isNotEmpty())
        for (a in others) try { Socket(a, p.port).use { }; assertTrue("door reachable on $a", false) } catch (_: java.io.IOException) { }
    }

    @Test fun aServerThatDoesNotAnswerGivesABadGatewayNotAHang() {
        val p = SecretDoor(9) { null }
        proxy = p
        assertTrue(ask(p, previewHost(p.token, p.port)).startsWith("HTTP/1.1 502"))
    }

    @Test fun closedDoorRefusesEveryone() {
        val p = start(); val port = p.port
        p.close()
        try { Socket("127.0.0.1", port).use { }; assertTrue("door still open", false) } catch (_: java.io.IOException) { }
    }
}
