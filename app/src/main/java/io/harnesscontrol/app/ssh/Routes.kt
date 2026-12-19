package io.harnesscontrol.app.ssh

import androidx.compose.runtime.mutableStateMapOf
import io.harnesscontrol.app.core.Endpoint
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.endpoints
import org.json.JSONObject
import java.io.File

/** How long one way may stay silent before the next is tried. */
const val ROUTE_TIMEOUT_MS = 2_000

private fun portOf(s: String) = s.takeIf { it.isNotEmpty() && it.all(Char::isDigit) }?.toIntOrNull()?.takeIf { it in 1..65535 }

/**
 * The text of the routes editor: one way per line, `host`, `host:port` or `[host]:port` (the brackets for an IPv6 address); a bare IPv6 address (several colons) means port 22.
 * Blank lines are skipped. Null if one line is no address.
 */
fun parseRoutes(text: String): List<Endpoint>? {
    val out = mutableListOf<Endpoint>()
    for (raw in text.lines()) {
        val l = raw.trim(); if (l.isEmpty()) continue
        val e = when {
            l.startsWith("[") -> l.indexOf(']').takeIf { it > 1 }?.let { c -> val rest = l.substring(c + 1); Endpoint(l.substring(1, c), if (rest.isEmpty()) 22 else if (rest.startsWith(":")) portOf(rest.drop(1)) ?: return null else return null) }
            l.count { it == ':' } > 1 -> Endpoint(l, 22)
            l.contains(':') -> Endpoint(l.substringBefore(':'), portOf(l.substringAfter(':')) ?: return null)
            else -> Endpoint(l, 22)
        } ?: return null
        if (e.host.isEmpty() || e.host.any { it.isWhitespace() }) return null
        out += e
    }
    return out
}

fun formatRoutes(r: List<Endpoint>): String = r.joinToString("\n") { e ->
    if (e.host.contains(':')) "[${e.host}]" + (if (e.port == 22) "" else ":${e.port}") else e.host + (if (e.port == 22) "" else ":${e.port}")
}

/** The ways to try: the last good one first, the others in their order. A [last] that is no longer one of them is ignored. */
fun orderedRoutes(all: List<Endpoint>, last: Endpoint?): List<Endpoint> = if (last != null && last in all) listOf(last) + all.filter { it != last } else all

/** The last way that answered, per server, kept in [file] over a restart (null = in memory only). [active] is what the screens show: which way is in use now. */
class RouteMemory(private val file: File?) {
    private val map: MutableMap<String, Endpoint> = try {
        val o = JSONObject(file?.takeIf { it.exists() }?.readText() ?: "{}")
        o.keys().asSequence().mapNotNull { k -> o.optJSONObject(k)?.let { k to Endpoint(it.getString("host"), it.getInt("port")) } }.toMap().toMutableMap()
    } catch (_: Exception) { mutableMapOf() }

    val active = mutableStateMapOf<String, Endpoint>()

    @Synchronized fun last(serverId: String): Endpoint? = map[serverId]

    @Synchronized fun remember(serverId: String, e: Endpoint) { map[serverId] = e; active[serverId] = e; save() }

    @Synchronized fun forget(serverId: String) { map.remove(serverId); active.remove(serverId); save() }

    private fun save() {
        val f = file ?: return
        try { f.parentFile?.mkdirs(); f.writeText(JSONObject().also { o -> map.forEach { (k, e) -> o.put(k, JSONObject().put("host", e.host).put("port", e.port)) } }.toString()) } catch (_: Exception) { /* the memory is a convenience */ }
    }
}

/** The one the app uses; the view model sets it (with a file). Null (unit tests): no memory, the ways are tried in their order. */
object Routes { @Volatile var memory: RouteMemory? = null }

/**
 * Which way to take: the ways of [server] one after another (the last good one first), each with the short [ROUTE_TIMEOUT_MS] set inside [probe]; the first that answers is
 * remembered and returned; null (and forgotten) if none does. ponytail: one after another, so a dead way costs its timeout; in parallel would cost nothing but ignores the order.
 */
suspend fun pickRoute(server: Server, memory: RouteMemory?, probe: suspend (Endpoint) -> Boolean): Endpoint? {
    for (e in orderedRoutes(server.endpoints(), memory?.last(server.id))) if (probe(e)) { memory?.remember(server.id, e); return e }
    memory?.forget(server.id)
    return null
}
