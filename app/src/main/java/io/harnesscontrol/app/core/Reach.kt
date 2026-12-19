package io.harnesscontrol.app.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.Socket

data class Endpoint(val host: String, val port: Int)

/** The addresses of a server in order of preference: the main one, then the optional second one, then the further routes (see ssh/Routes.kt). */
fun Server.endpoints(): List<Endpoint> = (listOfNotNull(Endpoint(host, port), altHost?.takeIf { it.isNotBlank() }?.let { Endpoint(it, altPort) }) + routes).distinct()

/** One TCP connection attempt; true if something accepts it. Nothing is sent. */
suspend fun tcpProbe(e: Endpoint, timeoutMs: Int = 2_500): Boolean = withContext(Dispatchers.IO) {
    try {
        Socket().use { it.connect(InetSocketAddress(e.host, e.port), timeoutMs) }
        true
    } catch (_: Exception) {
        false
    }
}

/**
 * Which address to use: the first of [Server.endpoints] that answers, the last good one tried first; null if none does.
 * One after another with a short time limit (was: all at once), see [pickRoute].
 */
suspend fun pickReachable(server: Server, probe: suspend (Endpoint) -> Boolean = { tcpProbe(it, io.harnesscontrol.app.ssh.ROUTE_TIMEOUT_MS) }): Endpoint? =
    io.harnesscontrol.app.ssh.pickRoute(server, io.harnesscontrol.app.ssh.Routes.memory, probe)
