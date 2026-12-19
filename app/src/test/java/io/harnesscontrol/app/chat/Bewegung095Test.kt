package io.harnesscontrol.app.chat

import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.core.effectsReduced
import io.harnesscontrol.app.md.SHOWN_CHARS_MD
import io.harnesscontrol.app.md.cachedMarkdown
import io.harnesscontrol.app.md.shownMarkdown
import io.harnesscontrol.app.md.warmMarkdown
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

/**
 * 0.9.5: events wait while something moves, the pictures of the chat share one memory with the media page, an arriving answer is parsed ahead of time,
 * and "reduce effects" with the power saver.
 */
class Bewegung095Test {
    private var now = 0L
    @Before fun clock() { now = 0L; UiMotion.reset { now } }
    @After fun resetClock() { UiMotion.reset() }

    private fun msg(seq: Long, text: String = "hi") = ChannelEvent.Message(seq, 100.0 + seq, "cx", "m$seq", Sender.ASSISTANT, text)
    private fun card(seq: Long) = ChannelEvent.CardOpened(seq, 100.0 + seq, Card("c$seq", "cx", "permission", "Run it?", emptyList(), emptyList(), false, false, false))

    // ---- the cap of the hold and its end
    @Test fun aMovementHoldsUntilItsEndAndNotLonger() {
        UiMotion.moveFor(250)
        assertEquals(250L, UiMotion.holdUntil())
        now = 249; assertEquals(250L, UiMotion.holdUntil())
        now = 250; assertEquals("over: nothing is held", 0L, UiMotion.holdUntil())
    }

    @Test fun aMovementThatIsReportedAgainAndAgainHoldsNoLongerThanTheCapFromItsStart() {
        var t = 0L
        while (t <= 3_000) { now = t; UiMotion.moveFor(250); t += 100 } // the UI forgets to stop saying "it moves"
        now = 749; assertEquals(750L, UiMotion.holdUntil())
        now = 750; assertEquals("the cap: 750 ms from the start (three times the page change), then nothing waits any more", 0L, UiMotion.holdUntil())
        now = 3_000; assertEquals("still nothing: the stretch is the same one", 0L, UiMotion.holdUntil())
        now = 3_500; assertEquals(0L, UiMotion.holdUntil())
        now = 5_000; UiMotion.moveFor(250); assertEquals("after a rest a new movement holds again", 5_250L, UiMotion.holdUntil())
    }

    @Test fun theCapIsThreeTimesThePageChangeAndTheNumbersAreTheOnesOfTheUi() {
        val nav = File("src/main/java/io/harnesscontrol/app/ui/NavMotion.kt").readText()
        assertTrue(nav.contains("const val NAV_MS = 250"))
        assertEquals(250L, UiMotion.PAGE_MS)
        assertEquals(3 * UiMotion.PAGE_MS, UiMotion.MAX_HOLD_MS)
    }

    @Test fun onlyWhatChangesTheListIsHeld() {
        assertTrue(holdable(msg(1)))
        assertTrue(holdable(ChannelEvent.ToolStarted(2, "cx", "Bash", "ls")))
        for (st in RunState.values()) assertFalse("a change of state ($st) must not wait: the state and \"session ended\" are shown at once", holdable(ChannelEvent.StateChanged(3, "cx", st)))
        assertFalse("a change of the instance must not wait", holdable(ChannelEvent.InstanceChanged(3, Instance("cx", "claude", RunState.ENDED, true, true))))
        assertFalse("an approval must not wait", holdable(card(4)))
        assertFalse(holdable(ChannelEvent.CardResolved(5, "c4", "cx", Resolution("me", emptyList(), null))))
        assertFalse("a failure must not wait", holdable(ChannelEvent.Notice(6, "cx", "no_hook_state", "x")))
        assertFalse(holdable(ChannelEvent.Done(7, "cx", "s")))
        assertFalse(holdable(ChannelEvent.SessionRemoved(8, "cx")))
        assertFalse(holdable(ChannelEvent.Snapshot(9, emptyList(), emptyList())))
    }

    @Test fun withNothingMovingEveryEventPassesAtOnce() {
        val h = EventHold<Int>()
        assertEquals(listOf(1), h.offer(1, holdable = true, holdEnd = 0L, now = 10))
        assertEquals(0, h.waiting)
    }

    @Test fun eventsWaitInOrderAndAnApprovalFlushesThemFirstAndGoesOn() {
        val h = EventHold<Int>()
        assertTrue(h.offer(1, true, 400, 10).isEmpty()); assertTrue(h.offer(2, true, 400, 20).isEmpty())
        assertEquals(2, h.waiting)
        assertEquals("the order of the stream stays, so lastSeq stays right", listOf(1, 2, 3), h.offer(3, false, 400, 30))
        assertEquals(0, h.waiting)
    }

    @Test fun theTimerReleasesExactlyWhenTheHoldIsOverAndEmptyIsNothing() {
        val h = EventHold<Int>()
        h.offer(1, true, 400, 10)
        assertTrue(h.due(400, 399).isEmpty())
        assertEquals(listOf(1), h.due(400, 400))
        assertTrue(h.due(400, 500).isEmpty())
    }

    @Test fun theHundredthHeldEventFlushesAllSoNothingGrowsWithoutEnd() {
        val h = EventHold<Int>()
        for (i in 1 until EventHold.MAX_HELD) assertTrue(h.offer(i, true, 1_000, 0).isEmpty())
        val all = h.offer(EventHold.MAX_HELD, true, 1_000, 0)
        assertEquals((1..EventHold.MAX_HELD).toList(), all)
        assertEquals(0, h.waiting)
    }

