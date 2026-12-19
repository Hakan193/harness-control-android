package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageViewerLogicTest {
    @Test fun doubleTapZoomIs3xWithin250Ms() { assertEquals(3f, DOUBLE_TAP_SCALE, 0f); assertEquals(250, DOUBLE_TAP_MS) }

    @Test fun doubleTapZoomsToThreeTimesAndThenBackToTheWholePicture() {
        assertEquals(3f, doubleTapTarget(1f), 0f)
        assertEquals(3f, doubleTapTarget(1.01f), 0f) // still counts as "not zoomed": the library's animation never ends exactly on 1
        assertEquals(1f, doubleTapTarget(1.02f), 0f)
        assertEquals(1f, doubleTapTarget(3f), 0f)
        assertEquals(1f, doubleTapTarget(2f), 0f)
    }

    @Test fun zoomedMeansMoreThanOnePercentAboveTheWholePicture() { assertFalse(isZoomed(1f)); assertFalse(isZoomed(1.01f)); assertTrue(isZoomed(1.02f)) }

    @Test fun pullingDownBeyondASixthOfTheHeightCloses() {
        assertFalse(shouldDismiss(199f, 0f, 1200f))
        assertFalse(shouldDismiss(200f - 1f, 0f, 1200f))
        assertTrue(shouldDismiss(201f, 0f, 1200f))
        assertTrue(shouldDismiss(241f, 0f, 1440f)) // the sixth of another height
        assertFalse(shouldDismiss(239f, 0f, 1440f))
    }

    @Test fun aQuickFlickDownClosesBeforeTheDistanceButUpNever() {
        assertFalse(shouldDismiss(30f, 429f, 1200f)); assertTrue(shouldDismiss(30f, 431f, 1200f)) // 430 dp/s at density 1
        assertFalse("1200 px/s are 427 dp/s on a phone of 450 dpi", shouldDismiss(30f, 1200f, 2340f, 2.8125f)); assertTrue(shouldDismiss(30f, 1215f, 2340f, 2.8125f))
        assertFalse("a quick flick of the same speed in dp on a screen of 3.5: not yet", shouldDismiss(30f, 1500f, 2340f, 3.5f)); assertTrue(shouldDismiss(30f, 1510f, 2340f, 3.5f))
        assertFalse(shouldDismiss(0f, 5000f, 1200f)) // no pull at all: a tap-flick is not a close
        assertFalse(shouldDismiss(-300f, -5000f, 1200f)) // up: never
        assertFalse(shouldDismiss(30f, -5000f, 1200f))
    }

    @Test fun theBackdropFadesWithThePull() {
        assertEquals(1f, backdropAlpha(0f, 1200f), 0.001f)
        assertEquals(1f, backdropAlpha(-50f, 1200f), 0.001f)
        assertEquals(0.6f, backdropAlpha(300f, 1200f), 0.001f) // a quarter of the height = half of the way to the end
        assertEquals(0.2f, backdropAlpha(600f, 1200f), 0.001f)
        assertEquals(0.2f, backdropAlpha(5000f, 1200f), 0.001f)
        assertEquals(1f, backdropAlpha(100f, 0f), 0.001f) // window not measured yet
    }
}
