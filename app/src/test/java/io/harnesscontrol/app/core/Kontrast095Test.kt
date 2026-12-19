package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

/**
 * 0.9.5: the contrast values of the look "Ruhe" against the table of the draft and against the rules of the owner:
 * text at least 4.5:1, borders of controls at least 3:1 (WCAG 1.4.11). Both themes are checked; the draft is dark only, the light theme is our own derivation and must hold the same minima.
 */
class Kontrast095Test {
    private fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun lum(c: Int) = 0.2126 * lin(c shr 16 and 0xFF) + 0.7152 * lin(c shr 8 and 0xFF) + 0.0722 * lin(c and 0xFF)
    private fun ratio(a: Int, b: Int) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)
    private fun d(t: String) = AppPalette.rgb(true, t)
    private fun l(t: String) = AppPalette.rgb(false, t)

    /** The draft's table (section 3), dark: text grades on the four grounds. */
    @Test fun darkTextTableOfTheDraft() {
        val grounds = listOf("background", "card", "muted", "accent")
        val rows = mapOf("foreground" to listOf(16.28, 15.31, 14.01, 12.16), "mutedForeground" to listOf(11.08, 10.42, 9.53, 8.28), "text3" to listOf(7.06, 6.64, 6.08, 5.28), "primary" to listOf(8.97, 8.44, 7.72, 6.70))
        for ((fg, want) in rows) grounds.forEachIndexed { i, g -> assertEquals("$fg on $g", want[i], ratio(d(fg), d(g)), 0.02) }
        assertEquals(8.67, ratio(d("primaryForeground"), d("primary")), 0.02) // dark text on the gold button
    }

    @Test fun controlBordersKeepThreeToOne() {
        for (g in listOf("background", "card", "muted")) assertTrue("dark input on $g ${ratio(d("input"), d(g))}", ratio(d("input"), d(g)) >= 3.0)
        for (g in listOf("background", "card")) assertTrue("light input on $g ${ratio(l("input"), l(g))}", ratio(l("input"), l(g)) >= 3.0)
    }

    @Test fun everyTextGradeKeepsFourPointFiveInBothThemes() {
        for (dark in listOf(true, false)) {
            fun t(n: String) = AppPalette.rgb(dark, n)
            for (fg in listOf("foreground", "mutedForeground", "text3", "primaryText")) for (g in listOf("background", "card", "muted", "accent"))
                assertTrue("dark=$dark $fg on $g ${ratio(t(fg), t(g))}", ratio(t(fg), t(g)) >= 4.5)
            assertTrue("dark=$dark on the accent button ${ratio(t("primaryForeground"), t("primary"))}", ratio(t("primaryForeground"), t("primary")) >= 4.5)
            assertTrue("dark=$dark error text ${ratio(t("destructiveForeground"), t("destructive"))}", ratio(t("destructiveForeground"), t("destructive")) >= 4.5)
        }
    }

    // the check has teeth: the third grade of the dark theme on the light ground (and the other way round) would fail
    @Test fun aGradeOfTheOtherThemeWouldFail() { assertTrue(ratio(d("text3"), l("background")) < 4.5); assertTrue(ratio(l("text3"), d("background")) < 4.5) }

    // the sizes the draft needs: the smallest text is 14 sp; a Test on the numbers, so that a smaller one turns it red
    @Test fun theSmallestTextOfTheDraftIs14() { assertEquals(14, ThemaWerte.SCHRIFT_KLEINSTE_SP) }

    // the font scale: sizes are in sp, the system scales them up to 200 %; a size in dp or px would not follow. The check reads the typography source.
    @Test fun noTextSizeInTheThemeIsInDpOrPx() {
        val src = java.io.File("src/main/java/io/harnesscontrol/app/ui/Theme.kt").readText()
        assertTrue(Regex("""fontSize = size\.sp""").containsMatchIn(src))
        assertTrue(!Regex("""fontSize\s*=\s*[0-9.]+\.dp""").containsMatchIn(src))
    }
}
