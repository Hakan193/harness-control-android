package io.harnesscontrol.app.fs

import io.harnesscontrol.app.voice.SpeechRate
import org.junit.Assert.assertEquals
import org.junit.Test

/** reading speed. */
class FsSpeechRateTest {
    // --- 15
    @Test fun theSpeedIsKeptBetweenHalfAndDouble() {
        assertEquals(0.5f, SpeechRate.clamp(0.1f), 0f); assertEquals(0.5f, SpeechRate.clamp(0.5f), 0f)
        assertEquals(2f, SpeechRate.clamp(3f), 0f); assertEquals(2f, SpeechRate.clamp(2f), 0f)
    }

    @Test fun theSpeedSnapsToQuarterSteps() {
        assertEquals(1f, SpeechRate.clamp(1.1f), 0f); assertEquals(1.25f, SpeechRate.clamp(1.13f), 0f); assertEquals(1.75f, SpeechRate.clamp(1.7f), 0f)
    }

    @Test fun theStandardIsNormalSpeedAndTheSliderHasFiveStepsInBetween() {
        assertEquals(1f, SpeechRate.DEFAULT, 0f)
        assertEquals(((SpeechRate.MAX - SpeechRate.MIN) / SpeechRate.STEP).toInt() - 1, SpeechRate.STEPS)
    }

    @Test fun aStoredSpeedComesBackAndGarbageIsNormalSpeed() {
        assertEquals(1.5f, SpeechRate.fromStore("1.5"), 0f); assertEquals(2f, SpeechRate.fromStore("9"), 0f)
        for (bad in listOf(null, "", "fast", "NaN", "Infinity")) assertEquals(bad, 1f, SpeechRate.fromStore(bad), 0f)
    }
}
