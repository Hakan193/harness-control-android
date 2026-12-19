package io.harnesscontrol.app.core

import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.ItemJson
import io.harnesscontrol.app.quick.QuickCommand
import io.harnesscontrol.app.quick.QuickStore
import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** [privateText] is the private key file text; null for keys that cannot leave the phone (Android Keystore) or in a plain export. */
class BackupKey(val id: String, val label: String, val publicLine: String, val needsPassphrase: Boolean, val privateText: String?)

/** Host keys the phone trusts for one "host:port" (trust on first use travels with the backup). */
class BackupHost(val server: String, val keys: List<KnownKey>)

/** [history]: chat key (see [chatKey]) -> conversation; [quick]: chat key -> the buttons of that instance; [start]: what the start dialog remembers. Private text (a button may hold anything): it only goes into an encrypted file. */
class BackupData(val created: String, val servers: List<Server>, val keys: List<BackupKey>, val hosts: List<BackupHost>, val history: Map<String, List<Item>> = emptyMap(), val quick: Map<String, List<QuickCommand>> = emptyMap(), val start: List<BackupStart> = emptyList(), val extras: BackupExtras = BackupExtras()) {
    val hasSecrets get() = keys.any { it.privateText != null } || history.values.any { it.isNotEmpty() } || quick.values.any { it.isNotEmpty() } || start.any { it.secret }
}

/**
 * One remembered start choice ([io.harnesscontrol.app.sessions.StartPrefs]): [section] `last` (the last choice for an agent, [name] is the agent) or `session` (what a session was started with, [name] is the session);
 * [server] is the server's identity ([serverIdentity]), not its id (that changes on a new phone); [data] is the options as StartPrefs writes them. Free text (extra fields, pre-command, command) may hold anything: see [secret].
 */
class BackupStart(val section: String, val server: String, val name: String, val data: JSONObject) {
    /** Does it carry text of the user (free fields, pre-command, command)? Then it only goes into an encrypted file. */
    val secret get() = (data.optJSONArray("extras")?.length() ?: 0) > 0 || data.optString("pre").isNotBlank() || data.optString("command").isNotBlank()
}

enum class BackupError { NOT_A_BACKUP, UNSUPPORTED_VERSION, NEEDS_PASSWORD, WRONG_PASSWORD_OR_DAMAGED, SECRETS_NEED_PASSWORD }

class BackupException(val error: BackupError) : Exception(error.name)

/** Argon2id settings. The defaults are the ones written into every new file; a file carries its own, within limits. */
class Kdf(val memoryKiB: Int, val iterations: Int, val parallelism: Int) {
    companion object {
        val DEFAULT = Kdf(65_536, 3, 1)
        const val MAX_MEMORY_KIB = 262_144
        const val MAX_ITERATIONS = 10
        const val MAX_PARALLELISM = 4
    }
}

/**
 * The .hcbak file: JSON with a version. Without secrets it is plain. With secrets the whole content is encrypted with
 * AES-256-GCM under a key made from the password by Argon2id; the header (version, Argon2 settings, salt, nonce) is authenticated too.
 */
object Backup {
    private const val FORMAT = "hcbak"
    private const val VERSION = 6 // 6: pins, bots, backgrounds, providers, settings and the sealed vault ("extras"); 2: chat history ("history"); 3: quick commands ("quick"); 4: further routes of a server ("routes"); 5: the start choice ("start"); older files read as without them
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()
    private val random = SecureRandom()

