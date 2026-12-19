package io.harnesscontrol.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher

/**
 * The sealed vault block of a backup: its own password, its own (higher) Argon2id cost, AES-256-GCM, the header authenticated too. Nothing of it is readable without the password.
 * ponytail: 96 MiB x 5 passes is "high" for a phone heap (the whole file uses 64 MiB x 3); measure on a real phone before raising it.
 */
object VaultSeal {
    val KDF = Kdf(98_304, 5, 1)
    private const val VERSION = 1
    private val random = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    private fun aad(kdf: Kdf, salt: String, nonce: String) = "hcbak-vault|$VERSION|argon2id|${kdf.memoryKiB}|${kdf.iterations}|${kdf.parallelism}|$salt|aes-256-gcm|$nonce".toByteArray()

    private fun toJson(c: VaultContent) = JSONObject()
        .put("entries", JSONArray().also { a -> c.entries.forEach { a.put(JSONObject().put("name", it.name).put("note", it.note).put("value", it.value)) } })
        .put("serviceKeys", JSONObject().also { o -> c.serviceKeys.forEach { (k, v) -> o.put(k, v) } })

    private fun fromJson(o: JSONObject): VaultContent {
        val a = o.getJSONArray("entries"); val k = o.getJSONObject("serviceKeys")
        return VaultContent((0 until a.length()).map { a.getJSONObject(it).let { e -> VaultItem(e.getString("name"), e.optString("note"), e.getString("value")) } }, k.keys().asSequence().associateWith { k.getString(it) })
    }

    fun seal(content: VaultContent, password: CharArray, kdf: Kdf = KDF): JSONObject {
        val salt = ByteArray(16).also(random::nextBytes); val nonce = ByteArray(12).also(random::nextBytes)
        val saltB = b64.encodeToString(salt); val nonceB = b64.encodeToString(nonce)
        val key = Backup.deriveKey(password, salt, kdf)
        try {
            val sealed = Backup.gcm(Cipher.ENCRYPT_MODE, key, nonce, aad(kdf, saltB, nonceB), toJson(content).toString().toByteArray())
            return JSONObject().put("v", VERSION)
                .put("kdf", JSONObject().put("alg", "argon2id").put("m", kdf.memoryKiB).put("t", kdf.iterations).put("p", kdf.parallelism).put("salt", saltB))
                .put("cipher", JSONObject().put("alg", "aes-256-gcm").put("nonce", nonceB))
                .put("data", b64.encodeToString(sealed))
        } finally {
            key.fill(0)
        }
    }

    /** @throws BackupException WRONG_PASSWORD_OR_DAMAGED for a wrong password and for a changed block alike (on purpose); NOT_A_BACKUP for a block that is no vault block. */
    fun open(block: JSONObject, password: CharArray): VaultContent {
        try {
            val k = block.getJSONObject("kdf")
            val kdf = Kdf(k.getInt("m"), k.getInt("t"), k.getInt("p"))
            if (block.getInt("v") != VERSION || kdf.memoryKiB !in 8..Kdf.MAX_MEMORY_KIB || kdf.iterations !in 1..Kdf.MAX_ITERATIONS || kdf.parallelism !in 1..Kdf.MAX_PARALLELISM) throw BackupException(BackupError.NOT_A_BACKUP)
            val saltB = k.getString("salt"); val nonceB = block.getJSONObject("cipher").getString("nonce")
            val salt = unb64.decode(saltB); val nonce = unb64.decode(nonceB)
            if (salt.size != 16 || nonce.size != 12) throw BackupException(BackupError.NOT_A_BACKUP)
            val key = Backup.deriveKey(password, salt, kdf)
            try {
                val plain = try { Backup.gcm(Cipher.DECRYPT_MODE, key, nonce, aad(kdf, saltB, nonceB), unb64.decode(block.getString("data"))) } catch (_: Exception) { throw BackupException(BackupError.WRONG_PASSWORD_OR_DAMAGED) }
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

/** What an import writes to the phone. [vault] gets the opened content and returns how many entries were restored. */
interface ExtrasSink {
    fun pinned(keys: List<String>)
    fun instances(list: List<BackupProfile>)
    fun me(p: BackupProfile)
    fun backgrounds(general: ChatBg?, own: Map<String, ChatBg>, images: Map<String, ByteArray>)
    fun providers(list: List<BackupProvider>)
    fun settings(values: Map<String, Any>)
    suspend fun vault(content: VaultContent): Int
}

/** [vaultRestored]: entries of the vault written (-1: the file has no vault block, or it was left out for lack of a password). */
class ExtrasResult(val vaultRestored: Int, val vaultLeftOut: Boolean)

/** All or nothing: the vault block is opened first; with a wrong password [BackupException] is thrown and the [sink] has not been touched. */
suspend fun applyExtras(extras: BackupExtras, vaultPassword: CharArray?, sink: ExtrasSink): ExtrasResult {
    val block = extras.vault
    val opened = if (block != null && vaultPassword != null && vaultPassword.isNotEmpty()) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { VaultSeal.open(block, vaultPassword) } else null // before anything is written; Argon2 (96 MiB) off the main thread
    sink.pinned(extras.pinned); sink.instances(extras.instances); extras.me?.let(sink::me)
    sink.backgrounds(extras.bgGeneral, extras.bgOwn, extras.bgImages); sink.providers(extras.providers); sink.settings(extras.settings)
    return ExtrasResult(opened?.let { sink.vault(it) } ?: -1, block != null && opened == null)
}
