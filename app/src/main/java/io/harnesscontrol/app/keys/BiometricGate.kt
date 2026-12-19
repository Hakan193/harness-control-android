package io.harnesscontrol.app.keys

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/** Fingerprint/face check bound to one cryptographic operation (key use). */
class BiometricGate(private val activity: FragmentActivity) {
    fun available(): Boolean =
        BiometricManager.from(activity).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    /** The phone has a screen lock (PIN, pattern, password) that can stand in for the fingerprint. */
    fun credentialAvailable(): Boolean =
        BiometricManager.from(activity).canAuthenticate(DEVICE_CREDENTIAL) == BiometricManager.BIOMETRIC_SUCCESS

    /** Some way to prove "it is me" exists: the fingerprint, or, if [allowCredential], the screen lock. */
    fun usable(allowCredential: Boolean): Boolean = available() || (allowCredential && credentialAvailable())

    /**
     * Only "is it the owner?", not tied to a key (opening the vault page, lifting the app cover). True if confirmed. With [allowCredential] the screen lock
     * is accepted too (the text of the cancel button is then not used: the system shows its own).
     */
    suspend fun confirmPlain(title: String, cancelText: String, allowCredential: Boolean): Boolean =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (cont.isActive) cont.resume(true)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (cont.isActive) cont.resume(false)
                        }
                    },
                )
                val auth = authenticators(android.os.Build.VERSION.SDK_INT, allowCredential, available())
                val b = BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(auth)
                if ((auth and DEVICE_CREDENTIAL) == 0) b.setNegativeButtonText(cancelText) // the system forbids a cancel text together with the screen lock
                prompt.authenticate(b.build())
                cont.invokeOnCancellation { prompt.cancelAuthentication() }
            }
        }

    /** Returns the unlocked [BiometricPrompt.CryptoObject], or null if the user cancelled or it failed. */
    suspend fun confirm(crypto: BiometricPrompt.CryptoObject, title: String, cancelText: String): BiometricPrompt.CryptoObject? =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(activity),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            if (cont.isActive) cont.resume(result.cryptoObject)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (cont.isActive) cont.resume(null)
                        }
                    },
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setNegativeButtonText(cancelText)
                    .setAllowedAuthenticators(BIOMETRIC_STRONG)
                    .build()
                prompt.authenticate(info, crypto)
                cont.invokeOnCancellation { prompt.cancelAuthentication() }
            }
        }

    companion object {
        /**
         * Which proofs the prompt accepts. Fingerprint or face alone; with the screen lock allowed also the screen lock. Android 9 and 10 do not accept the two together:
         * there the fingerprint alone is used if there is one, else the screen lock alone.
         */
        fun authenticators(sdk: Int, allowCredential: Boolean, biometricAvailable: Boolean): Int = when {
            !allowCredential -> BIOMETRIC_STRONG
            sdk in 28..29 -> if (biometricAvailable) BIOMETRIC_STRONG else DEVICE_CREDENTIAL
            else -> BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        }
    }
}
