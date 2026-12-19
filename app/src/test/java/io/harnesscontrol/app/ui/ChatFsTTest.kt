package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Feinschliff block T: two panes on a wide window (29). */
class ChatFsTTest {
    // --- 29: the threshold is 840 dp: 839 is one column, 840 two
    @Test fun phoneAndNarrowWindowsStayOneColumn() {
        for (w in listOf(0, 320, 360, 411, 600, 839)) assertEquals("$w", PaneLayout.ONE, layoutFor(w))
    }

    @Test fun fromEightHundredFortyTwoColumns() {
        for (w in listOf(840, 841, 1024, 1280)) assertEquals("$w", PaneLayout.TWO, layoutFor(w))
    }

    @Test fun theThresholdIsExactlyEightHundredFortyAndTheListIsThreeHundredSixty() {
        assertEquals(840, TWO_PANE_MIN_DP); assertEquals(360, LIST_PANE_DP)
    }

    @Test fun twoColumnsGiveTheListItsFixedWidthAndTheChatTheRest() {
        val w = paneWidths(1280); assertEquals(360, w.list); assertEquals(920, w.detail)
        val edge = paneWidths(840); assertEquals(360, edge.list); assertEquals(480, edge.detail)
    }

    @Test fun oneColumnGivesEverythingToTheOnePane() {
        val w = paneWidths(839); assertEquals(839, w.list); assertEquals(0, w.detail)
    }
}
