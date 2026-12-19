package io.harnesscontrol.app.vault

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64
import java.util.UUID

/** [code]: name, value, damaged, invalidated (the fingerprints of the phone changed: the key is gone). Never a value. */
class VaultException(val code: String) : Exception(code)

/** Seals and opens one value. Null: the user said no (fingerprint). [aad] is checked, not stored. */
interface VaultCrypto {
    suspend fun seal(plain: ByteArray, aad: ByteArray): ByteArray?
    suspend fun open(sealed: ByteArray, aad: ByteArray): ByteArray?
}

/** What the list shows: name and purpose. The value is not in here. */
class VaultEntry(val id: String, val name: String, val note: String, val created: Long) {
    override fun toString() = "VaultEntry($name)"
}

/**
 * The vault: name, note and the sealed value of each entry in one file in the app's own folder. The values are only ever readable through [crypto]
 * (on the phone a Keystore key that needs the fingerprint for each single use); the list holds no value, and [reveal] hands one out for a moment.
 */
class VaultStore(private val file: File, private val crypto: VaultCrypto, private val now: () -> Long) {
    private class Row(val entry: VaultEntry, val sealed: ByteArray)

    private var rows: List<Row> = load()
    var entries by mutableStateOf(rows.map { it.entry })
        private set

    private fun load(): List<Row> = try {
        val a = JSONObject(file.readText()).getJSONArray("entries")
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            Row(VaultEntry(o.getString("id"), o.getString("name"), o.optString("note"), o.optLong("created")), Base64.getDecoder().decode(o.getString("c")))
        }
    } catch (_: Exception) {
        emptyList() // no file yet, or one that cannot be read: nothing to show (the next save writes a clean one)
    }

    private fun commit(list: List<Row>) {
        val a = JSONArray()
        for (r in list) a.put(JSONObject().put("id", r.entry.id).put("name", r.entry.name).put("note", r.entry.note).put("created", r.entry.created).put("c", Base64.getEncoder().encodeToString(r.sealed)))
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(JSONObject().put("v", 1).put("entries", a).toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
        rows = list
        entries = list.map { it.entry }
    }

    private fun aad(id: String, name: String) = "$id|$name".toByteArray(Charsets.UTF_8)

    /** Stores [value] under [name] (an entry of that name is replaced). Null if the user cancelled the fingerprint. */
    suspend fun add(name: String, note: String, value: String): VaultEntry? {
        if (!EnvFile.validName(name)) throw VaultException("name")
        if (!EnvFile.validValue(value)) throw VaultException("value")
        val old = rows.firstOrNull { it.entry.name == name }
        val id = old?.entry?.id ?: UUID.randomUUID().toString()
        val bytes = value.toByteArray(Charsets.UTF_8)
        val sealed = try { crypto.seal(bytes, aad(id, name)) } finally { bytes.fill(0) }
        if (sealed == null) return null
        val e = VaultEntry(id, name, note.take(200), now())
        commit(rows.filter { it.entry.id != id } + Row(e, sealed))
        return e
    }

    /** The value of entry [id] for immediate use (the fingerprint is asked each time); null if the user said no. Do not keep what this returns. */
    suspend fun reveal(id: String): String? {
        val r = rows.firstOrNull { it.entry.id == id } ?: throw VaultException("damaged")
        val plain = try {
            crypto.open(r.sealed, aad(r.entry.id, r.entry.name))
        } catch (e: CancellationException) {
            throw e
        } catch (e: VaultException) {
            throw e
        } catch (_: Exception) {
            throw VaultException("damaged")
        }
        if (plain == null) return null
        return try { String(plain, Charsets.UTF_8) } finally { plain.fill(0) }
    }

    fun delete(id: String) = commit(rows.filter { it.entry.id != id })
}

/**
 * Does a release of a value need its own check of the owner besides the vault key? With a fingerprint on the phone the Keystore key asks at every use itself; without one the key asks nothing and only the opening of the vault page asked
 * (screen lock), so each release asks the screen lock again, as the texts of the vault promise ("each release asks"). Without any lock the vault cannot be opened at all.
 */
fun releaseNeedsOwnerCheck(biometric: Boolean, credentialUsable: Boolean): Boolean = !biometric && credentialUsable
