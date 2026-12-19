package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.AppPalette
import io.harnesscontrol.app.core.ChatBg
import io.harnesscontrol.app.core.ThemaWerte
import io.harnesscontrol.app.md.MdColor
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * "the clock more visible, the chats more transparent". The text must keep 4.5:1 (WCAG AA) over the lightest and the darkest
 * point of the background, in both themes (the dark one for the gold clock, the light one for the classic clock).
 *
 * 0.9.5 ("Ruhe", chosen by): the answers have no bubble any more; behind their text the clock is veiled (the screen colour at TEXT_SCHLEIER),
 * the own message is a bubble in the colour `accent` (s3). So "others" is now the veil, "mine" the accent bubble. The 4.5:1 rule is kept for both, over the same points.
 * The two look tests at the end (translucent bubbles, clock at least 0.45) held the old look and are replaced by the draft's values (bubbles cover, clock 0.3 with a veil); that is a visible
 * departure from "clock more visible" of 17.12..
 */
class ChatBubbleContrastTest {
    private fun ch(c: Int, shift: Int) = c shr shift and 0xFF
    private fun over(top: Int, a: Float, below: Int): Int = listOf(16, 8, 0).fold(0) { acc, s -> acc or ((ch(top, s) * a + ch(below, s) * (1 - a)).roundToInt() shl s) }
    private fun lin(v: Int): Double = (v / 255.0).let { if (it <= 0.03928) it / 12.92 else ((it + 0.055) / 1.055).pow(2.4) }
    private fun lum(c: Int) = 0.2126 * lin(ch(c, 16)) + 0.7152 * lin(ch(c, 8)) + 0.0722 * lin(ch(c, 0))
    private fun contrast(a: Int, b: Int) = (maxOf(lum(a), lum(b)) + 0.05) / (minOf(lum(a), lum(b)) + 0.05)

    /** The lightest and the darkest point of the clock backdrop in a theme, as drawn once there are messages (the clock dimmed to CLOCK_CALM over its ground). */
    private fun points(dark: Boolean): List<Int> = if (dark) listOf(0x000000, over(0xFFFFFF, CLOCK_CALM, 0x000000)) else listOf(0xF8F6F1, over(0x000000, CLOCK_CALM, 0xE6E2DA))

    /** [alpha]: opacity of the own bubble; [veil]: opacity of the screen colour behind the text of answers. */
    private fun worst(dark: Boolean, alpha: Float, text: Int = AppPalette.rgb(dark, "foreground"), at: List<Int> = points(dark), veil: Float = ThemaWerte.TEXT_SCHLEIER): Double {
        fun t(n: String) = AppPalette.rgb(dark, n)
        val surface = t("background")
        val layers = listOf(surface to veil, t("accent") to alpha) // answers: the veil; own message: the bubble
        return layers.flatMap { (colour, a) -> at.map { contrast(text, over(colour, a, it)) } }.min()
    }

    private fun worstColour(c: MdColor, dark: Boolean, alpha: Float) = worst(dark, alpha, if (dark) c.dark else c.light)

    @Test fun darkBubblesKeepTheContrastOverTheClock() = assertTrue("worst ${worst(true, ChatBg.BUBBLE_ALPHA)}", worst(true, ChatBg.BUBBLE_ALPHA) >= 4.5)
    @Test fun lightBubblesKeepTheContrastOverTheClassicClock() = assertTrue("worst ${worst(false, ChatBg.BUBBLE_ALPHA)}", worst(false, ChatBg.BUBBLE_ALPHA) >= 4.5)

    // the colours of a message (`{rot}text{/rot}`). Dark theme: each keeps 4.5:1 on the bubbles over the lightest and the darkest point of the background.
    // Light theme: (a) 4.5:1 on the bubbles over the plain page and (b) 3:1 over the darkest point of the clock, and (c) they must still look like colours.
    @Test fun everyDarkThemeColourKeepsTheContrastOnTheBubbles() {
        for (c in MdColor.values()) assertTrue("${c.tag} worst ${worstColour(c, true, ChatBg.BUBBLE_ALPHA)}", worstColour(c, true, ChatBg.BUBBLE_ALPHA) >= 4.5)
    }
    @Test fun everyLightThemeColourIsReadableOnThePageAndOnTheClock() {
        for (c in MdColor.values()) {
            val page = worst(false, ChatBg.BUBBLE_ALPHA, c.light, listOf(points(false)[0])); val clock = worst(false, ChatBg.BUBBLE_ALPHA, c.light, listOf(points(false)[1]))
            assertTrue("${c.tag} on the page $page", page >= 4.5); assertTrue("${c.tag} on the clock $clock", clock >= 3.0)
        }
    }

    private fun rgb(c: Int) = doubleArrayOf(ch(c, 16).toDouble(), ch(c, 8).toDouble(), ch(c, 0).toDouble())
    private fun apart(a: Int, b: Int) = rgb(a).zip(rgb(b)).sumOf { (x, y) -> (x - y) * (x - y) }.let { Math.sqrt(it) }
    private fun saturation(c: Int) = rgb(c).let { v -> if (v.max() == 0.0) 0.0 else (v.max() - v.min()) / v.max() }

    // (c) saturated (HSV 0.6), 70 away from the normal text (100 cannot be had for green and gold together with (a) and (b): the best green is 74, the best gold 77), 60 from each other
    @Test fun lightThemeColoursLookLikeColours() {
        val text = AppPalette.rgb(false, "foreground"); val all = MdColor.values()
        for (c in all) { assertTrue("${c.tag} saturation ${saturation(c.light)}", saturation(c.light) >= 0.6); assertTrue("${c.tag} from the text ${apart(c.light, text)}", apart(c.light, text) >= 70.0) }
        for (a in all) for (b in all) if (a.ordinal < b.ordinal) assertTrue("${a.tag}/${b.tag} ${apart(a.light, b.light)}", apart(a.light, b.light) >= 60.0)
    }
    // the check has teeth: the light theme's colours on the dark theme's bubbles (and the other way round) fail
    @Test fun aColourOfTheOtherThemeWouldFail() { for (c in MdColor.values()) { assertTrue(c.tag, worst(true, ChatBg.BUBBLE_ALPHA, c.light) < 4.5); assertTrue(c.tag, worst(false, ChatBg.BUBBLE_ALPHA, c.dark) < 4.5) } }

    // the draft's numbers are pinned: the own bubble covers, the clock is calm behind messages and veiled behind the text of answers
    @Test fun ownBubblesCoverTheClock() = assertTrue("alpha ${ChatBg.BUBBLE_ALPHA}", ChatBg.BUBBLE_ALPHA == 1f)
    @Test fun theClockIsCalmBehindMessagesAndStillVeiled() { assertTrue("calm $CLOCK_CALM", CLOCK_CALM in 0.2f..0.35f); assertTrue("veil ${ThemaWerte.TEXT_SCHLEIER}", ThemaWerte.TEXT_SCHLEIER in 0.6f..0.85f) }

    // the check has teeth: without the veil the third text grade (time, labels) fails over the lightest point of the clock, with the veil it keeps 4.5:1
    @Test fun withoutTheVeilTheThirdTextGradeWouldFail() {
        val text3 = AppPalette.rgb(true, "text3")
        assertTrue("without ${worst(true, 1f, text3, veil = 0f)}", worst(true, 1f, text3, veil = 0f) < 4.5)
        assertTrue("with ${worst(true, 1f, text3)}", worst(true, 1f, text3) >= 4.5)
    }
}
