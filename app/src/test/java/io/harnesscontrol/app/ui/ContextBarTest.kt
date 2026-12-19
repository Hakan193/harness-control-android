package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Context fill of a session: source = status line JSON `context_window` (https://code.claude.com/docs/en/statusline), else the server's `kontext` field. */
class ContextBarTest {
    private fun cw(inner: String) = """{"model":{"display_name":"Opus"},"context_window":{$inner},"rate_limits":{}}"""

    @Test fun usedPercentageOfTheStatusLineIsTaken() {
        val c = parseContext(cw(""""total_input_tokens":15500,"context_window_size":200000,"used_percentage":63"""))!!
        assertEquals(63, c.percent); assertFalse(c.estimated)
    }

    @Test fun withoutAPercentageItIsWorkedOutFromTheTokens() {
        val c = parseContext(cw(""""total_input_tokens":50000,"context_window_size":200000,"used_percentage":null"""))!!
        assertEquals(25, c.percent); assertFalse(c.estimated)
    }

    @Test fun nothingAnsweredYetOrAfterCompactIsNoNumber() {
        assertNull(parseContext(cw(""""total_input_tokens":0,"context_window_size":200000,"used_percentage":null,"current_usage":null""")))
        assertNull(parseContext("""{"rate_limits":{}}"""))
        assertNull(parseContext("not json"))
    }

    @Test fun theServerFieldIsTheFallbackAndKeepsItsEstimatedMark() {
        val c = parseContext("""{"kontext":{"prozent":41.6,"geschaetzt":true,"quelle":"transkript"}}""")!!
        assertEquals(42, c.percent); assertTrue(c.estimated)
        val exact = parseContext("""{"kontext":{"prozent":41.6,"geschaetzt":false,"quelle":"statuszeile"}}""")!!
        assertFalse(exact.estimated)
    }

    @Test fun theStatusLineBeatsTheServerField() {
        val c = parseContext("""{"context_window":{"used_percentage":10},"kontext":{"prozent":90,"geschaetzt":true}}""")!!
        assertEquals(10, c.percent); assertFalse(c.estimated)
    }

    @Test fun overOneHundredIsCutAtOneHundred() = assertEquals(100, parseContext(cw(""""used_percentage":131"""))!!.percent)

    @Test fun levelsOrangeFrom80RedFrom90() {
        assertEquals(ContextLevel.OK, contextLevel(79)); assertEquals(ContextLevel.WARN, contextLevel(80))
        assertEquals(ContextLevel.WARN, contextLevel(89)); assertEquals(ContextLevel.FULL, contextLevel(90))
    }
}
