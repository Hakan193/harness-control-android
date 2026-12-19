package io.harnesscontrol.app.keys

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import io.harnesscontrol.app.chat.AesGcmBox
import io.harnesscontrol.app.chat.BoxException
import io.harnesscontrol.app.chat.SecretBox
import java.security.KeyStore
import java.util.Base64
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/** A small place for text by name. On the phone: a private preferences file; in tests: a map. */
interface TextStore {
    fun get(name: String): String?
    fun put(name: String, value: String)
    fun remove(name: String)
}

/**
 * The API keys of the user's own voice providers (dictation, voice). A key is sealed (AES-256-GCM, key in the Android Keystore, see [AndroidServiceKeys])
 * before it is written; the name of the key is part of the seal, so a sealed key moved under another name does not open. Nothing is ever written as plain text.
 */
class ServiceKeys(private val box: SecretBox, private val store: TextStore) {
    fun save(name: String, secret: String) { store.put(name, Base64.getEncoder().encodeToString(box.seal(secret.toByteArray(Charsets.UTF_8), name.toByteArray(Charsets.UTF_8)))) }

    /** The key, or null if there is none, or if what is stored does not open (changed, or the Keystore key is gone). */
    fun load(name: String): String? {
        val raw = store.get(name) ?: return null
        return try { String(box.open(Base64.getDecoder().decode(raw), name.toByteArray(Charsets.UTF_8)), Charsets.UTF_8) } catch (_: BoxException) { null } catch (_: IllegalArgumentException) { null }
    }

    fun has(name: String): Boolean = store.get(name) != null
    fun delete(name: String) = store.remove(name)
}

/** The phone's own place for the keys: sealed with an AES-256 key inside the Android Keystore (never readable), kept in a private preferences file that no backup takes. */
object AndroidServiceKeys {
    private const val ALIAS = "hc-service-keys"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build(),
        )
        return kg.generateKey()
    }

    fun create(ctx: Context): ServiceKeys = ServiceKeys(AesGcmBox { key() }, PrefsText(ctx.getSharedPreferences("hc_service_keys", Context.MODE_PRIVATE)))
}

/** [TextStore] on a preferences file; [prefix] keeps the names of one user of a shared file apart. */
class PrefsText(private val prefs: SharedPreferences, private val prefix: String = "") : TextStore {
    override fun get(name: String): String? = prefs.getString(prefix + name, null)
    override fun put(name: String, value: String) { prefs.edit().putString(prefix + name, value).apply() }
    override fun remove(name: String) { prefs.edit().remove(prefix + name).apply() }
}
