package io.harnesscontrol.app.chat

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Why a message is not sent yet: no connection to the service, or the tool is busy and does not line messages up itself, or (0.9.2, W9) the user planned it for later. */
enum class Wait { OFFLINE, BUSY, SCHEDULED }

/**
 * A message that waits: [key] is the chat key of the instance ([io.harnesscontrol.app.core.chatKey]), so it survives a restore and a restart of the app. [due]: for [Wait.SCHEDULED] the time (ms) it may go out; 0 otherwise.
 * [cid] (0.9.5): the id of the send for the repeat memory of the service. Set when the message is lined up ([Outbox.add]) and kept in the file, so every try (after the reconnect, after a restart of the app, after a lost answer)
 * sends with the same one and the service can tell a repeat; null only for the entry that is handed to [Outbox.add] without one, and for the entries of an older app until they are read.
 */
class Queued(val id: String, val key: String, val text: String, val wait: Wait, val at: Long, val due: Long = 0L, val cid: String? = null) {
    fun withCid(cid: String) = Queued(id, key, text, wait, at, due, cid)
}

/** The messages that wait to be sent, per instance, in a file of the app; sent in the order they were written. */
class Outbox(private val file: File) {
    private val list = ArrayList<Queued>()

    init {
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o -> list += Queued(o.getString("id"), o.getString("key"), o.getString("text"), Wait.valueOf(o.getString("wait")), o.getLong("at"), o.optLong("due", 0L), o.optString("cid").takeIf { it.isNotEmpty() }) }
        } catch (_: Exception) {
            list.clear() // no file yet or damaged: nothing waits
        }
        if (list.any { it.cid == null }) { list.replaceAll { if (it.cid == null) it.withCid(Cids.fresh()) else it }; save() } // 0.9.5: an entry of an older app gets its id now and keeps it (a restart before the first send must not make another one)
    }

    @Synchronized fun of(key: String): List<Queued> = list.filter { it.key == key }
    @Synchronized fun all(): List<Queued> = list.toList()

    @Synchronized fun add(q: Queued) {
        if (list.none { it.id == q.id }) { list += if (q.cid == null) q.withCid(Cids.fresh()) else q; save() }
    }

    @Synchronized fun remove(id: String) {
        if (list.removeAll { it.id == id }) save()
    }

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(JSONArray().also { a -> list.forEach { a.put(JSONObject().put("id", it.id).put("key", it.key).put("text", it.text).put("wait", it.wait.name).put("at", it.at).put("due", it.due).put("cid", it.cid)) } }.toString())
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
    }
}

object OutboxRule {
    /**
     * What a message written now has to wait for, or null if it can go at once. Offline always waits. A working tool that lines messages up itself (Claude with its channel)
     * takes it at once; one that does not refuses with "busy", so the message waits until it is free.
     */
    fun waitFor(online: Boolean, working: Boolean, selfQueueing: Boolean): Wait? = when {
        !online -> Wait.OFFLINE
        working && !selfQueueing -> Wait.BUSY
        else -> null
    }

    /**
     * The first message of [queue] if its reason is over; later ones never overtake it. A planned message ([Wait.SCHEDULED]) does not hold the others back while its time has not come,
     * and goes (after the ones that were written for "now") as soon as the time is reached and the connection is there; if the tool is busy then, the runner's "busy" answer makes it try again.
     */
    fun next(queue: List<Queued>, online: Boolean, working: Boolean, now: Long = System.currentTimeMillis()): Queued? {
        val plain = queue.firstOrNull { it.wait != Wait.SCHEDULED }?.takeIf { online && (it.wait == Wait.OFFLINE || !working) }
        return plain ?: queue.filter { it.wait == Wait.SCHEDULED && it.due <= now }.minByOrNull { it.due }?.takeIf { online }
    }
}
