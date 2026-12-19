package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "the gold a little orange-gold": 5 to 8 degrees of hue towards orange (30), saturation and value about as before. */
class ClockGoldTest {
    private val oldGold = 0xFFD4AF37.toInt(); private val oldLight = 0xFFEBCB6B.toInt(); private val oldDark = 0xFF8E7424.toInt()

    private fun hsv(argb: Int): Triple<Double, Double, Double> {
        val r = (argb shr 16 and 0xFF) / 255.0; val g = (argb shr 8 and 0xFF) / 255.0; val b = (argb and 0xFF) / 255.0
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b); val d = mx - mn
        val h = when { d == 0.0 -> 0.0; mx == r -> 60 * (((g - b) / d) % 6); mx == g -> 60 * ((b - r) / d + 2); else -> 60 * ((r - g) / d + 4) }
        return Triple((h + 360) % 360, if (mx == 0.0) 0.0 else d / mx, mx)
    }

    private fun check(old: Int, now: Int) {
        val (ho, so, vo) = hsv(old); val (hn, sn, vn) = hsv(now)
        assertTrue("hue $hn must lie between orange (30) and the old gold ($ho)", hn > 30.0 && hn < ho)
        assertTrue("hue moved by ${ho - hn}, wanted 5 to 8 degrees", ho - hn in 5.0..8.0)
        assertEquals(so, sn, 0.05); assertEquals(vo, vn, 0.05)
    }

    @Test fun theGoldIsWarmerTowardsOrange() = check(oldGold, ClockModel.GOLD)
    @Test fun theLightShadeIsWarmerToo() = check(oldLight, ClockModel.GOLD_LIGHT)
    @Test fun theDarkShadeIsWarmerToo() = check(oldDark, ClockModel.GOLD_DARK)
    @Test fun theOldGoldWouldFailTheCheck() = assertTrue(runCatching { check(oldGold, oldGold) }.isFailure) // the check has teeth: no move, no pass
}
