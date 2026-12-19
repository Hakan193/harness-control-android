package io.harnesscontrol.app.share

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64

/** What a guest may do on the servers it joined, as the invitation said (the server enforces it; this is for the screens). Server id -> instance -> rights. */
class GuestGrants(private val file: File) {
    private val map = HashMap<String, MutableMap<String, Set<Right>>>()

    init {
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i); val r = o.getJSONArray("rights")
                map.getOrPut(o.getString("server")) { HashMap() }[o.getString("session")] = (0 until r.length()).mapNotNull { Right.fromWire(r.getString(it)) }.toSet()
            }
        } catch (_: Exception) {
            // no file yet, or a damaged one: nothing known
        }
    }

    @Synchronized fun put(serverId: String, instances: List<InvitedInstance>) {
        val m = map.getOrPut(serverId) { HashMap() }
        for (i in instances) m[i.session] = (m[i.session].orEmpty() + i.rights).let { normalized(it) }
        save()
    }

    @Synchronized fun rights(serverId: String, session: String): Set<Right> = map[serverId]?.get(session).orEmpty()
    @Synchronized fun sessions(serverId: String): Set<String> = map[serverId]?.keys.orEmpty()
    @Synchronized fun forget(serverId: String) { map.remove(serverId); save() }

    private fun save() {
        file.parentFile?.mkdirs()
        file.writeText(JSONArray().also { a -> map.forEach { (s, m) -> m.forEach { (n, r) -> a.put(JSONObject().put("server", s).put("session", n).put("rights", JSONArray(r.map { it.wire }))) } } }.toString())
    }
}

/**
 * Names and pictures of people and instances as the app last saw them, so the chat can show who wrote even when the server is away.
 * Public data (everyone in the chat sees it), so a plain file.
 */
class ProfileStore(private val file: File) {
    private val people = HashMap<String, Profile>()
    private val instances = HashMap<String, Profile>()
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    init {
        try {
            val o = JSONObject(file.readText())
            fun read(k: String, into: MutableMap<String, Profile>) {
                val a = o.optJSONObject(k) ?: return
                for (id in a.keys()) a.getJSONObject(id).let { p -> into[id] = Profile(p.getString("name"), if (p.has("d")) p.getString("d") else null, if (p.has("p")) unb64.decode(p.getString("p")) else null) }
            }
            read("people", people); read("instances", instances)
        } catch (_: Exception) {
            // empty
        }
    }

    @Synchronized fun person(deviceId: String): Profile? = people[deviceId]
    @Synchronized fun instance(key: String): Profile? = instances[key]
    @Synchronized fun allInstances(): Map<String, Profile> = instances.toMap()
    @Synchronized fun setPerson(deviceId: String, p: Profile) { people[deviceId] = p; save() }
    @Synchronized fun setInstance(key: String, p: Profile) { instances[key] = p; save() }

    private fun save() {
        fun write(m: Map<String, Profile>) = JSONObject().also { o -> m.forEach { (id, p) -> o.put(id, JSONObject().put("name", p.name).apply { p.description?.let { put("d", it) }; p.picture?.let { put("p", b64.encodeToString(it)) } }) } }
        file.parentFile?.mkdirs()
        file.writeText(JSONObject().put("people", write(people)).put("instances", write(instances)).toString())
    }
}
