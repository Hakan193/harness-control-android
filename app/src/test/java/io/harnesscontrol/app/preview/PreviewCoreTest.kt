package io.harnesscontrol.app.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreviewCoreTest {
    /** Real output of `ss -ltnp` on the test server (Debian 13). */
    private val ss = """State  Recv-Q Send-Q Local Address:Port Peer Address:PortProcess                            
LISTEN 0      5          127.0.0.1:8765      0.0.0.0:*    users:(("python3",pid=15371,fd=3))
LISTEN 0      5          127.0.0.1:7437      0.0.0.0:*    users:(("python3",pid=6746,fd=3)) 
LISTEN 0      128          0.0.0.0:22        0.0.0.0:*                                      
LISTEN 0      128             [::]:22           [::]:*                                      
LISTEN 0      511                *:5173            *:*    users:(("node",pid=77,fd=19))
LISTEN 0      128            [::1]:3000         [::]:*    users:(("node",pid=78,fd=20))
LISTEN 0      4096      192.168.1.5:9000      0.0.0.0:*    users:(("nginx",pid=1,fd=6))
LISTEN 0      128        127.0.0.54:53        0.0.0.0:*
"""

    @Test fun onlyOwnProcessesOnThisServerAreListed() {
        assertEquals(listOf(Listening(3000, "node"), Listening(5173, "node"), Listening(7437, "python3"), Listening(8765, "python3")), parseListening(ss))
    }

    @Test fun otherPeoplesAndNetworkFacingSocketsAreLeftOut() {
        val ports = parseListening(ss).map { it.port }
        assertFalse(22 in ports) // no process shown: not ours
        assertFalse(9000 in ports) // bound to a network address, not to the server itself
        assertFalse(53 in ports)
    }

    @Test fun garbageGivesNothing() {
        assertTrue(parseListening("").isEmpty()); assertTrue(parseListening("ss: command not found").isEmpty())
    }

    @Test fun sameWebServerOnTwoAddressesIsOnePort() {
        val two = "LISTEN 0 5 127.0.0.1:8000 0.0.0.0:* users:((\"x\",pid=1,fd=1))\nLISTEN 0 5 [::1]:8000 [::]:* users:((\"x\",pid=1,fd=2))"
        assertEquals(1, parseListening(two).size)
    }

    private val req = "GET /logo.svg HTTP/1.1\r\nHost: abc123.localhost:41000\r\nUser-Agent: x\r\nConnection: keep-alive\r\nAccept: */*\r\n\r\n"

    @Test fun headEndFindsTheBlankLineOnly() {
        val b = req.toByteArray()
        assertEquals(b.size, headEnd(b, b.size))
        assertEquals(-1, headEnd(b, b.size - 1))
        assertEquals(-1, headEnd("GET / HTTP/1.1\r\nHost: a\r\n".toByteArray(), 25))
    }

    @Test fun hostIsReadCaseInsensitively() {
        assertEquals("abc123.localhost:41000", hostHeader(req))
        assertEquals("a:1", hostHeader("GET / HTTP/1.1\r\nhOsT:   a:1 \r\n\r\n"))
        assertNull(hostHeader("GET / HTTP/1.1\r\nUser-Agent: x\r\n\r\n"))
    }

    @Test fun serverGetsItsOwnHostAndTheConnectionEndsAfterTheAnswer() {
        val out = forwardHead(req, "localhost:8765")
        assertEquals("GET /logo.svg HTTP/1.1\r\nHost: localhost:8765\r\nUser-Agent: x\r\nAccept: */*\r\nConnection: close\r\n\r\n", out)
        assertFalse(out.contains("abc123")) // the secret never reaches the server
    }

    @Test fun anUpgradeRequestKeepsItsConnection() {
        val ws = "GET /ws HTTP/1.1\r\nHost: abc123.localhost:41000\r\nConnection: Upgrade\r\nUpgrade: websocket\r\n\r\n"
        val out = forwardHead(ws, "localhost:8765")
        assertTrue(out.contains("Connection: Upgrade")); assertTrue(out.contains("Upgrade: websocket")); assertFalse(out.contains("Connection: close"))
        assertTrue(out.contains("Host: localhost:8765"))
    }

    @Test fun aRequestWithoutHostGetsOne() {
        assertTrue(forwardHead("GET / HTTP/1.0\r\n\r\n", "localhost:1").contains("Host: localhost:1\r\n"))
    }

    @Test fun theSecretHostIsTheTokenUnderLocalhost() = assertEquals("abc.localhost:5", previewHost("abc", 5))
}
