package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The theme colours against a small reference table: the hex values written next to the numbers in the style sheet the colours come from. */
class AppPaletteTest {
    // 0.9.5: the look "Ruhe". The old tests held the earth-orange / near-black palette of 0.9.4 and are replaced by the draft's own hex values (dark: exactly, light: our own derivation).
    @Test fun darkPaletteIsTheDraftsTable() {
        val ref = mapOf(
            "background" to 0x12100E, "card" to 0x1A1714, "muted" to 0x241F1A, "accent" to 0x302A23, "border" to 0x352F27, "input" to 0x756C5C,
            "foreground" to 0xF3EDE1, "mutedForeground" to 0xCDC5B6, "text3" to 0xA59D8E, "primary" to 0xDDAA4B, "primaryForeground" to 0x1C1306, "goldRand" to 0x644F29,
        )
        for ((t, hex) in ref) assertEquals("dark $t", hex, AppPalette.rgb(true, t))
    }

    @Test fun lightPaletteKeepsTheRolesOfTheDark() {
        val ref = mapOf("background" to 0xF6F1E6, "card" to 0xFBF8F0, "foreground" to 0x1F1A12, "primary" to 0x7A4F08, "primaryForeground" to 0xFFF8E8, "input" to 0x8C8068, "text3" to 0x675D4B)
        for ((t, hex) in ref) assertEquals("light $t", hex, AppPalette.rgb(false, t))
    }

    @Test fun hslRoundTripGivesTheHexBack() {
        for (hex in listOf(0x12100E, 0xDDAA4B, 0xF3EDE1, 0x000000, 0xFFFFFF, 0x756C5C, 0x1C1306)) assertEquals(hex, hslToRgb(rgbToHsl(hex)))
    }

    @Test fun conversionOfKnownColours() {
        assertEquals(0xFF0000, hslToRgb(Hsl(0.0, 100.0, 50.0)))
        assertEquals(0x00FF00, hslToRgb(Hsl(120.0, 100.0, 50.0)))
        assertEquals(0x0000FF, hslToRgb(Hsl(240.0, 100.0, 50.0)))
        assertEquals(0xFFFFFF, hslToRgb(Hsl(0.0, 0.0, 100.0)))
        assertEquals(0x000000, hslToRgb(Hsl(300.0, 50.0, 0.0)))
        assertEquals(0x808080, hslToRgb(Hsl(77.0, 0.0, 50.2)))
        assertEquals(0xFF0000, hslToRgb(Hsl(360.0, 100.0, 50.0))) // 360 is red again
    }

    @Test fun bothPalettesHaveTheSameTokens() = assertEquals(AppPalette.light.keys, AppPalette.dark.keys)

    @Test fun textOnPrimaryIsReadable() {
        // contrast of the button text on the button, both themes: at least 4.5:1 (WCAG AA)
        fun lum(rgb: Int): Double {
            fun c(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
            return 0.2126 * c((rgb shr 16) and 255) + 0.7152 * c((rgb shr 8) and 255) + 0.0722 * c(rgb and 255)
        }
        for (dark in listOf(false, true)) {
            val a = lum(AppPalette.rgb(dark, "primary")); val b = lum(AppPalette.rgb(dark, "primaryForeground"))
            val ratio = (maxOf(a, b) + 0.05) / (minOf(a, b) + 0.05)
            assertTrue("dark=$dark ratio=$ratio", ratio >= 4.5)
        }
    }

    @Test fun fontLicenceIsShippedInTheAppAndNamedInTheNotice() {
        val root = File("src/main")
        assertTrue(File(root, "assets/licenses/OFL.txt").readText().contains("SIL OPEN FONT LICENSE Version 1.1"))
        assertTrue(File(root, "res/font/geist.ttf").length() > 10_000 && File(root, "res/font/literata.ttf").length() > 10_000 && File(root, "res/font/geist_mono.ttf").length() > 10_000)
        val notice = File("../NOTICE").readText()
        assertTrue(notice.contains("Geist") && notice.contains("Literata") && notice.contains("OFL"))
        assertTrue(File(root, "assets/licenses/OFL.txt").readText().contains("Literata Project Authors"))
    }
}
