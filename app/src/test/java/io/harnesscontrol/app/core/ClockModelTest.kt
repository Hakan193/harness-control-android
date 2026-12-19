package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockModelTest {
    private val m = ClockModel

    // --- hands
    @Test fun theHandsOfTwentyPastEight() { val t = 20 * 60 + 21.0; assertEquals(126.0, m.minuteHandDegrees(t), 1e-9); assertEquals(250.5, m.hourHandDegrees(t), 1e-9) }
    @Test fun midnightAndNoonPointUp() { assertEquals(0.0, m.minuteHandDegrees(0.0), 1e-9); assertEquals(0.0, m.hourHandDegrees(0.0), 1e-9); assertEquals(0.0, m.hourHandDegrees(720.0), 1e-9); assertEquals(0.0, m.minuteHandDegrees(12 * 60.0), 1e-9) }
    @Test fun theHourHandIsAtThePositionOfTheHourPlusTheMinutes() { assertEquals(90.0, m.hourHandDegrees(3 * 60.0), 1e-9); assertEquals(97.5, m.hourHandDegrees(3 * 60 + 15.0), 1e-9); assertEquals(165.0, m.hourHandDegrees(5 * 60 + 30.0), 1e-9) }
    @Test fun theLastMinuteBeforeTheHourIsJustShortOfTheTop() { assertEquals(354.0, m.minuteHandDegrees(23 * 60 + 59.0), 1e-9); assertEquals(359.5, m.hourHandDegrees(23 * 60 + 59.0), 1e-9) }
    @Test fun aGlidingMinuteMovesTheHandInBetween() = assertEquals(126.6, m.minuteHandDegrees(20 * 60 + 21.1), 1e-6)

    @Test fun points() {
        val (x, y) = m.point(0.0, 0.0, 1.0, 0.0); assertEquals(0.0, x, 1e-9); assertEquals(-1.0, y, 1e-9) // up is minus y
        val (x2, y2) = m.point(0.0, 0.0, 1.0, 90.0); assertEquals(1.0, x2, 1e-9); assertEquals(0.0, y2, 1e-9)
        val (x3, y3) = m.point(5.0, 5.0, 2.0, 180.0); assertEquals(5.0, x3, 1e-9); assertEquals(7.0, y3, 1e-9)
    }

    // --- dial (0.9.5, draft "Ruhe": twelve roman numerals on the ring 0.745, no minute numbers)
    @Test fun allTwelveHoursHaveARomanNumeralWithIIIIAtFour() {
        assertEquals(listOf("XII", "I", "II", "III", "IIII", "V", "VI", "VII", "VIII", "IX", "X", "XI"), m.ROMAN)
        assertEquals("IIII", m.ROMAN[4])
    }
    @Test fun hourDegrees() { assertEquals(0.0, m.hourDegrees(12), 1e-9); assertEquals(90.0, m.hourDegrees(3), 1e-9); assertEquals(330.0, m.hourDegrees(11), 1e-9) }
    @Test fun theNumeralsStandOnTheRingOfTheDraftAndStayAwayFromTheStrokes() {
        assertEquals(0.745, m.ROMAN_RING, 1e-9)
        var worst = 0.0
        for ((h, t) in m.ROMAN.withIndex()) {
            val a = Math.toRadians(m.hourDegrees(h)); val cx = 745.0 * Math.sin(a); val cy = -745.0 * Math.cos(a)
            val hw = m.romanWidth(t) / 2; val hh = m.ROMAN_CAP * m.ROMAN_SIZE / 2
            for (sx in listOf(-1, 1)) for (sy in listOf(-1, 1)) worst = maxOf(worst, Math.hypot(cx + sx * hw, cy + sy * hh))
        }
        assertTrue("the outermost corner of a numeral is at $worst units, the hour strokes start at ${m.HOUR_FROM * 1000}", worst <= m.HOUR_FROM * 1000 - 40)
    }
    @Test fun theAppDialDrawsTwelveNumeralsOnTheRingAndNoMinuteNumbers() {
        val src = java.io.File("src/main/java/io/harnesscontrol/app/ui/ChatBackdrop.kt").readText()
        assertTrue("numerals on the ring", src.contains("ClockModel.ROMAN_RING") && src.contains("ClockModel.ROMAN.withIndex()"))
        assertTrue("no minute numbers", !src.contains("MINUTE_NUMBERS") && !src.contains("minuteNumbers") && !src.contains("BAR_HOURS"))
        assertTrue("the numerals are set in the serif of the app", src.contains("fontFamily = HcSerif"))
    }
}