    // ---- JSON of the content
    private fun toJson(d: BackupData) = JSONObject()
        .put("created", d.created)
        .put("servers", JSONArray().also { a ->
            d.servers.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("port", it.port).put("user", it.user)
                        .put("keyId", it.keyId ?: JSONObject.NULL).put("tmux", it.tmux).put("offerKey", it.offerKey).put("bypassAuto", it.bypassAuto)
                        .put("altHost", it.altHost ?: JSONObject.NULL).put("altPort", it.altPort)
                        .put("routes", JSONArray().also { r -> it.routes.forEach { e -> r.put(JSONObject().put("host", e.host).put("port", e.port)) } }),
                )
            }
        })
        .put("keys", JSONArray().also { a ->
            d.keys.forEach {
                a.put(
                    JSONObject().put("id", it.id).put("label", it.label).put("publicLine", it.publicLine).put("needsPassphrase", it.needsPassphrase)
                        .put("privateText", it.privateText ?: JSONObject.NULL),
                )
            }
        })
        .put("history", JSONArray().also { a ->
            d.history.forEach { (chat, items) -> a.put(JSONObject().put("chat", chat).put("items", JSONArray().also { x -> items.forEach { x.put(ItemJson.encode(it)) } })) }
        })
        .put("quick", JSONArray().also { a -> d.quick.forEach { (k, v) -> a.put(JSONObject().put("instance", k).put("items", QuickStore.toJson(v))) } })
        .put("start", JSONArray().also { a -> d.start.forEach { a.put(JSONObject().put("section", it.section).put("server", it.server).put("name", it.name).put("options", it.data)) } })
        .put("extras", d.extras.toJson())
        .put("hosts", JSONArray().also { a ->
            d.hosts.forEach { h ->
                a.put(JSONObject().put("server", h.server).put("keys", JSONArray().also { k -> h.keys.forEach { k.put(JSONObject().put("type", it.type).put("fp", it.fingerprint)) } }))
            }
        })

    private fun fromJson(o: JSONObject): BackupData {
        val servers = o.getJSONArray("servers").let { a ->
            (0 until a.length()).map {
                val s = a.getJSONObject(it)
                Server(
                    s.getString("id"), s.getString("name"), s.getString("host"), s.getInt("port"), s.getString("user"),
                    if (s.isNull("keyId")) null else s.getString("keyId"), s.getBoolean("tmux"), s.getBoolean("offerKey"),
                    if (s.isNull("altHost")) null else s.getString("altHost"), s.getInt("altPort"),
                    routes = s.optJSONArray("routes")?.let { r -> (0 until r.length()).map { i -> Endpoint(r.getJSONObject(i).getString("host"), r.getJSONObject(i).getInt("port")) } }.orEmpty(),
                    bypassAuto = s.optBoolean("bypassAuto", true), // a file from before this field: bypass was preselected then
                )
            }
        }
        val keys = o.getJSONArray("keys").let { a ->
            (0 until a.length()).map {
                val k = a.getJSONObject(it)
                BackupKey(k.getString("id"), k.getString("label"), k.getString("publicLine"), k.getBoolean("needsPassphrase"), if (k.isNull("privateText")) null else k.getString("privateText"))
            }
        }
        val hosts = o.getJSONArray("hosts").let { a ->
            (0 until a.length()).map {
                val h = a.getJSONObject(it)
                val ks = h.getJSONArray("keys")
                BackupHost(h.getString("server"), (0 until ks.length()).map { i -> KnownKey(ks.getJSONObject(i).getString("type"), ks.getJSONObject(i).getString("fp")) })
            }
        }
        val history = o.optJSONArray("history")?.let { a ->
            (0 until a.length()).associate {
                val c = a.getJSONObject(it)
                val items = c.getJSONArray("items")
                c.getString("chat") to (0 until items.length()).map { i -> ItemJson.decode(items.getJSONObject(i)) }
            }
        } ?: emptyMap()
        val quick = o.optJSONArray("quick")?.let { a -> (0 until a.length()).associate { a.getJSONObject(it).let { q -> q.getString("instance") to QuickStore.items(q.getJSONArray("items")) } } } ?: emptyMap()
        val start = o.optJSONArray("start")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { s -> BackupStart(s.getString("section"), s.getString("server"), s.getString("name"), s.getJSONObject("options")) } } }.orEmpty()
        return BackupData(o.getString("created"), servers, keys, hosts, history, quick, start, BackupExtras.fromJson(o.optJSONObject("extras")))
    }

    // ---- crypto
    internal fun deriveKey(password: CharArray, salt: ByteArray, kdf: Kdf): ByteArray {
        val pw = String(password).toByteArray(Charsets.UTF_8)
        try {
            val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withVersion(Argon2Parameters.ARGON2_VERSION_13).withSalt(salt)
                .withMemoryAsKB(kdf.memoryKiB).withIterations(kdf.iterations).withParallelism(kdf.parallelism).build()
            return ByteArray(32).also { Argon2BytesGenerator().apply { init(params) }.generateBytes(pw, it) }
        } finally {
            pw.fill(0)
        }
    }

    internal fun aad(version: Int, kdf: Kdf, salt: String, nonce: String) = "$FORMAT|$version|argon2id|${kdf.memoryKiB}|${kdf.iterations}|${kdf.parallelism}|$salt|aes-256-gcm|$nonce".toByteArray()

    internal fun gcm(mode: Int, key: ByteArray, nonce: ByteArray, aad: ByteArray, input: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, nonce))
            updateAAD(aad)
            doFinal(input)
        }

    // ---- API
    fun encode(data: BackupData, password: CharArray?, kdf: Kdf = Kdf.DEFAULT): ByteArray {
        val content = toJson(data)
        if (password == null || password.isEmpty()) {
            if (data.hasSecrets) throw BackupException(BackupError.SECRETS_NEED_PASSWORD)
            return JSONObject().put("format", FORMAT).put("version", VERSION).put("encrypted", false).put("data", content).toString().toByteArray()
        }
        val salt = ByteArray(16).also(random::nextBytes)
        val nonce = ByteArray(12).also(random::nextBytes)
        val saltB = b64.encodeToString(salt)
        val nonceB = b64.encodeToString(nonce)
        val key = deriveKey(password, salt, kdf)
        try {
            val sealed = gcm(Cipher.ENCRYPT_MODE, key, nonce, aad(VERSION, kdf, saltB, nonceB), content.toString().toByteArray())
            return JSONObject().put("format", FORMAT).put("version", VERSION).put("encrypted", true)
                .put("kdf", JSONObject().put("alg", "argon2id").put("m", kdf.memoryKiB).put("t", kdf.iterations).put("p", kdf.parallelism).put("salt", saltB))
                .put("cipher", JSONObject().put("alg", "aes-256-gcm").put("nonce", nonceB))
                .put("data", b64.encodeToString(sealed)).toString().toByteArray()
        } finally {
            key.fill(0)
        }
    }

    private fun header(bytes: ByteArray): JSONObject {
        val o = try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: Exception) { throw BackupException(BackupError.NOT_A_BACKUP) }
        if (o.optString("format") != FORMAT || !o.has("version") || !o.has("encrypted")) throw BackupException(BackupError.NOT_A_BACKUP)
        if (o.optInt("version", -1) > VERSION) throw BackupException(BackupError.UNSUPPORTED_VERSION)
        return o
    }

    fun isEncrypted(bytes: ByteArray): Boolean = header(bytes).optBoolean("encrypted")

    fun decode(bytes: ByteArray, password: CharArray?): BackupData {
        val o = header(bytes)
        try {
            if (!o.getBoolean("encrypted")) return fromJson(o.getJSONObject("data"))
            if (password == null || password.isEmpty()) throw BackupException(BackupError.NEEDS_PASSWORD)
            val k = o.getJSONObject("kdf")
            val kdf = Kdf(k.getInt("m"), k.getInt("t"), k.getInt("p"))
            if (kdf.memoryKiB !in 8..Kdf.MAX_MEMORY_KIB || kdf.iterations !in 1..Kdf.MAX_ITERATIONS || kdf.parallelism !in 1..Kdf.MAX_PARALLELISM) throw BackupException(BackupError.NOT_A_BACKUP)
            val saltB = k.getString("salt")
            val nonceB = o.getJSONObject("cipher").getString("nonce")
            val salt = unb64.decode(saltB)
            val nonce = unb64.decode(nonceB)
            if (salt.size != 16 || nonce.size != 12) throw BackupException(BackupError.NOT_A_BACKUP)
            val sealed = unb64.decode(o.getString("data"))
            val key = deriveKey(password, salt, kdf)
            try {
                val plain = try {
                    gcm(Cipher.DECRYPT_MODE, key, nonce, aad(o.getInt("version"), kdf, saltB, nonceB), sealed)
                } catch (_: Exception) {
                    throw BackupException(BackupError.WRONG_PASSWORD_OR_DAMAGED) // a wrong password and a changed file look the same, on purpose
                }
                return fromJson(JSONObject(String(plain, Charsets.UTF_8)))
            } finally {
                key.fill(0)
            }
        } catch (e: BackupException) {
            throw e
        } catch (_: Exception) {
            throw BackupException(BackupError.NOT_A_BACKUP)
        }
    }
}

