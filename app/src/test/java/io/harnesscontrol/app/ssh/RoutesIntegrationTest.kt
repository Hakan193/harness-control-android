package io.harnesscontrol.app.ssh

import io.harnesscontrol.app.core.Endpoint
import io.harnesscontrol.app.core.HostKeyPolicy
import io.harnesscontrol.app.core.HostKeyQuestion
import io.harnesscontrol.app.core.KnownHosts
import io.harnesscontrol.app.core.KnownKey
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.endpoints
import io.harnesscontrol.app.core.tcpProbe
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket

/**
 * Several ways against the throwaway SSH server: one dead address, one live, the same server a second time under another name.
 * Skipped unless HC_TEST_HOST, HC_TEST_PORT, HC_TEST_USER, HC_TEST_PW and HC_TEST_KEYDIR are set (as in [SshLinkIntegrationTest]).
 */
class RoutesIntegrationTest {
    @get:Rule val tmp = TemporaryFolder()
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()

    @Before fun requireServer() = assumeTrue("no test server configured", host != null && System.getenv("HC_TEST_KEYDIR") != null)

    private fun deadPort() = ServerSocket(0).use { it.localPort }
    private class Asker { val asked = mutableListOf<HostKeyQuestion>(); suspend fun ask(q: HostKeyQuestion): Boolean { asked += q; return true } }

    private suspend fun connect(e: Endpoint, h: KnownHosts, a: Asker): OpenResult {
        val r = SshLink.open(e.host, e.port, user, Auth.Password(pw), HostKeyPolicy(h, e.host, e.port, a::ask))
        (r as? OpenResult.Ok)?.link?.close()
        return r
    }

    @Test fun deadFirstLiveSecondThenTheLiveOneFirstAndTheSameKeyOnTheOtherName() = runBlocking {
        val live = Endpoint(host!!, port); val alias = Endpoint(if (host == "127.0.0.1") "localhost" else "127.0.0.1", port)
        val s = Server("s1", "n", "127.0.0.1", deadPort(), user, null, routes = listOf(live, alias))
        val mem = RouteMemory(File(tmp.root, "last.json"))
        val t0 = System.nanoTime()
        assertEquals(live, pickRoute(s, mem) { tcpProbe(it, ROUTE_TIMEOUT_MS) })
        println("ROUTES: dead first, live second picked in ${(System.nanoTime() - t0) / 1_000_000} ms")
        val tried = mutableListOf<Endpoint>()
        assertEquals(live, pickRoute(s, mem) { tried += it; tcpProbe(it, ROUTE_TIMEOUT_MS) })
        assertEquals(listOf(live), tried) // the last good way first, the dead one is not tried again

        val h = KnownHosts(File(tmp.root, "known.json")).also { it.routeGroups = { listOf(s.endpoints()) } }
        val a = Asker()
        assertTrue(connect(live, h, a) is OpenResult.Ok)
        assertEquals(1, a.asked.size) // the first contact asks once
        assertTrue(connect(alias, h, a) is OpenResult.Ok) // the same key under the other name: no question
        assertEquals(1, a.asked.size)
        assertEquals(h.entries(live.host, live.port), h.entries(alias.host, alias.port))
    }

    @Test fun aDifferentKeyKnownOnAnotherWayStopsTheConnection() = runBlocking {
        val live = Endpoint(host!!, port); val alias = Endpoint(if (host == "127.0.0.1") "localhost" else "127.0.0.1", port)
        val h = KnownHosts(File(tmp.root, "known.json")).also { it.routeGroups = { listOf(listOf(Endpoint("other.example", 22), alias, live)) } }
        h.trust("other.example", 22, KnownKey("ssh-ed25519", "SHA256:notThisServer"), false)
        val a = Asker()
        val r = connect(live, h, a)
        assertFalse("must not connect, got $r", r is OpenResult.Ok)
        assertTrue(a.asked.single() is HostKeyQuestion.RouteMismatch)
        assertTrue(h.entries(live.host, live.port).isEmpty())
    }
}
