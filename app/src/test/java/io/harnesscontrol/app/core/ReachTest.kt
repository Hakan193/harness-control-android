package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ServerSocket

class ReachTest {
    private fun server(alt: String? = null, altPort: Int = 22) = Server("i", "n", "home.example", 22, "u", null, altHost = alt, altPort = altPort)

    @Test fun anOpenPortIsReachableAClosedOneIsNot() = runBlocking {
        val open = ServerSocket(0)
        val port = open.localPort
        assertTrue(tcpProbe(Endpoint("127.0.0.1", port), 1000))
        open.close()
        assertFalse(tcpProbe(Endpoint("127.0.0.1", port), 1000)) // same port, nothing listens any more
    }

    @Test fun endpointsAreMainThenSecond() {
        assertEquals(listOf(Endpoint("home.example", 22)), server().endpoints())
        assertEquals(listOf(Endpoint("home.example", 22), Endpoint("road.example", 22022)), server("road.example", 22022).endpoints())
        assertEquals(1, server("  ").endpoints().size) // a blank second address is no address
    }

    @Test fun theMainAddressWinsIfBothAnswer() = runBlocking {
        assertEquals(Endpoint("home.example", 22), pickReachable(server("road.example", 22022)) { true })
    }

    @Test fun theSecondAddressIsTakenWhenOnlyItAnswers() = runBlocking {
        assertEquals(Endpoint("road.example", 22022), pickReachable(server("road.example", 22022)) { it.host == "road.example" })
    }

    @Test fun nobodyAnsweringGivesNull() = runBlocking {
        assertNull(pickReachable(server("road.example")) { false })
    }
}
