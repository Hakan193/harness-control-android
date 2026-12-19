package io.harnesscontrol.app.keys

import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import org.junit.Assert.assertEquals
import org.junit.Test

class BiometricChoiceTest {
    @Test fun withoutTheFallbackOnlyTheFingerprintCounts() {
        for (sdk in listOf(26, 28, 29, 30, 36)) assertEquals("sdk $sdk", BIOMETRIC_STRONG, BiometricGate.authenticators(sdk, false, true))
    }

    @Test fun withTheFallbackBothAreAcceptedWhereAndroidAllowsIt() {
        for (sdk in listOf(26, 27, 30, 36)) assertEquals("sdk $sdk", BIOMETRIC_STRONG or DEVICE_CREDENTIAL, BiometricGate.authenticators(sdk, true, true))
    }

    @Test fun onAndroid9And10TheTwoAreNeverAskedTogether() {
        for (sdk in listOf(28, 29)) {
            assertEquals(BIOMETRIC_STRONG, BiometricGate.authenticators(sdk, true, true))
            assertEquals(DEVICE_CREDENTIAL, BiometricGate.authenticators(sdk, true, false))
        }
    }
}
