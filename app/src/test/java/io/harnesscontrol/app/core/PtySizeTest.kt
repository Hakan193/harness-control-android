package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PtySizeTest {
    @Test fun wholeCellsThatFit() {
        // 1080 px wide, cells 20.0 px: 54 columns; 2000 px high, cells 49 px: 40 rows (40.8 rounds down)
        assertEquals(PtySize(54, 40), PtySize.fit(1080, 2000, 20f, 49f))
    }

    @Test fun neverRoundsUpBecauseAHalfCellCannotBeShown() {
        assertEquals(PtySize(53, 1), PtySize.fit(1079, 49, 20.3f, 49f))
        assertEquals(PtySize(1, 1), PtySize.fit(19, 48, 20f, 49f)) // smaller than one cell: still 1x1, never 0
    }

    @Test fun notTheEightyByTwentyFourDefault() {
        assertEquals(PtySize(54, 40) != PtySize.FALLBACK, true)
        assertEquals(PtySize(80, 24), PtySize.FALLBACK)
    }

    @Test fun cellSizeMustBePositive() {
        assertThrows(IllegalArgumentException::class.java) { PtySize.fit(1080, 2000, 0f, 49f) }
    }
}
