package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.9.5: the dots and the breathing share one beat. */
class TaktTest {
    @Test fun thePhaseRunsFromZeroToOneAndStartsOver() {
        assertEquals(0f, Takt.phase(0, ThemaWerte.PUNKTE_MS), 1e-6f)
        assertEquals(0.5f, Takt.phase(ThemaWerte.PUNKTE_MS / 2L, ThemaWerte.PUNKTE_MS), 1e-6f)
        assertEquals(0.25f, Takt.phase(ThemaWerte.PUNKTE_MS * 3 + ThemaWerte.PUNKTE_MS / 4L, ThemaWerte.PUNKTE_MS), 1e-6f)
        assertEquals("a clock that starts before zero still gives a phase in 0 until 1", 0.75f, Takt.phase(-ThemaWerte.PUNKTE_MS / 4L, ThemaWerte.PUNKTE_MS), 1e-6f)
    }

    @Test fun theBreathGoesDownToTheDeepestOpacityInTheMiddleAndBack() {
        assertEquals(1f, Takt.breath(0), 1e-6f)
        assertEquals(ThemaWerte.ATMEN_TIEF, Takt.breath(ThemaWerte.ATMEN_MS / 2L), 1e-6f)
        assertEquals(1f, Takt.breath(ThemaWerte.ATMEN_MS.toLong()), 1e-6f)
        val quarter = Takt.breath(ThemaWerte.ATMEN_MS / 4L)
        assertEquals("a straight line between the two", (1f + ThemaWerte.ATMEN_TIEF) / 2f, quarter, 1e-4f)
    }

    @Test fun theBreathNeverLeavesItsRange() {
        for (t in 0L..4000L step 37) assertTrue(Takt.breath(t) in ThemaWerte.ATMEN_TIEF..1f)
    }

    @Test fun onlyOneClockDrivesTheDecorationNotOneTransitionPerPlace() {
        val bewegung = File("src/main/java/io/harnesscontrol/app/ui/Bewegung.kt").readText()
        assertTrue("both read the shared clock", bewegung.contains("Takt.breath(") && bewegung.contains("Takt.phase("))
        assertTrue("one frame loop for all", Regex("withFrameNanos\\s*\\{").findAll(bewegung).count() == 1)
        assertTrue("no transition of its own per place", !bewegung.contains("rememberInfiniteTransition("))
    }

    @Test fun theEntriesOfAMenuComeOneAfterTheOtherInStepsOfThirtyMilliseconds() {
        assertEquals(0, Staffel.verzoegerungMs(0))
        assertEquals(30, Staffel.verzoegerungMs(1))
        assertEquals(30 * (ThemaWerte.MENUE_STUFEN - 1), Staffel.verzoegerungMs(ThemaWerte.MENUE_STUFEN - 1))
        assertEquals("a long menu stops adding delay", 30 * (ThemaWerte.MENUE_STUFEN - 1), Staffel.verzoegerungMs(40))
        assertEquals("a wrong index is the first", 0, Staffel.verzoegerungMs(-3))
    }
}
