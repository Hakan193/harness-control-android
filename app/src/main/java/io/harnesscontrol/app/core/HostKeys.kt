package io.harnesscontrol.app.core

import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class KnownKey(val type: String, val fingerprint: String)

enum class HostKeyStatus { KNOWN, NEW, CHANGED }

/**
 * Trust on first use. NEW: nothing stored for this server. KNOWN: the offered key is stored.
 * CHANGED: something is stored but not this key (same type with another fingerprint, or another type).
 * A different key type counts as CHANGED on purpose: an impostor can pick the type it offers.
 */
fun checkHostKey(known: List<KnownKey>, offered: KnownKey): HostKeyStatus = when {
    known.isEmpty() -> HostKeyStatus.NEW
    known.any { it == offered } -> HostKeyStatus.KNOWN
    else -> HostKeyStatus.CHANGED
}

class KnownHosts(file: File) {
    private val f = JsonFile(file)
    private val map: MutableMap<String, List<KnownKey>> = load()

    private fun load(): MutableMap<String, List<KnownKey>> {
        val a = f.read()
        val m = mutableMapOf<String, List<KnownKey>>()
        for (i in 0 until a.length()) try {
            val o = a.getJSONObject(i)
            val keys = o.getJSONArray("keys")
            m[o.getString("server")] = (0 until keys.length()).map { KnownKey(keys.getJSONObject(it).getString("type"), keys.getJSONObject(it).getString("fp")) }
        } catch (_: Exception) {
            // skip a damaged entry, keep the rest
        }
        return m
    }

    // the address groups of the servers (all ways to one server); set by the app, empty = every address stands alone
    @Volatile var routeGroups: () -> List<List<Endpoint>> = { emptyList() }

    private fun id(host: String, port: Int) = "${host.lowercase()}:$port"

    /** Everything trusted so far, keyed "host:port"; for the backup. */
    @Synchronized fun all(): Map<String, List<KnownKey>> = map.toMap()

    @Synchronized fun entries(host: String, port: Int): List<KnownKey> = map[id(host, port)].orEmpty()

    /** what is known about the other ways to the same server (group of [routeGroups] holding this address). */
    @Synchronized fun otherWays(host: String, port: Int): List<KnownKey> {
        val me = id(host, port)
        val group = routeGroups().firstOrNull { g -> g.any { id(it.host, it.port) == me } } ?: return emptyList()
        return group.map { id(it.host, it.port) }.filter { it != me }.flatMap { map[it].orEmpty() }.distinct()
    }

    /** [replace] drops older keys of this server (only after the user accepted a changed key). */
    @Synchronized fun trust(host: String, port: Int, key: KnownKey, replace: Boolean) {
        val id = id(host, port)
        map[id] = if (replace) listOf(key) else (map[id].orEmpty() + key).distinct()
        f.write(
            JSONArray().apply {
                map.forEach { (server, keys) ->
                    put(JSONObject().put("server", server).put("keys", JSONArray().apply { keys.forEach { put(JSONObject().put("type", it.type).put("fp", it.fingerprint)) } }))
                }
            },
        )
    }
}

sealed interface HostKeyQuestion {
    val host: String
    val port: Int
    val offered: KnownKey

    class First(override val host: String, override val port: Int, override val offered: KnownKey) : HostKeyQuestion
    /** The key on this way is not the one of the other ways to the same server: shown as a warning only, the connection is not made. */
    class RouteMismatch(override val host: String, override val port: Int, override val offered: KnownKey, val known: List<KnownKey>) : HostKeyQuestion
    class Changed(override val host: String, override val port: Int, override val offered: KnownKey, val known: List<KnownKey>) : HostKeyQuestion
}

/** Decides about a server key: known = go on, new or changed = ask the user; only a yes is remembered. */
class HostKeyPolicy(
    private val hosts: KnownHosts,
    private val host: String,
    private val port: Int,
    private val ask: suspend (HostKeyQuestion) -> Boolean,
) : HostKeyVerifier {
    override suspend fun verify(key: PublicKey): Boolean {
        val offered = KnownKey(key.type, KeyFingerprint.sha256(key.encoded))
        val known = hosts.entries(host, port)
        val status = checkHostKey(known, offered)
        // begin: one server, one host key on all ways: another way's key that differs = warning, no connection; the same = trusted as is
        val others = if (status == HostKeyStatus.CHANGED) emptyList() else hosts.otherWays(host, port)
        if (others.isNotEmpty()) {
            if (checkHostKey(others, offered) == HostKeyStatus.CHANGED) { ask(HostKeyQuestion.RouteMismatch(host, port, offered, others)); return false }
            if (status == HostKeyStatus.NEW) { hosts.trust(host, port, offered, replace = false); return true }
        }
        // end
        return when (status) {
            HostKeyStatus.KNOWN -> true
            HostKeyStatus.NEW -> ask(HostKeyQuestion.First(host, port, offered)).also { if (it) hosts.trust(host, port, offered, replace = false) }
            HostKeyStatus.CHANGED -> ask(HostKeyQuestion.Changed(host, port, offered, known)).also { if (it) hosts.trust(host, port, offered, replace = true) }
        }
    }
}
