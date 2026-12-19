package io.harnesscontrol.app.keys

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import io.harnesscontrol.app.share.deviceIdOf
import io.harnesscontrol.app.ssh.EcSignerHandler
import org.connectbot.sshlib.SshSigning
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.Base64

/** Who this installation is: the short id, its public key as a line for authorized_keys, and where the secret half lives. */
class DeviceIdentity(val id: String, val publicLine: String, val publicBlob: ByteArray, val strongBox: Boolean)

/**
 * The key pair of this installation, ECDSA P-256 in the Android Keystore (in the StrongBox chip if the phone has one), made on first use, never
 * readable and never in a backup. The id HC-XXXX-XXXX is a short form of the public key's fingerprint; the same key signs the login of a guest.
 */
object DeviceKey {
    private const val ALIAS = "hc-device"
    const val KEY_ID = "device" // what a guest server entry names as its key

    private fun store() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generate() {
        fun spec(strong: Boolean) = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1")).setDigests(KeyProperties.DIGEST_SHA256)
            .apply { if (strong && Build.VERSION.SDK_INT >= 28) setIsStrongBoxBacked(true) }.build()
        for (strong in listOf(true, false)) {
            try {
                KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply { initialize(spec(strong)) }.generateKeyPair()
                return
            } catch (e: StrongBoxUnavailableException) {
                // no StrongBox on this phone: the normal secure hardware or the system's Keystore does it
            } catch (e: Exception) {
                if (!strong) throw e
            }
        }
    }

    /** Makes the key if it is not there yet. Takes a moment the first time (hardware): call it off the main thread. */
    fun identity(): DeviceIdentity {
        val ks = store()
        if (!ks.containsAlias(ALIAS)) generate()
        val pub: PublicKey = ks.getCertificate(ALIAS).publicKey
        val blob = SshSigning.encodePublicKeyBlob(pub)
        val line = "${EcSignerHandler.ALGORITHM} ${Base64.getEncoder().encodeToString(blob)} hc-device"
        return DeviceIdentity(deviceIdOf(pub.encoded), line, blob, inStrongBox(ks.getKey(ALIAS, null) as PrivateKey))
    }

    private fun inStrongBox(k: PrivateKey): Boolean = try {
        val info = KeyFactory.getInstance(k.algorithm, "AndroidKeyStore").getKeySpec(k, KeyInfo::class.java)
        if (Build.VERSION.SDK_INT >= 31) info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX else false
    } catch (_: Exception) {
        false
    }

    /** DER signature of [data] with the device key (for the SSH login of a guest). */
    fun sign(data: ByteArray): ByteArray {
        val pk = store().getKey(ALIAS, null) as PrivateKey
        return Signature.getInstance("SHA256withECDSA").apply { initSign(pk); update(data) }.sign()
    }

    fun handler() = EcSignerHandler(identity().publicBlob) { sign(it) }
}
