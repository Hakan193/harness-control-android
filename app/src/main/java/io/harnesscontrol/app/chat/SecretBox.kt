package io.harnesscontrol.app.chat

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Seals bytes so that they are unreadable and unchangeable without the key. [aad] is checked but not stored. */
interface SecretBox {
    fun seal(plain: ByteArray, aad: ByteArray): ByteArray
    fun open(sealed: ByteArray, aad: ByteArray): ByteArray
}

class BoxException : Exception()

/**
 * AES-256-GCM. On the phone the key is an Android Keystore key (never readable, see [io.harnesscontrol.app.keys.HistoryKey]),
 * in tests a plain key. Each piece gets its own random nonce, written in front of the cipher text.
 */
class AesGcmBox(private val key: () -> SecretKey) : SecretBox {
    private val random = SecureRandom()

    override fun seal(plain: ByteArray, aad: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        // The Keystore insists on choosing the nonce itself; a plain JVM key accepts that too.
        c.init(Cipher.ENCRYPT_MODE, key())
        c.updateAAD(aad)
        return c.iv + c.doFinal(plain)
    }

    override fun open(sealed: ByteArray, aad: ByteArray): ByteArray {
        if (sealed.size < IV + TAG) throw BoxException()
        try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG * 8, sealed, 0, IV))
            c.updateAAD(aad)
            return c.doFinal(sealed, IV, sealed.size - IV)
        } catch (e: Exception) {
            throw BoxException()
        }
    }

    private companion object {
        const val IV = 12
        const val TAG = 16
    }
}
