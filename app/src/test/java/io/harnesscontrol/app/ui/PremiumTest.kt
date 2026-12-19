package io.harnesscontrol.app.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.9.5: the form language of the look "Ruhe": 14 (code block, thumbnails), 24 (cards), 28 (dialogs); a hairline of 1 dp, no shadow. Before: 8 / 14 / 22, hairline 0.5 dp at 35 % gold, shadow 2 dp. */
class PremiumTest {
    @Test fun theFormLanguageIs14_24_28() { assertEquals(listOf(14, 24, 28), listOf(Premium.RADIUS_SMALL, Premium.RADIUS_CARD, Premium.RADIUS_BIG)) }

    @Test fun theThemeUsesIt() {
        assertEquals(RoundedCornerShape(14.dp), AppShapes.small); assertEquals(RoundedCornerShape(24.dp), AppShapes.medium)
        assertEquals(RoundedCornerShape(24.dp), AppShapes.large); assertEquals(RoundedCornerShape(28.dp), AppShapes.extraLarge)
    }

    @Test fun cardsHaveAHairlineAndNoShadow() { assertEquals(1f, Premium.HAIRLINE_DP, 0f); assertEquals(0f, Premium.CARD_ELEVATION_DP, 0f) }

    @Test fun theLabelsBreatheALittle() { assertEquals(0.02f, Premium.LABEL_TRACKING_EM, 0f) }
}
