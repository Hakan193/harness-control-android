package io.harnesscontrol.app.sessions

import java.time.ZoneId
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** ("we must take over the real value"): next to the percentage the line says when the window starts over. [resetsAt] is Unix seconds as Claude Code gives it. */
class ResetLabelTest {
    private val utc = ZoneId.of("UTC")
    private val now = 1_797_500_000L // Thu 2026-12-17 09:33 UTC

    @Test fun unknownResetTimeSaysNothing() = assertNull(resetLabel(null, now, utc, Locale.ENGLISH))
    @Test fun sameDayIsJustTheClock() = assertEquals("10:33", resetLabel(now + 3600, now, utc, Locale.ENGLISH))
    @Test fun anotherDayGetsTheWeekday() = assertEquals("Wed 00:00", resetLabel(1_797_984_000L, now, utc, Locale.ENGLISH)) // Wed 2026-12-23 00:00 UTC
    @Test fun theZoneOfThePhoneDecides() = assertEquals("11:33", resetLabel(now + 3600, now, ZoneId.of("Europe/Berlin"), Locale.GERMAN))
}
