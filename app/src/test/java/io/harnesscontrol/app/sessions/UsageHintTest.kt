package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** a session started with hc-run only has the limits in the app if its status line is hc-statusline. Without it the usage file holds just the server's `kontext`. */
class UsageHintTest {
    private val onlyKontext = """{"kontext": {"prozent": 59.8, "geschaetzt": true, "quelle": "transkript", "tokens": 119580, "fenster": 200000}}"""
    private val real = """{"context_window": {"used_percentage": 9}, "rate_limits": {"five_hour": {"used_percentage": 42, "resets_at": 4102444800}, "seven_day": {"used_percentage": 61, "resets_at": 4102444800}}}"""
    private val subscriberless = """{"context_window": {"used_percentage": 9}, "kontext": {"prozent": 9.0, "geschaetzt": false, "quelle": "statuszeile"}}"""

    @Test fun aFileWithOnlyTheServersContextMeansTheStatusLineDoesNotWrite() = assertTrue(statusLineMissing(onlyKontext))
    @Test fun aFileTheStatusLineWroteDoesNot() { assertFalse(statusLineMissing(real)); assertFalse(statusLineMissing(subscriberless)) }
    @Test fun nothingOrGarbageIsNoHint() { for (s in listOf("", "  ", "not json", "{}", "[]")) assertFalse(s, statusLineMissing(s)) }
    @Test fun theRealFileGivesBothWindowsAsTheStatusLineHandsThem() {
        val u = parseUsage(real, 1_797_500_000)
        assertNotNull(u)
        assertEquals(42.0, u!!.fiveHour!!.percent, 0.0)
        assertEquals(61.0, u.week!!.percent, 0.0)
    }
}
