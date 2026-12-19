package io.harnesscontrol.app.keys

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.os.Build
import androidx.biometric.BiometricPrompt
import io.harnesscontrol.app.core.KeyIndex
import io.harnesscontrol.app.core.KeyKind
import io.harnesscontrol.app.core.StoredKey
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.EcSignerHandler
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeyCancelled : Exception()
class KeyInvalidated : Exception()

/** Texts for the fingerprint prompt, passed in so this class needs no Android resources. */
class PromptTexts(val title: String, val cancel: String)

/**
 * Access keys. Generated keys: ECDSA P-256 created inside the Android Keystore, never exportable.
 * Imported keys: the file text is stored only AES-256-GCM encrypted with a Keystore key.
 * If the phone has fingerprint/face set up, every use of a key needs it ([StoredKey.biometric]).
 */
class KeyVault(private val index: KeyIndex, private val texts: () -> PromptTexts) {
    private val ks: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val b64 = Base64.getEncoder()

    var keys: List<StoredKey> = index.load()
        private set

    private fun commit(list: List<StoredKey>) {
        keys = list
        index.save(list)
    }

    private fun spec(alias: String, purposes: Int, biometric: Boolean): KeyGenParameterSpec.Builder {
        val b = KeyGenParameterSpec.Builder(alias, purposes)
        if (biometric) {
            b.setUserAuthenticationRequired(true)
            if (Build.VERSION.SDK_INT >= 30) {
                b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            } else {
                @Suppress("DEPRECATION")
                b.setUserAuthenticationValidityDurationSeconds(-1)
            }
        }
        return b
    }

    private fun comment(label: String) = "harness-control-" + label.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    fun generateEc(label: String, gate: BiometricGate?): StoredKey {
        val id = UUID.randomUUID().toString()
        val biometric = gate?.available() == true
        val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore")
        gen.initialize(
            spec("hc-ec-$id", KeyProperties.PURPOSE_SIGN, biometric)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build(),
        )
        val pub = gen.generateKeyPair().public
        val blob = SshSigning.encodePublicKeyBlob(pub)
        val key = StoredKey(id, label, KeyKind.KEYSTORE_EC, "$ECDSA ${b64.encodeToString(blob)} ${comment(label)}", biometric)
        commit(keys + key)
        return key
    }

    /** Throws if the text is not a readable private key (or the passphrase is wrong), or [KeyCancelled]. */
    suspend fun importKey(label: String, text: String, passphrase: String?, gate: BiometricGate?): StoredKey {
        val pair = SshKeys.decodePemPrivateKey(text, passphrase)
        val pub = SshSigning.encodePublicKey(pair)
        return store(label, text, !passphrase.isNullOrEmpty(), "${pub.algorithmName} ${b64.encodeToString(pub.publicKeyBlob)} ${comment(label)}", gate)
    }

    /** A key from a backup: the text is stored as it was (still passphrase-protected if it was), nothing is decoded, no passphrase is asked. */
    suspend fun restoreImported(label: String, text: String, needsPassphrase: Boolean, publicLine: String, gate: BiometricGate?): StoredKey =
        store(label, text, needsPassphrase, publicLine, gate)

    private suspend fun store(label: String, text: String, needsPassphrase: Boolean, publicLine: String, gate: BiometricGate?): StoredKey {
        val id = UUID.randomUUID().toString()
        val biometric = gate?.available() == true
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            spec("hc-aes-$id", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT, biometric)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        val aes: SecretKey = kg.generateKey()
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, aes) }
            val ready = if (biometric) unlock(gate, BiometricPrompt.CryptoObject(c))?.cipher ?: throw KeyCancelled() else c
            val enc = ready.doFinal(text.toByteArray(Charsets.UTF_8))
            val key = StoredKey(id, label, KeyKind.IMPORTED, publicLine, biometric, needsPassphrase = needsPassphrase, iv = ready.iv, cipher = enc)
            commit(keys + key)
            return key
        } catch (e: Exception) {
            ks.deleteEntry("hc-aes-$id")
            throw e
        }
    }

    fun delete(key: StoredKey) {
        try {
            ks.deleteEntry(if (key.kind == KeyKind.KEYSTORE_EC) "hc-ec-${key.id}" else "hc-aes-${key.id}")
        } catch (_: Exception) {
            // already gone
        }
        commit(keys.filter { it.id != key.id })
    }

    /** Login data for [key]. Throws [KeyCancelled] (user said no) or [KeyInvalidated] (new fingerprint was added to the phone). */
    suspend fun authFor(key: StoredKey, passphrase: String?, gate: BiometricGate?): Auth {
        try {
            return when (key.kind) {
                KeyKind.KEYSTORE_EC -> {
                    val blob = Base64.getDecoder().decode(key.publicLine.split(' ')[1])
                    Auth.Handler(EcSignerHandler(blob) { data -> signDer(key, gate, data) })
                }
                KeyKind.IMPORTED -> {
                    val aes = ks.getKey("hc-aes-${key.id}", null) as SecretKey
                    val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, aes, GCMParameterSpec(128, key.iv)) }
                    val ready = if (key.biometric) unlock(gate ?: throw KeyCancelled(), BiometricPrompt.CryptoObject(c))?.cipher ?: throw KeyCancelled() else c
                    Auth.KeyText(String(ready.doFinal(key.cipher), Charsets.UTF_8), passphrase)
                }
            }
        } catch (e: KeyPermanentlyInvalidatedException) {
            throw KeyInvalidated()
        }
    }

    internal suspend fun unlock(gate: BiometricGate, crypto: BiometricPrompt.CryptoObject) =
        texts().let { gate.confirm(crypto, it.title, it.cancel) }

    /** DER signature from the Keystore key; the private key never leaves the secure hardware/OS. Null if cancelled. */
    private suspend fun signDer(key: StoredKey, gate: BiometricGate?, data: ByteArray): ByteArray? {
        val pk = ks.getKey("hc-ec-${key.id}", null) as PrivateKey
        val s = Signature.getInstance("SHA256withECDSA").apply { initSign(pk) }
        val ready = if (key.biometric) unlock(gate ?: return null, BiometricPrompt.CryptoObject(s))?.signature ?: return null else s
        ready.update(data)
        return ready.sign()
    }

    companion object {
        const val ECDSA = EcSignerHandler.ALGORITHM
    }
}
