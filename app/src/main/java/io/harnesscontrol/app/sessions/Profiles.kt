package io.harnesscontrol.app.sessions

import io.harnesscontrol.app.core.BackupStart
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * What the start dialog remembers: per server and agent the last choice (so the next start begins there), and per session name what that session was started with (so
 * "start again with chat" repeats it). A JSON file, written through a temporary file; damaged or missing reads as empty. Nothing secret is in it, but the pre-command is shell text of the user.
 */
class StartPrefs(private val file: File) {
    private fun read(): JSONObject = try { if (file.exists()) JSONObject(file.readText()) else JSONObject() } catch (_: Exception) { JSONObject() }

    private fun write(o: JSONObject) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(o.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    @Synchronized private fun put(section: String, key: String, v: JSONObject) { val o = read(); o.put(section, (o.optJSONObject(section) ?: JSONObject()).put(key, v)); write(o) }

    private fun get(section: String, key: String): JSONObject? = read().optJSONObject(section)?.optJSONObject(key)

    /** The last choice for [harness] on [serverId]. `continue` is never kept: it is a decision for one start. */
    fun last(serverId: String, harness: String): StartOptions? = get("last", "$serverId/$harness")?.let(::optionsOf)

    fun saveLast(serverId: String, harness: String, o: StartOptions) = put("last", "$serverId/$harness", optionsJson(o.toggled("continue", false)))

    fun session(serverId: String, name: String): Remembered? = get("session", "$serverId/$name")?.let { r -> optionsOf(r)?.let { Remembered(r.optString("harness"), r.optString("folder"), it) } }

    fun saveSession(serverId: String, name: String, r: Remembered) = put("session", "$serverId/$name", optionsJson(r.options).put("harness", r.harness).put("folder", r.folder))

    /**
     * What goes into a backup: every choice of a server that [identityOf] knows (server id -> its identity, null = gone); entries of a server that no longer exists are left out. Without [withText] only the
     * switches and values (bypass, Code Mode, model ...) are kept, never the free fields, the pre-command or the command: a file without a password must not carry text of the user.
     */
    fun export(identityOf: (String) -> String?, withText: Boolean = true): List<BackupStart> {
        val o = read()
        return listOf("last", "session").flatMap { section ->
            val j = o.optJSONObject(section) ?: return@flatMap emptyList()
            j.keys().asSequence().mapNotNull { key ->
                val at = key.indexOf('/')
                if (at <= 0 || at == key.length - 1) return@mapNotNull null
                val id = identityOf(key.substring(0, at)) ?: return@mapNotNull null
                val data = JSONObject(j.getJSONObject(key).toString())
                if (!withText) listOf("extras", "pre", "preOn", "command").forEach { data.remove(it) }
                BackupStart(section, id, key.substring(at + 1), data)
            }.toList()
        }
    }

    /** Takes the entries of a backup in: [serverIdFor] turns a server identity into the id of the server on this phone (null = no such server, skipped). What this phone remembers already stays. Returns how many were added. */
    @Synchronized fun importFrom(list: List<BackupStart>, serverIdFor: (String) -> String?): Int {
        var n = 0
        for (e in list) {
            val id = serverIdFor(e.server) ?: continue
            if (e.section != "last" && e.section != "session") continue
            if (get(e.section, "$id/${e.name}") != null) continue
            put(e.section, "$id/${e.name}", JSONObject(e.data.toString())); n++
        }
        return n
    }

    companion object {
        fun optionsJson(o: StartOptions): JSONObject = JSONObject()
            .put("values", JSONObject().also { j -> o.values.forEach { (k, v) -> if (k != "resume") j.put(k, v) /* The chosen earlier conversation is for one start only */ } })
            .put("extras", JSONArray().also { a -> o.extras.forEach { a.put(JSONObject().put("id", it.id).put("text", it.text).put("on", it.on)) } })
            .put("pre", o.pre).put("preOn", o.preOn).put("command", o.command)

        fun optionsOf(j: JSONObject): StartOptions? = runCatching {
            val v = j.optJSONObject("values") ?: JSONObject()
            val e = j.optJSONArray("extras") ?: JSONArray()
            StartOptions(
                v.keys().asSequence().associateWith { v.getString(it) },
                (0 until e.length()).map { e.getJSONObject(it).let { x -> ExtraField(x.getString("id"), x.getString("text"), x.optBoolean("on", true)) } },
                j.optString("pre"), j.optBoolean("preOn"), j.optString("command"),
            )
        }.getOrNull()
    }
}

/**
 * What the dialog begins with the first time: the preset of the profile (each switchable off), and bypass on for the owner where the agent has it
 * What was chosen last wins. `continue` is always off: it is a decision for one start.
 */
fun initialOptions(h: HarnessProfile, last: StartOptions?, owner: Boolean = true): StartOptions =
    (last ?: h.defaults.entries.fold(StartOptions(extras = h.defaultExtras.mapIndexed { i, t -> ExtraField("d$i", t) })) { o, (k, v) -> if (h.option(k) != null) o.with(k, v) else o }
        .toggled("bypass", owner && h.option("bypass") != null)).toggled("continue", false)

/**
 * What the dialog for starting a session again begins with: the switches the session was started with ([was], only if it was this agent), else the ordinary preset of the agent with bypass OFF
 * (a session the app did not start has no known switches; the last choice for the server or the owner's bypass default belong to NEW sessions, not to this one). Continue is on where the agent has it.
 */
fun restartOptions(h: HarnessProfile, was: Remembered?): StartOptions =
    (was?.takeIf { it.harness == h.id }?.options ?: initialOptions(h, null, owner = false)).toggled("continue", h.option("continue") != null)
