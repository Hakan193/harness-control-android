package io.harnesscontrol.app.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.Way
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.io.File

/**
 * 0.9.5 (P1): zooming works only sometimes, and one finger cannot move the picture back and forth. Real finger sequences on the real viewer (the picture is a made-up bitmap of 400 x 300 in a window of 400 x 800 px).
 * Against the 0.9.4 state (29840f5: library zoomable + draggable + pager scroll + a layer that consumed every touch) these must fail, by the reading of its source: the second finger after a started drag, the moving of a zoomed picture with one finger,
 * moving up to the edge without turning the page, and some of the ten pinches in a row (the library decides once per touch and its slop check is cancelled by a consuming parent). Proof is for the build.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h800dp-mdpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class ViewerGesturesTest {
    @get:Rule val rule = createComposeRule()
    private val probe = ViewerProbe()
    private var closed = 0
    private val ids = (0..2).map { "%016x".format(it + 1) }
    private val images = ids.mapIndexed { i, id -> Attachment("b$i.png", "", 10, Way.DOWN, id, "image/png") }

    private fun show() {
        rule.setContent { ImageViewer(images, 0, load = { File("none") }, decode = { android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap() }, probe = probe, onClose = { closed++ }) }
    }

    private fun zoom(i: Int = 0) = probe.zooms[ids[i]]!!
    private fun page() = probe.pager!!.currentPage

    /** Two fingers, 40 px apart, each going 60 px outwards in five steps: the picture grows by a factor of four. */
    private fun TouchInjectionScope.spread() {
        down(0, center + Offset(-20f, 0f)); down(1, center + Offset(20f, 0f))
        repeat(5) { updatePointerBy(0, Offset(-12f, 0f)); updatePointerBy(1, Offset(12f, 0f)); move() }
        up(0); up(1)
    }

    private fun pinch() { rule.onRoot().performTouchInput { spread() }; rule.waitForIdle() }

    @Test fun twoFingersZoom() { show(); pinch(); assertTrue("scale ${zoom().scale}", zoom().scale > 2f) }

    @Test fun zoomingWorksRightAfterOpening() {
        show() // no waiting: the first touch comes as soon as the viewer is there
        rule.onRoot().performTouchInput { spread() }
        rule.waitForIdle()
        assertTrue(zoom().scale > 2f); assertEquals(0, closed)
    }

    @Test fun aSecondFingerThatComesAfterTheFirstBeganToDragStillZooms() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput {
            down(0, center)
            repeat(5) { updatePointerBy(0, Offset(0f, 15f)); move() } // the first finger pulls down: 75 px
            down(1, center + Offset(80f, 0f))
            repeat(6) { updatePointerBy(0, Offset(-10f, 0f)); updatePointerBy(1, Offset(10f, 0f)); move() }
            up(0); up(1)
        }
        rule.waitForIdle()
        assertTrue("scale ${zoom().scale}", zoom().scale > 1.5f); assertEquals("the viewer stays open", 0, closed); assertEquals(0, page())
    }

    @Test fun oneFingerMovesAZoomedPictureInEveryDirectionAndTheViewerStays() {
        show(); pinch()
        val before = zoom().offset
        rule.onRoot().performTouchInput { down(0, center); repeat(6) { updatePointerBy(0, Offset(-10f, 0f)); move() }; up(0) }
        rule.waitForIdle()
        val afterX = zoom().offset
        assertTrue("moved sideways: $before -> $afterX", afterX.x < before.x - 40f)
        rule.onRoot().performTouchInput { down(0, center); repeat(6) { updatePointerBy(0, Offset(0f, 10f)); move() }; up(0) }
        rule.waitForIdle()
        assertTrue("moved down: $afterX -> ${zoom().offset}", zoom().offset.y > afterX.y + 40f)
        assertEquals(0, closed); assertEquals(0, page()); assertEquals(0f, probe.pager!!.currentPageOffsetFraction, 0.001f)
    }

    @Test fun theSameFingerTurnsThePageOnlyWhenThePictureIsAtItsEdge() {
        show(); pinch() // scale 4: it may move 600 px to each side
        rule.onRoot().performTouchInput { down(0, center); repeat(10) { updatePointerBy(0, Offset(-30f, 0f)); move() }; up(0) } // 300 px: not at the edge
        rule.waitForIdle()
        assertEquals("still the same page", 0, page()); assertTrue(zoom().offset.x < -250f)
        rule.onRoot().performTouchInput { down(0, center); repeat(19) { updatePointerBy(0, Offset(-30f, 0f)); move() }; up(0) } // 570 px more: the edge is 300 px (or nothing, after a fling) away, the rest is past it and turns the page
        rule.waitForIdle()
        assertEquals("past the edge the page turned", 1, page()); assertEquals(0, closed)
    }

    @Test fun aZoomedPictureDoesNotCloseByAPullDown() {
        show(); pinch()
        rule.onRoot().performTouchInput { down(0, center); repeat(20) { updatePointerBy(0, Offset(0f, 15f)); move() }; up(0) }
        rule.waitForIdle()
        assertEquals(0, closed)
    }

    @Test fun tenPinchesInARowAllZoom() {
        show(); rule.waitForIdle()
        repeat(10) { n ->
            pinch(); assertTrue("pinch $n: scale ${zoom().scale}", zoom().scale > 2f)
            rule.onRoot().performTouchInput { doubleClick(center) }; rule.waitForIdle()
            assertTrue("reset $n: scale ${zoom().scale}", zoom().scale < 1.05f)
        }
        assertEquals(0, closed)
    }

    @Test fun aDoubleTapZoomsInOnTheTappedPointAndOutAgain() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { doubleClick(Offset(100f, 400f)) }; rule.waitForIdle()
        assertEquals(3f, zoom().scale, 0.05f)
        assertEquals("100 px left of the middle: the picture moves 200 px to the right (3 times, around that point)", 200f, zoom().offset.x, 2f)
        rule.onRoot().performTouchInput { doubleClick(Offset(300f, 400f)) }; rule.waitForIdle()
        assertEquals(1f, zoom().scale, 0.05f); assertEquals(0f, zoom().offset.x, 2f)
    }

    @Test fun aPictureThatIsNotZoomedTurnsThePageSidewaysAndClosesByAPullDown() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { swipeLeft() }; rule.waitForIdle()
        assertEquals(1, page()); assertEquals(0, closed)
        rule.onRoot().performTouchInput { swipeDown() }; rule.mainClock.advanceTimeBy(1000); rule.waitForIdle()
        assertEquals(1, closed); assertEquals(1, page())
    }

    @Test fun aShortSlowPullComesBack() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(4) { updatePointerBy(0, Offset(0f, 10f)); move(200) }; up(0) } // 40 px, slowly
        rule.waitForIdle()
        assertEquals(0, closed)
    }

    // --- pinch past the limits, page turn and pull to close ---

    @Test fun aPinchPastTheLimitsGivesWayWhileTheFingersAreDownAndSpringsBackWhenTheyLetGo() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput {
            down(0, center + Offset(-20f, 0f)); down(1, center + Offset(20f, 0f))
            repeat(10) { updatePointerBy(0, Offset(-15f, 0f)); updatePointerBy(1, Offset(15f, 0f)); move() } // 40 px -> 340 px apart: 8.5 times
        }
        assertTrue("past the largest size while pinching: ${zoom().scale}", zoom().scale > ZOOM_MAX + 0.5f)
        rule.onRoot().performTouchInput { up(0); up(1) }; rule.waitForIdle()
        assertEquals("back at the largest size", ZOOM_MAX, zoom().scale, 0.05f); assertEquals(0, closed)
    }

    @Test fun aPinchThatMakesThePictureSmallerThanWholeSpringsBackToWhole() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput {
            down(0, center + Offset(-150f, 0f)); down(1, center + Offset(150f, 0f))
            repeat(8) { updatePointerBy(0, Offset(12f, 0f)); updatePointerBy(1, Offset(-12f, 0f)); move() } // 300 px -> 108 px apart: 0.36 times
        }
        assertTrue("smaller than the whole picture while pinching: ${zoom().scale}", zoom().scale < 1f)
        rule.onRoot().performTouchInput { up(0); up(1) }; rule.waitForIdle()
        assertEquals("back to the whole picture", 1f, zoom().scale, 0.01f); assertEquals(0f, zoom().offset.x, 1f); assertEquals(0, closed)
    }

    @Test fun liftingOneOfTwoFingersDoesNotThrowThePictureAway() {
        show(); pinch()
        val before = zoom().offset
        rule.onRoot().performTouchInput {
            down(0, center + Offset(-100f, 0f)); down(1, center + Offset(100f, 0f))
            repeat(2) { move() }
            up(1); up(0) // the centre of the fingers jumps 100 px to the finger that stays: that is no speed to run on with
        }
        rule.waitForIdle()
        assertEquals("the picture stays where it was: ${zoom().offset}", before.x, zoom().offset.x, 3f); assertEquals(before.y, zoom().offset.y, 3f)
    }

    @Test fun aDragThatIsNeitherClearlyDownNorClearlySidewaysDoesNothing() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(20) { updatePointerBy(0, Offset(7.5f, 8f)); move() }; up(0) } // 150 across, 160 down: more than a sixth of the height
        rule.waitForIdle()
        assertEquals("a slanted drag does not close", 0, closed); assertEquals(0, page())
    }

    @Test fun aPageDraggedOverAThirdOfItsWidthTurnsEvenWhenDraggedSlowly() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(8) { updatePointerBy(0, Offset(-20f, 0f)); move(100) }; up(0) } // 160 of 400 px, 200 px/s
        rule.waitForIdle()
        assertEquals(1, page())
    }

    @Test fun aPageDraggedUnderAThirdOfItsWidthComesBack() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(5) { updatePointerBy(0, Offset(-20f, 0f)); move(100) }; up(0) } // 100 of 400 px
        rule.waitForIdle()
        assertEquals(0, page())
    }

    // --- the speeds count in dp (page turn: 650 dp/s); a tall phone: 1080 x 2340 at 450 dpi = 384 x 832 dp, density 2.8125 ---

    @Config(sdk = [34], qualifiers = "w384dp-h832dp-450dpi")
    @Test fun aGentlePushOf355DpPerSecondDoesNotTurnThePageOnTheScreenOfATallPhone() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(10) { updatePointerBy(0, Offset(-16f, 0f)); move() }; up(0) } // 160 of 1080 px at 1000 px/s: 355 dp/s
        rule.waitForIdle()
        assertEquals(0, page())
    }

    @Config(sdk = [34], qualifiers = "w384dp-h832dp-450dpi")
    @Test fun aFlickOf711DpPerSecondTurnsThePageOnTheScreenOfATallPhoneEvenWhenItWasNotDraggedFar() {
        show(); rule.waitForIdle()
        rule.onRoot().performTouchInput { down(0, center); repeat(10) { updatePointerBy(0, Offset(-32f, 0f)); move() }; up(0) } // 320 of 1080 px (under a third) at 2000 px/s: 711 dp/s
        rule.waitForIdle()
        assertEquals(1, page())
    }
}
