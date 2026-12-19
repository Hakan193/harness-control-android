package io.harnesscontrol.app.core

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The geometry of the premium clock (the drawing is in ui/ChatBackdrop.kt): where the hands stand and where the numerals and bars sit. Pure, so it can be tested. All lengths are fractions of the radius of the dial (1.0 = the outer edge); angles are degrees clockwise from the top.
 */
object ClockModel {
    /** The gold of the dial and the hands (ARGB): the standard, a light shade for the highlights and a dark one for the edges. */
    const val GOLD = ThemaWerte.GOLD
    const val GOLD_LIGHT = ThemaWerte.GOLD_HELL
    const val GOLD_DARK = ThemaWerte.GOLD_DUNKEL

    /** Minute hand: one turn an hour. [minutesOfDay] may have a fraction (the hand glides). */
    fun minuteHandDegrees(minutesOfDay: Double): Double = (minutesOfDay % 60.0) * 6.0

    /** Hour hand: one turn in twelve hours, moving on with the minutes. */
    fun hourHandDegrees(minutesOfDay: Double): Double = (minutesOfDay % 720.0) * 0.5

    /** The point at [degrees] and [radius] from the centre, in screen coordinates (x to the right, y down). */
    fun point(cx: Double, cy: Double, radius: Double, degrees: Double): Pair<Double, Double> = (cx + radius * sin(degrees * PI / 180)) to (cy - radius * cos(degrees * PI / 180))

    // --- the dial of the draft "Ruhe" (0.9.5): twelve roman numerals on a ring, strokes round the edge, no minute numbers. Lengths in 1000ths of the dial radius.

    /** The roman numerals by hour (12 = index 0), with IIII as on a watch dial. */
    val ROMAN: List<String> = listOf("XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI")

    fun hourDegrees(hour: Int): Double = (hour % 12) * 30.0

    /** The centre of the numerals lies on this ring (0.745 of the radius, the same as the draft). */
    const val ROMAN_RING = 0.745

    /** The font size of the numerals as a share of the radius (the draft: 82 units of Fraunces; here Literata semi-bold, 76 units: the widest numeral, VIII, then fits the box of the draft). */
    const val ROMAN_SIZE = 0.076

    /** Literata semi-bold (wght 600), measured in the font file res/font/literata.ttf with fontTools, per 1000 em: advance of the letters and height of the capitals. */
    val ROMAN_ADVANCE: Map<Char, Int> = mapOf('I' to 414, 'V' to 749, 'X' to 736)
    const val ROMAN_CAP = 701

    /** The width of a numeral in 1000ths of the dial radius (the sum of the advances: the ink lies inside). */
    fun romanWidth(text: String): Double = text.sumOf { ROMAN_ADVANCE.getValue(it) } * ROMAN_SIZE

    /** The colour of the numerals is the gold of the dial at this strength (the draft: A27D33 on black). */
    const val ROMAN_ALPHA = 0.77f

    const val RIM_OUTER = 0.992; const val RIM_INNER = 0.958
    /** The strokes of the minute ring: from-to as a share of the radius; every fifth is an hour stroke (longer, thicker). */
    const val HOUR_FROM = 0.870; const val HOUR_TO = 0.940; const val MINUTE_FROM = 0.912; const val MINUTE_TO = 0.948

    // --- the opening of the dial in which the movement sits (the movement itself: Uhrwerk.kt)
    const val CAVITY = 0.645 // radius of the opening, as a share of the dial radius
}