enum class DuplicateMode { MERGE, SKIP }

/**
 * What an import would do. [duplicates] are (existing entry, entry from the file). [newKeys] carry private text and are imported;
 * [knownKeys] maps file key ids to keys the phone already has (same public part); [lostKeys] are phone-bound keys that could not travel.
 */
class ImportPlan(
    val newServers: List<Server>,
    val duplicates: List<Pair<Server, Server>>,
    val newKeys: List<BackupKey>,
    val knownKeys: Map<String, String>,
    val lostKeys: Int,
)

/** Same server = same host (any case), port and user. */
fun serverIdentity(s: Server) = "${s.host.lowercase()}:${s.port}:${s.user}"

/** The key of one chat in the history and in a backup: server identity plus instance name. It survives a restore, where servers get new ids. */
fun chatKey(s: Server, instance: String) = "${serverIdentity(s)}|$instance"

/** "type blob" of a public key line: the comment is a label and may differ between phones. */
fun keyCore(publicLine: String) = publicLine.trim().split(' ').take(2).joinToString(" ")

/** [keyLines]: public key core (see [keyCore]) -> id of the key the phone already has. */
fun planImport(data: BackupData, servers: List<Server>, keyLines: Map<String, String>): ImportPlan {
    val have = servers.associateBy(::serverIdentity)
    val (dups, fresh) = data.servers.partition { serverIdentity(it) in have }
    val known = mutableMapOf<String, String>()
    val newKeys = mutableListOf<BackupKey>()
    var lost = 0
    for (k in data.keys) {
        val local = keyLines[keyCore(k.publicLine)]
        when {
            local != null -> known[k.id] = local
            k.privateText != null -> newKeys += k
            else -> lost++
        }
    }
    return ImportPlan(fresh, dups.map { have.getValue(serverIdentity(it)) to it }, newKeys, known, lost)
}

/**
 * The server list after the import. [keyIdMap]: file key id -> id of the key now on the phone (for keys the import has just added);
 * together with the plan's known keys. A server whose key is not available falls back to password login.
 */
fun applyImport(plan: ImportPlan, mode: DuplicateMode, existing: List<Server>, keyIdMap: Map<String, String>, newId: () -> String): List<Server> {
    val map = plan.knownKeys + keyIdMap
    fun key(s: Server) = s.keyId?.let { map[it] }
    val merged = existing.map { e ->
        val incoming = plan.duplicates.firstOrNull { it.first.id == e.id }?.second
        if (incoming == null || mode == DuplicateMode.SKIP) e
        else e.copy(name = incoming.name, tmux = incoming.tmux, offerKey = incoming.offerKey, bypassAuto = incoming.bypassAuto, altHost = incoming.altHost, altPort = incoming.altPort, routes = incoming.routes, keyId = e.keyId ?: key(incoming))
    }
    return merged + plan.newServers.map { it.copy(id = newId(), keyId = key(it)) }
}
