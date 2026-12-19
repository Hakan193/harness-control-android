package io.harnesscontrol.app.chat

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * The conversations, encrypted on the phone. One file per chat; every entry is its own sealed record appended at the end, so adding a message
 * never rewrites the file (a 200 KB text costs one 200 KB write). A card that gets its answer is appended again with the same id; the last one wins.
 * File names are a hash of the chat key, so no server or instance name is readable on the file system.
 * A record that cannot be opened (cut off by a crash, damaged, wrong key) is skipped; the records before it stay.
 */
class HistoryStore(private val dir: File, private val box: SecretBox) {
    private fun file(chat: String) = File(dir, MessageDigest.getInstance("SHA-256").digest(chat.toByteArray()).joinToString("") { "%02x".format(it) } + ".hlog")

    private val aad = "hc-history-1".toByteArray()

    @Synchronized
    fun append(chat: String, item: Item) {
        dir.mkdirs()
        val sealed = box.seal(JSONObject().put("chat", chat).put("item", ItemJson.encode(item)).toString().toByteArray(), aad)
        val rec = ByteArrayOutputStream(sealed.size + 4).also { java.io.DataOutputStream(it).apply { writeInt(sealed.size); write(sealed) } }.toByteArray()
        FileOutputStream(file(chat), true).use { it.write(rec) }
    }

    /** The entries of one chat in the order they first appeared. */
    @Synchronized
    fun load(chat: String): List<Item> = read(file(chat)).filter { it.first == chat }.let { merge(it.map { p -> p.second }) }

    /** All chats, for the backup. */
    @Synchronized
    fun loadAll(): Map<String, List<Item>> {
        val all = dir.listFiles { f -> f.name.endsWith(".hlog") }.orEmpty().flatMap { read(it) }
        return all.groupBy({ it.first }, { it.second }).mapValues { merge(it.value) }
    }

    @Synchronized
    fun delete(chat: String) {
        file(chat).delete()
    }

    /** Puts [incoming] into the store: unknown ids are added; for a known id only an answered card replaces a still open one. Returns the number of entries added or changed. */
    @Synchronized
    fun merge(incoming: Map<String, List<Item>>): Int {
        var n = 0
        for ((chat, items) in incoming) {
            val have = load(chat).associateBy { it.id }
            for (i in items) {
                val old = have[i.id]
                if (old == null || (old is CardItem && old.resolution == null && i is CardItem && i.resolution != null)) {
                    append(chat, i)
                    n++
                }
            }
        }
        return n
    }

    private fun merge(items: List<Item>): List<Item> {
        val order = LinkedHashMap<String, Item>()
        for (i in items) order[i.id] = i
        return order.values.toList()
    }

    private fun read(f: File): List<Pair<String, Item>> {
        if (!f.isFile) return emptyList()
        val out = mutableListOf<Pair<String, Item>>()
        DataInputStream(f.inputStream().buffered()).use { s ->
            while (true) {
                val len = try { s.readInt() } catch (_: EOFException) { break }
                if (len <= 0 || len > MAX_RECORD) break
                val sealed = ByteArray(len)
                try { s.readFully(sealed) } catch (_: EOFException) { break }
                try {
                    val o = JSONObject(String(box.open(sealed, aad), Charsets.UTF_8))
                    out += o.getString("chat") to ItemJson.decode(o.getJSONObject("item"))
                } catch (_: Exception) {
                    // skipped
                }
            }
        }
        return out
    }

    private companion object {
        const val MAX_RECORD = 64 * 1024 * 1024
    }
}
