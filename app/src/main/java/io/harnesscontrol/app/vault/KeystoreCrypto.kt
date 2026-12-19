package io.harnesscontrol.app.vault

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricPrompt
import io.harnesscontrol.app.keys.BiometricGate
import io.harnesscontrol.app.keys.PromptTexts
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * The vault key: AES-256-GCM made inside the Android Keystore, never readable by the app. If the phone has a fingerprint or face set up when the key is made,
 * every single use (each seal, each release) needs it, bound to that one operation. Without one the key is still in the Keystore, and the vault page asks the
 * screen lock instead (see AutoLock). A new fingerprint on the phone makes the key unusable on purpose: [VaultException] "invalidated".
 */
class KeystoreVaultCrypto(private val gate: () -> BiometricGate?, private val texts: () -> PromptTexts) : VaultCrypto {
    private val ks: KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun key(): SecretKey {
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val biometric = gate()?.available() == true
        val b = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        if (biometric) {
            b.setUserAuthenticationRequired(true)
            b.setInvalidatedByBiometricEnrollment(true)
            if (Build.VERSION.SDK_INT >= 30) b.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            else @Suppress("DEPRECATION") b.setUserAuthenticationValidityDurationSeconds(-1)
        }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(b.build())
        return kg.generateKey()
    }

    private fun needsFingerprint(k: SecretKey): Boolean =
        (SecretKeyFactory.getInstance(k.algorithm, "AndroidKeyStore").getKeySpec(k, KeyInfo::class.java) as KeyInfo).isUserAuthenticationRequired

    /** The cipher after the user has said yes (or at once if the key needs no fingerprint); null if the user said no. */
    private suspend fun ready(k: SecretKey, c: Cipher): Cipher? {
        if (!needsFingerprint(k)) return c
        val g = gate() ?: return null
        val t = texts()
        return g.confirm(BiometricPrompt.CryptoObject(c), t.title, t.cancel)?.cipher
    }

    override suspend fun seal(plain: ByteArray, aad: ByteArray): ByteArray? = try {
        val k = key()
        val c = ready(k, Cipher.getInstance(TRANSFORM).apply { init(Cipher.ENCRYPT_MODE, k) }) ?: return null
        c.updateAAD(aad)
        c.iv + c.doFinal(plain)
    } catch (_: KeyPermanentlyInvalidatedException) {
        throw VaultException("invalidated")
    }

    override suspend fun open(sealed: ByteArray, aad: ByteArray): ByteArray? = try {
        val k = key()
        if (sealed.size < IV + 16) throw VaultException("damaged")
        val c = ready(k, Cipher.getInstance(TRANSFORM).apply { init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, sealed, 0, IV)) }) ?: return null
        c.updateAAD(aad)
        c.doFinal(sealed, IV, sealed.size - IV)
    } catch (_: KeyPermanentlyInvalidatedException) {
        throw VaultException("invalidated")
    }

    companion object {
        private const val ALIAS = "hc-vault"
        private const val TRANSFORM = "AES/GCM/NoPadding"
        private const val IV = 12
    }
}
