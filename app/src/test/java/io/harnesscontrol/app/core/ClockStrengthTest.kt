package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.roundToInt

/** 0.9.5: "Uhr hinter Nachrichten" quiet / medium / strong. The text keeps 4.5:1 in every step, over the worst point of the clock (a clock drawn in pure white or black, more than the gold it is). */
class ClockStrengthTest {
    private fun ch(c: Int, shift: Int) = c shr shift and 0xFF
    private fun over(top: Int, a: Float, below: Int): Int = listOf(16, 8, 0).fold(0) { acc, s -> acc or ((ch(top, s) * a + ch(below, s) * (1 - a)).roundToInt() shl s) }
    private fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun lum(c: Int) = 0.2126 * lin(ch(c, 16)) + 0.7152 * lin(ch(c, 8)) + 0.0722 * lin(ch(c, 0))
    private fun contrast(a: Int, b: Int) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)

    /** The worst point of the clock in a theme at [calm]: the dark theme's clock at its brightest (white over black), the light theme's at its darkest (black over its ground). */
    private fun worstPoint(dark: Boolean, calm: Float): Int = if (dark) over(0xFFFFFF, calm, 0x000000) else over(0x000000, calm, 0xE6E2DA)

    private fun t(dark: Boolean, n: String) = AppPalette.rgb(dark, n)

    /** Contrast of [text] behind the text of an answer (the screen colour at [veil] over the clock). */
    private fun onVeil(dark: Boolean, text: Int, s: ClockStrength) = contrast(text, over(t(dark, "background"), s.veil, worstPoint(dark, s.calm)))

    /** Contrast of [text] on the own bubble (the colour accent at [ClockStrength.bubble] over the clock). */
    private fun onOwn(dark: Boolean, text: Int, s: ClockStrength) = contrast(text, over(t(dark, "accent"), s.bubble, worstPoint(dark, s.calm)))

    @Test fun theFactorySettingIsTheDraftQuiet() {
        assertEquals(ClockStrength.QUIET, ClockStrength.ofKey(null)); assertEquals(ClockStrength.QUIET, ClockStrength.ofKey("kaputt"))
        assertEquals(0.21f, ClockStrength.QUIET.calm); assertEquals(0.8f, ClockStrength.QUIET.light); assertEquals(1f, ClockStrength.QUIET.bubble); assertEquals(0.77f, ClockStrength.QUIET.veil)
    }

    @Test fun eachStepShowsTheClockStrongerAndLetsItShineThroughTheBubble() {
        val l = ClockStrength.entries
        for (i in 1 until l.size) { assertTrue("calm ${l[i]}", l[i].calm > l[i - 1].calm); assertTrue("light ${l[i]}", l[i].light >= l[i - 1].light); assertTrue("bubble ${l[i]}", l[i].bubble < l[i - 1].bubble); assertTrue("veil ${l[i]}", l[i].veil > l[i - 1].veil) }
        assertEquals(ClockStrength.STRONG, ClockStrength.ofKey(ClockStrength.STRONG.key)); assertEquals(ClockStrength.MEDIUM, ClockStrength.ofKey("medium"))
    }

    @Test fun theTextKeepsFourPointFiveToOneInEveryStepAndBothThemes() {
        for (s in ClockStrength.entries) for (dark in listOf(true, false)) {
            for (n in listOf("foreground", "mutedForeground", "text3")) assertTrue("${s.key} dark=$dark $n on the veil ${onVeil(dark, t(dark, n), s)}", onVeil(dark, t(dark, n), s) >= 4.5)
            for (n in listOf("foreground", "mutedForeground")) assertTrue("${s.key} dark=$dark $n on the own bubble ${onOwn(dark, t(dark, n), s)}", onOwn(dark, t(dark, n), s) >= 4.5)
        }
    }

    // the check has teeth: the strong clock behind a thin veil (half) lets the third text grade fall below 4.5:1
    @Test fun aStrongClockBehindAThinVeilWouldFail() {
        val weak = contrast(t(true, "text3"), over(t(true, "background"), 0.5f, worstPoint(true, ClockStrength.STRONG.calm)))
        assertTrue("weak $weak", weak < 4.5)
    }

    // ---- 0.9.5: text that lies BARE on the clock (no bubble, no veil behind it: the day line, the chip of the changes). The brightest points of the gold clock behind messages:
    // the gold of the dial and the wheels, and a hand or the balance rim over gold (the brightest tone dimmed by [ClockStrength.light], the gold under it as it is); group opacity [ClockStrength.calm] over the ground of the dark theme.
    private val ground get() = AppPalette.rgb(true, "background")
    private fun brightest(s: ClockStrength): List<Int> {
        val gold = ClockModel.GOLD and 0xFFFFFF; val light = ClockModel.GOLD_LIGHT and 0xFFFFFF
        return listOf(over(gold, s.calm, ground), over(over(light, s.light, gold), s.calm, ground))
    }
    private fun bare(n: String, s: ClockStrength) = brightest(s).minOf { contrast(t(true, n), it) }
    private fun bareWith(n: String, calm: Float, light: Float) = brightest(ClockStrength.QUIET).let { _ ->
        val gold = ClockModel.GOLD and 0xFFFFFF; val l = ClockModel.GOLD_LIGHT and 0xFFFFFF
        listOf(over(gold, calm, ground), over(over(l, light, gold), calm, ground)).minOf { contrast(t(true, n), it) }
    }

    @Test fun inQuietAllThreeTextGradesKeepFourPointFiveToOneBareOnTheBrightestPointOfTheClock() {
        for (n in listOf("foreground", "mutedForeground", "text3")) assertTrue("quiet bare $n ${bare(n, ClockStrength.QUIET)}", bare(n, ClockStrength.QUIET) >= 4.5)
    }

    // the check has teeth: the value of the draft (0.30, nothing dimmed on its own) and quiet WITHOUT the extra dimming of the hands both fall below 4.5 at the third grade
    @Test fun theDraftValueAndQuietWithoutTheDimmingOfTheHandsWouldFail() {
        assertTrue("draft 0.30 ${bareWith("text3", 0.30f, 1f)}", bareWith("text3", 0.30f, 1f) < 4.5)
        assertTrue("quiet without the dimming ${bareWith("text3", ClockStrength.QUIET.calm, 1f)}", bareWith("text3", ClockStrength.QUIET.calm, 1f) < 4.5)
    }

    /** Measured on the rendered preview (messen.py: the page of the draft with transparent text, the brightest pixel under each line of text against the real text colour; 32 lines of text; the clock of the preview is composited as one layer like the app does it). */
    private val measured = mapOf(
        ClockStrength.QUIET to listOf(10.61, 7.12, 5.01), // 0.21, hands and balance rim 0.8: worst value of three times of the day
        ClockStrength.MEDIUM to listOf(6.41, 3.57, 2.39), // 0.45, nothing dimmed
        ClockStrength.STRONG to listOf(4.61, 2.43, 1.65), // 0.60, nothing dimmed
    )

    @Test fun theRenderedPreviewHoldsFourPointFiveInQuietAndTheFormulaAgreesWithIt() {
        val names = listOf("foreground", "mutedForeground", "text3")
        for ((i, n) in names.withIndex()) {
            assertTrue("measured quiet $n ${measured.getValue(ClockStrength.QUIET)[i]}", measured.getValue(ClockStrength.QUIET)[i] >= 4.5)
            assertTrue("the formula must not be milder than the picture by more than 0.2 (the picture has the surfaces of the page under some lines): $n ${bare(n, ClockStrength.QUIET)} vs ${measured.getValue(ClockStrength.QUIET)[i]}", bare(n, ClockStrength.QUIET) <= measured.getValue(ClockStrength.QUIET)[i] + 0.2)
        }
    }

    // medium and strong: the bare text would not hold (the picture and the formula agree), so there it lies on a veil or a bubble: answers (veil), own messages (bubble), the day line and the chip (clockVeil)
    @Test fun inMediumAndStrongBareTextFallsBelowFourPointFiveSoTheTextThereHasAProtection() {
        for (s in listOf(ClockStrength.MEDIUM, ClockStrength.STRONG)) {
            val worst = listOf("foreground", "mutedForeground", "text3").minOf { bare(it, s) }
            assertTrue("${s.key} bare $worst", worst < 4.5)
            assertTrue("${s.key} measured ${measured.getValue(s)}", measured.getValue(s).min() < 4.5)
        }
        val root = java.io.File("src/main/java/io/harnesscontrol/app/ui")
        val chat = java.io.File(root, "ChatScreens.kt").readText(); val diff = java.io.File(root, "TurnDiffUi.kt").readText()
        assertTrue("the day line has the veil", Regex("""Text\(text\.uppercase\(\), Modifier\.clockVeil\(\)""").containsMatchIn(chat))
        assertTrue("the chip of the changes has the veil", diff.contains(".clockVeil()"))
        assertTrue("clockVeil does nothing in quiet and veils with the step's own density otherwise", chat.contains("== io.harnesscontrol.app.core.ClockStrength.QUIET) this else this.background(textVeil()"))
    }
}
