package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

/** 0.9.5: the arithmetic behind the zoom of the viewer. */
class ZoomMathTest {
    private val area = Size(1080f, 2340f)

    @Test fun aPictureOfUnknownSizeIsTreatedAsFillingTheArea() { assertEquals(area, ZoomMath.fitSize(Size.Zero, area)) }

    @Test fun aWidePictureFitsTheWidthAndAllowsMovingOnlyAcrossTheBlownUpPart() {
        val fit = ZoomMath.fitSize(Size(2000f, 1000f), area)
        assertEquals(1080f, fit.width, 0.01f); assertEquals(540f, fit.height, 0.01f)
        val m = ZoomMath.maxOffset(fit, area, 3f)
        assertEquals(1080f, m.x, 0.01f) // 3240 wide in 1080: 1080 to each side
        assertEquals(0f, m.y, 0.01f) // 1620 high in 2340: it stays in the middle
        assertEquals(0f, ZoomMath.maxOffset(fit, area, 1f).x, 0.01f)
    }

    @Test fun zoomingKeepsThePointUnderTheFingerWhereItIs() {
        val focus = Offset(-100f, 60f); val o = Offset(30f, -20f)
        val o2 = ZoomMath.zoomAbout(o, 2f, 5f, focus)
        // the point of the picture that lay under the focus before (from the middle: (focus - offset) / scale) lies there after
        assertEquals(((focus - o) / 2f).x * 5f + o2.x, focus.x, 0.001f); assertEquals(((focus - o) / 2f).y * 5f + o2.y, focus.y, 0.001f)
    }

    @Test fun movingStopsAtTheEdgeAndReportsWhatWasLeft() {
        val max = Offset(400f, 50f)
        val (now, over) = ZoomMath.pan(Offset(-300f, 0f), Offset(-250f, 20f), max)
        assertEquals(Offset(-400f, 20f), now); assertEquals(-150f, over.x, 0.001f); assertEquals(0f, over.y, 0.001f)
        ZoomMath.clamp(Offset(5f, -5f), Offset(0f, 0f)).let { assertEquals(0f, it.x, 0f); assertEquals(0f, it.y, 0f) } // -0.0 equals 0.0 here, unlike Offset.equals
    }

    @Test fun theFlickThresholdsAreInDpAndThePageTurnNeeds650() { assertEquals(650f, PAGE_FLING_MIN_DP, 0f); assertEquals(100f, ZOOM_FLING_MIN_DP, 0f) }

    @Test fun aFlickIsTheSameSpeedInDpOnEveryScreen() {
        val d = 2.8125f // 1080 x 2340 at 450 dpi: 650 dp/s = 1828 px/s
        assertEquals("a gentle push of 1000 px/s is 355 dp/s: no page turn", 0, pageTarget(0, 20f, -1000f, 1080f, 3, d))
        assertEquals(1, pageTarget(0, 20f, -1830f, 1080f, 3, d)); assertEquals(0, pageTarget(1, 20f, 1830f, 1080f, 3, d))
        assertEquals("the same 1000 px/s on a screen of density 1 are 1000 dp/s: that turns", 1, pageTarget(0, 20f, -1000f, 400f, 3, 1f))
        assertEquals(0, pageTarget(0, 20f, -640f, 400f, 3, 1f)); assertEquals(1, pageTarget(0, 20f, -660f, 400f, 3, 1f))
        assertEquals("a third of the width is a third whatever the density", 1, pageTarget(0, 361f, 0f, 1080f, 3, d)); assertEquals(0, pageTarget(0, 359f, 0f, 1080f, 3, d))
    }

    @Test fun thePageThatAFingerLeavesGoesToTheNeighbourOverAThirdOrByAFlick() {
        assertEquals(1, pageTarget(0, 140f, 0f, 400f, 3)); assertEquals(0, pageTarget(0, 130f, 0f, 400f, 3))
        assertEquals(1, pageTarget(1, -130f, 0f, 400f, 3)); assertEquals(0, pageTarget(1, -140f, 0f, 400f, 3))
        assertEquals(2, pageTarget(1, 10f, -800f, 400f, 3)); assertEquals(0, pageTarget(1, 10f, 800f, 400f, 3))
        assertEquals("not past the last page", 2, pageTarget(2, 300f, -800f, 400f, 3)); assertEquals("not before the first", 0, pageTarget(0, -300f, 800f, 400f, 3))
    }

    @Test fun theCurveOfTheDoubleTapStartsFastAndEndsSlowly() {
        assertEquals(0f, ZoomCurve.transform(0f), 1e-6f); assertEquals(1f, ZoomCurve.transform(1f), 1e-6f)
        assertEquals("1 - (1 - 0.5)^3", 0.875f, ZoomCurve.transform(0.5f), 1e-6f)
    }

    @Test fun aPinchMayPassTheLimitsABitButNotFurther() {
        val z = PictureZoomState(); z.area = Size(400f, 800f); z.content = Size(400f, 300f)
        z.pinch(Offset.Zero, 100f, Offset.Zero); assertEquals(PINCH_MAX, z.scale, 1e-4f); assertEquals(true, z.pastLimit)
        z.pinch(Offset.Zero, 0.0001f, Offset.Zero); assertEquals(PINCH_MIN, z.scale, 1e-4f); assertEquals(true, z.pastLimit)
        z.pinch(Offset.Zero, 2f, Offset.Zero); assertEquals(1f, z.scale, 1e-4f); assertEquals(false, z.pastLimit)
    }
}
