package io.harnesscontrol.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Base64

/** Writes via a temp file so a crash never leaves half a file. Returns empty on a missing or damaged file. */
internal class JsonFile(private val file: File) {
    fun read(): JSONArray = try {
        if (file.exists()) JSONArray(file.readText()) else JSONArray()
    } catch (_: Exception) {
        JSONArray() // ponytail: a damaged file reads as empty; add a backup copy if users ever report lost lists
    }

    fun write(a: JSONArray) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(a.toString())
        if (!tmp.renameTo(file)) {
            file.delete()
            tmp.renameTo(file)
        }
    }
}

/**
 * keyId == null means: log in with a password that is asked for each time (never stored).
 * [tmux]: attach to (or create) the tmux session "harness" on connect; OFF by default: the terminal is a plain login shell, and the user may start or attach tmux sessions himself. [offerKey]: after a password login, offer to set up an access key.
 */
data class Server(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val user: String,
    val keyId: String?,
    val tmux: Boolean = false,
    val offerKey: Boolean = true,
    /** Optional second address ("on the road"); the app takes whichever of the two answers. [altPort] is meaningful only with [altHost]. */
    val altHost: String? = null,
    val altPort: Int = 22,
    /** Joined with an invitation: this phone is a guest there (chat of the shared instances only, no shell). Not part of a backup: the device key does not move. */
    val guest: Boolean = false,
    // further routes after main and second address, in the order they are tried (ssh/Routes.kt); old entries have none
    val routes: List<Endpoint> = emptyList(),
    /** the start dialog begins with bypass on (Auto) or off (Manual, from the factory). */
    val bypassAuto: Boolean = false,
)

class ServerStore(file: File) {
    private val f = JsonFile(file)

    /** Written once the entries of earlier versions were switched to "no automatic tmux" (0.8.3): what the user sets afterwards stays. */
    private val marker = File(file.path + ".tmux-off")

    fun load(): List<Server> {
        val list = read()
        if (marker.exists()) return list
        val migrated = list.map { if (it.tmux) it.copy(tmux = false) else it }
        if (migrated != list) save(migrated)
        marker.parentFile?.mkdirs()
        marker.writeText("1")
        return migrated
    }

    private fun read(): List<Server> {
        val a = f.read()
        return (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                Server(
                    o.getString("id"), o.getString("name"), o.getString("host"), o.getInt("port"),
                    o.getString("user"), if (o.isNull("keyId")) null else o.getString("keyId"),
                    o.optBoolean("tmux", false), o.optBoolean("offerKey", true),
                    if (o.isNull("altHost")) null else o.optString("altHost").takeIf { it.isNotEmpty() }, o.optInt("altPort", 22), o.optBoolean("guest", false),
                    routes = o.optJSONArray("routes")?.let { r -> (0 until r.length()).mapNotNull { i -> r.optJSONObject(i)?.let { Endpoint(it.getString("host"), it.getInt("port")) } } }.orEmpty(),
                    bypassAuto = o.optBoolean("bypassAuto", true), // an entry from before this field was shown with bypass preselected: it stays
                )
            }.getOrNull()
        }
    }

    fun save(list: List<Server>) = f.write(
        JSONArray().apply {
            list.forEach {
                put(
                    JSONObject().put("id", it.id).put("name", it.name).put("host", it.host)
                        .put("port", it.port).put("user", it.user).put("keyId", it.keyId ?: JSONObject.NULL)
                        .put("tmux", it.tmux).put("offerKey", it.offerKey).put("bypassAuto", it.bypassAuto)
                        .put("altHost", it.altHost ?: JSONObject.NULL).put("altPort", it.altPort).put("guest", it.guest)
                        .put("routes", JSONArray().also { a -> it.routes.forEach { e -> a.put(JSONObject().put("host", e.host).put("port", e.port)) } }),
                )
            }
        },
    )
}

enum class KeyKind { KEYSTORE_EC, IMPORTED }

/**
 * An access key. KEYSTORE_EC: the private part lives in the Android Keystore and cannot be read out.
 * IMPORTED: the key file text, AES-GCM encrypted with a Keystore key ([iv] + [cipher]).
 */
class StoredKey(
    val id: String,
    val label: String,
    val kind: KeyKind,
    val publicLine: String,
    val biometric: Boolean,
    val needsPassphrase: Boolean = false,
    val iv: ByteArray? = null,
    val cipher: ByteArray? = null,
)

class KeyIndex(file: File) {
    private val f = JsonFile(file)
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    fun load(): List<StoredKey> {
        val a = f.read()
        return (0 until a.length()).mapNotNull { i ->
            runCatching {
                val o = a.getJSONObject(i)
                StoredKey(
                    o.getString("id"), o.getString("label"), KeyKind.valueOf(o.getString("kind")),
                    o.getString("publicLine"), o.getBoolean("biometric"), o.optBoolean("needsPassphrase"),
                    o.optString("iv").takeIf { it.isNotEmpty() }?.let(unb64::decode),
                    o.optString("cipher").takeIf { it.isNotEmpty() }?.let(unb64::decode),
                )
            }.getOrNull()
        }
    }

    fun save(list: List<StoredKey>) = f.write(
        JSONArray().apply {
            list.forEach { k ->
                put(
                    JSONObject().put("id", k.id).put("label", k.label).put("kind", k.kind.name)
                        .put("publicLine", k.publicLine).put("biometric", k.biometric)
                        .put("needsPassphrase", k.needsPassphrase)
                        .put("iv", k.iv?.let(b64::encodeToString) ?: "")
                        .put("cipher", k.cipher?.let(b64::encodeToString) ?: ""),
                )
            }
        },
    )
}