    // --- the same through the real chat
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var chat: ServerChat
    private val seen = mutableListOf<String>()
    @Before fun chatUp() {
        val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        chat = ServerChat("x:22:u", "X", scope, HistoryStore(Files.createTempDirectory("hc-b95").toFile(), AesGcmBox { key }), { SshConn.Opened(null, OpenResult.Failed("none")) }, onEvent = { seen += it.javaClass.simpleName })
        chat.handle(ChannelEvent.InstanceChanged(1, Instance("cx", "claude", RunState.WORKING, true, true)))
    }
    @After fun chatDown() { scope.cancel() }
    private fun ids() = chat.state.items("cx").map { it.id }

    @Test fun aMessageWaitsForThePageAndAnApprovalBringsItWithIt() {
        UiMotion.moveFor(400)
        chat.handle(msg(2)); chat.handle(msg(3))
        assertEquals("held while it moves", emptyList<String>(), ids())
        chat.handle(card(4))
        assertEquals(listOf("m2", "m3", "c4"), ids())
    }

    @Test fun whenTheMovementIsOverTheHeldMessagesAreApplied() {
        UiMotion.moveFor(400)
        chat.handle(msg(2))
        chat.releaseHeld(); assertEquals("not yet", emptyList<String>(), ids())
        now = 401; chat.releaseHeld()
        assertEquals(listOf("m2"), ids())
        chat.releaseHeld(); assertEquals("once", listOf("m2"), ids())
    }

    @Test fun nothingMovingMeansAnImmediateApply() {
        chat.handle(msg(2)); assertEquals(listOf("m2"), ids())
    }

    // ---- parsed while it waits
    @Test fun theTextOfAnArrivingAnswerIsParsedWhileItWaits() {
        val text = "**fett** und `code` 0.9.5-warm-" + System.nanoTime()
        assertNull(cachedMarkdown(shownMarkdown(text)))
        UiMotion.moveFor(400)
        chat.handle(msg(2, text))
        assertEquals("still waiting", emptyList<String>(), ids())
        assertNotNull("the blocks are ready when the bubble is composed", cachedMarkdown(shownMarkdown(text)))
    }

    @Test fun theShownTextIsCutLikeTheBubbleCutsIt() {
        assertEquals("short", shownMarkdown("short"))
        val long = "x".repeat(SHOWN_CHARS_MD + 50)
        assertEquals("x".repeat(SHOWN_CHARS_MD) + "…", shownMarkdown(long))
        val bubble = File("src/main/java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertTrue("the bubble's limit and the warm-up's limit are one number", bubble.contains("private const val SHOWN_CHARS = $SHOWN_CHARS_MD".replace("3000", "3_000")))
    }

    @Test fun warmingNeverThrows() { warmMarkdown(""); warmMarkdown("\u0000\r\n```"); warmMarkdown("|a|\n|-|") }

    // ---- one picture memory
    @Test fun theKeyOfAChatPictureChangesWithTheFileItsChangeAndTheSize() {
        val a = chatThumbKey("/c/f1.png", 100L, 720)
        assertTrue(a != chatThumbKey("/c/f1.png", 101L, 720)); assertTrue(a != chatThumbKey("/c/f1.png", 100L, 360)); assertTrue(a != chatThumbKey("/c/f2.png", 100L, 720))
        assertEquals(a, chatThumbKey("/c/f1.png", 100L, 720))
    }

    @Test fun theMemoryIsBoundByTheDeviceAndKeepsTheLastUsed() {
        assertEquals(4L shl 20, thumbBudget(16L shl 20)); assertEquals(32L shl 20, thumbBudget(4096L shl 20)); assertEquals(32L shl 20, thumbBudget(512L shl 20))
        val lru = ByteLru<String, ByteArray>(100) { it.size.toLong() }
        lru.put("a", ByteArray(40)); lru.put("b", ByteArray(40)); lru.get("a"); lru.put("c", ByteArray(40))
        assertNull("b was used longest ago", lru.get("b")); assertNotNull(lru.get("a")); assertNotNull(lru.get("c"))
        lru.put("big", ByteArray(101)); assertNull("larger than the whole memory: not kept", lru.get("big"))
    }

    @Test fun theChatReadsItsPicturesThroughTheSharedMemoryAndBuildsNoSecondOne() {
        val chat = File("src/main/java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
        assertTrue(chat.contains("MediaThumbs.cached(key)")); assertTrue(chat.contains("MediaThumbs.put(key, bmp)"))
        assertFalse(chat.contains("ByteLru(")); assertFalse(chat.contains("LruCache"))
    }

    // ---- one switch
    @Test fun reduceEffectsNeedsTheSwitchAndThePowerSaver() {
        assertTrue(effectsReduced(true, true)); assertFalse(effectsReduced(true, false)); assertFalse("switched off: the clock runs in power saver too", effectsReduced(false, true)); assertFalse(effectsReduced(false, false))
    }

    @Test fun theSwitchIsOnFromTheFactoryAndHasItsOwnKey() {
        val f = FunktionSchalterB.alle.single { it.first == FunktionSchalterB.EFFEKTE }
        assertTrue(f.third); assertTrue(f.first.startsWith("b_")); assertTrue(f.second.contains("Effekte reduzieren"))
    }
}
