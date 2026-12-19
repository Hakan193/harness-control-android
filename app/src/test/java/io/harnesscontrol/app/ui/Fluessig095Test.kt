package io.harnesscontrol.app.ui

import io.harnesscontrol.app.md.Paragraph
import io.harnesscontrol.app.md.parseMarkdownCached
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5, package "Geschmeidig": causes of jank found in the code (concluded from the code, not measured; the measuring is part 3).
 */
class Fluessig095Test {
    /** The steps the movement makes in one second of frames of a display with [hz] frames a second; frame times are whole nanoseconds (the period is floored). */
    private fun steps(hz: Int, due: (Long, Long) -> Boolean): Int {
        val frame = 1_000_000_000L / hz
        var last = 0L; var n = 0
        for (k in 1..hz) { val t = k * frame; if (due(t, last)) { last = t; n++ } }
        return n
    }

    @Test fun theMovementMakesThirtyStepsASecondOnEveryRefreshRate() {
        for (hz in listOf(60, 90, 120)) assertEquals("$hz Hz", ClockBeat.WORK_FPS, steps(hz) { n, l -> ClockBeat.due(n, l) })
    }

    @Test fun theExactTestOfBeforeMissedTheFourthFrameAt120HzByOneNanosecond() {
        // 4 x 8 333 333 ns = 33 333 332 ns, the test wanted 33 333 333: every fifth frame, 24 steps a second (this documents the old rule, it does not call the code)
        assertEquals(24, steps(120) { n, l -> n - l >= 1_000_000_000L / 30 })
    }

    @Test fun aFrameThatIsTooEarlyIsNotTaken() {
        assertFalse("3 frames at 120 Hz are 25 ms", ClockBeat.due(25_000_000L, 0L))
        assertFalse(ClockBeat.due(16_666_667L, 0L))
        assertTrue(ClockBeat.due(33_333_332L, 0L))
    }

    @Test fun aMessageThatWasParsedIsTakenFromTheCacheTheSecondTime() {
        val raw = "**bold** and `code`\n\n- one\n- two"
        val first = parseMarkdownCached(raw)
        assertTrue(first.first() is Paragraph)
        assertSame("the second time no parsing", first, parseMarkdownCached(raw))
        assertNotSame(first, parseMarkdownCached("**bold** and `code`\n\n- one\n- three"))
    }

    @Test fun theCacheKeepsTheLastSixtyFourAndForgetsTheRestWithoutHarm() {
        val raw = "# first"
        val first = parseMarkdownCached(raw)
        for (i in 0 until 70) parseMarkdownCached("message $i")
        val again = parseMarkdownCached(raw)
        assertNotSame("pushed out by 70 newer ones", first, again)
        assertEquals(first.size, again.size)
    }

    // --- the places in the code (as in Tastatur094Test: what the screen is built of is read from the source)
    private fun src(name: String) = File("src/main/java/io/harnesscontrol/app/ui/$name").readText()

    @Test fun theClockDimsAtTheKeyboardWithoutRecomposing() {
        val s = src("ChatBackdrop.kt")
        assertFalse("alpha(strength) reads the animation in the composition: 400 ms of recomposition just when the keyboard slides", s.contains(".alpha(strength)"))
        assertTrue(s.contains("graphicsLayer { alpha = strength }"))
    }

    @Test fun dialAndHandsAreTexturesAndTheMovementDrawsInItsOwnSmallSquare() {
        val s = src("ChatBackdrop.kt")
        assertTrue("the dial's ~150 draw commands are issued once, not with every tick", s.contains("Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) { drawDial("))
        assertTrue("the hands are an offscreen layer of their own, dimmed on their own behind messages (ClockStrength.light)", s.contains("Canvas(Modifier.fillMaxSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen; alpha = handsLight }) { drawHands("))
        assertTrue("the area redrawn 30 times a second (and everything on top of it) is the movement's square", s.contains("Box(Modifier.fillMaxSize(MOVEMENT_SHARE).align(Alignment.Center).graphicsLayer { }.uhrwerk(style) { t })"))
        assertTrue("the farthest part of the movement ends at 57 % of the dial radius, the square has room for it", MOVEMENT_SHARE > 0.57f + 0.05f && MOVEMENT_SHARE < 0.9f)
    }

    @Test fun theMovementStandsWhileScrollingTheKeyboardIsUpOrAPictureCoversTheChat() {
        val s = src("ChatBackdrop.kt")
        val effect = s.substringAfter("LaunchedEffect(owner, moving) {").substringBefore("LaunchedEffect(owner, theme.hasMovement, moving)")
        assertTrue("no tick starts while the question 'stand?' says yes, and the question is asked in a flow, not in the composition", effect.indexOf("snapshotFlow { pausedNow() }.collectLatest") < effect.indexOf("withFrameNanos"))
        assertTrue("a paused clock keeps its time (no jump to the still picture)", effect.indexOf("if (!moving)") in 0 until effect.indexOf("snapshotFlow"))
        assertTrue("covered by a system window (activity paused): no tick", effect.contains("repeatOnLifecycle(Lifecycle.State.RESUMED)"))
        assertTrue(src("ChatScreens.kt").contains("paused = { imeUp || listState.isScrollInProgress || viewerAt != null }"))
    }

    @Test fun theChatListNamesTheKindOfEveryEntrySoThatScrolledOutBubblesAreReused() {
        assertTrue(src("ChatScreens.kt").contains("itemsIndexed(items.asReversed(), key = { _, it -> it.id }, contentType = { _, it -> it::class })"))
    }

    @Test fun theMarkdownViewDoesNotParseAgainWhatItHasParsed() {
        val s = src("MarkdownView.kt")
        assertTrue(s.contains("remember(raw) { parseMarkdownCached(raw) }"))
        assertFalse(s.contains("{ parseMarkdown(raw) }"))
    }
}
