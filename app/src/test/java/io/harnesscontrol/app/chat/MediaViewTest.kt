package io.harnesscontrol.app.chat

import io.harnesscontrol.app.keys.TextStore
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 0.9.5 "Medien": big tiles, small tiles, list; the choice per tab; the place that stays. Plain logic, no screen. */
class MediaViewTest {
    private class MapStore(val m: MutableMap<String, String> = HashMap()) : TextStore {
        override fun get(name: String) = m[name]
        override fun put(name: String, value: String) { m[name] = value }
        override fun remove(name: String) { m.remove(name) }
    }

    // --- the number of columns per view
    @Test fun columnsPerViewOnAPhoneAndOnAWideScreen() {
        assertEquals(1, MediaViewRules.columns(MediaView.LIST, 412)); assertEquals(1, MediaViewRules.columns(MediaView.LIST, 840))
        assertEquals(2, MediaViewRules.columns(MediaView.BIG, 412)); assertEquals(3, MediaViewRules.columns(MediaView.BIG, 840))
        assertEquals(4, MediaViewRules.columns(MediaView.SMALL, 360)); assertEquals(4, MediaViewRules.columns(MediaView.SMALL, 412)); assertEquals(8, MediaViewRules.columns(MediaView.SMALL, 840))
    }

    // --- the default and the memory per tab
    @Test fun thePresetIsSmallTilesForPicturesAndVideosAndAListForFilesAndLinks() {
        val v = MediaViewStore(MapStore())
        assertEquals(MediaView.SMALL, v.get(MediaTab.IMAGES)); assertEquals(MediaView.SMALL, v.get(MediaTab.VIDEOS)); assertEquals(MediaView.LIST, v.get(MediaTab.FILES)); assertEquals(MediaView.LIST, v.get(MediaTab.LINKS))
    }

    @Test fun theChoiceIsKeptPerTabAndSurvivesANewStore() {
        val m = MapStore(); MediaViewStore(m).apply { set(MediaTab.IMAGES, MediaView.BIG); set(MediaTab.FILES, MediaView.SMALL) }
        val again = MediaViewStore(m) // as after a restart: same preferences, new object
        assertEquals(MediaView.BIG, again.get(MediaTab.IMAGES)); assertEquals(MediaView.SMALL, again.get(MediaTab.FILES)); assertEquals(MediaView.SMALL, again.get(MediaTab.VIDEOS))
    }

    @Test fun linksHaveNoChoiceAndStoreNothing() {
        val m = MapStore(); val v = MediaViewStore(m); v.set(MediaTab.LINKS, MediaView.BIG)
        assertTrue(m.m.isEmpty()); assertEquals(MediaView.LIST, v.get(MediaTab.LINKS))
        assertNull(MediaViewRules.prefKey(MediaTab.LINKS))
    }

    @Test fun aDamagedStoredValueFallsBackToThePreset() {
        val m = MapStore(mutableMapOf("media_view_images" to "HUGE", "media_view_files" to "", "media_view_videos" to "small"))
        val v = MediaViewStore(m)
        assertEquals(MediaView.SMALL, v.get(MediaTab.IMAGES)); assertEquals(MediaView.LIST, v.get(MediaTab.FILES)); assertEquals(MediaView.SMALL, v.get(MediaTab.VIDEOS)) // lower case is no name either
    }

    @Test fun everyTabWithAChoiceHasItsOwnPreferenceName() {
        assertEquals(listOf("media_view_images", "media_view_videos", "media_view_files"), MediaViewRules.prefKeys)
        assertTrue(MediaViewRules.isValid("BIG") && MediaViewRules.isValid("SMALL") && MediaViewRules.isValid("LIST"))
        assertFalse(MediaViewRules.isValid("HUGE")); assertFalse(MediaViewRules.isValid(true)); assertFalse(MediaViewRules.isValid(null)); assertFalse(MediaViewRules.isValid(""))
    }

    // --- the place stays
    private val keys = (0 until 60).map { "k$it" }

    @Test fun theEntryAtTheTopStaysAtTheTopWhenTheColumnsChange() {
        val pk = PlaceKeeper(); pk.columns(4); pk.seen(20, keys)
        pk.columns(1) // now a list: the layout reports another index while it settles
        pk.seen(5, keys)
        assertTrue(pk.settling); assertEquals(20, pk.restoreIndex(keys)); pk.done(); assertFalse(pk.settling)
        pk.seen(21, keys); assertEquals(21, pk.restoreIndex(keys)) // after the change the user scrolls again as usual
    }

    @Test fun theSameColumnsChangeNothingAndAnUnseenGridHasNoPlace() {
        val pk = PlaceKeeper(); assertNull(pk.restoreIndex(keys)); pk.columns(4); pk.columns(4); assertFalse(pk.settling)
    }

    @Test fun anEntryThatIsGoneMeansTheTop() {
        assertEquals(0, MediaViewRules.anchorIndex(listOf("a", "b"), "zzz")); assertEquals(1, MediaViewRules.anchorIndex(listOf("a", "b"), "b")); assertEquals(0, MediaViewRules.anchorIndex(emptyList(), null))
    }

    // --- previews: one after the other, a broken file once and never again
    @Test fun aBrokenFileGivesNullOnceAndIsNotTriedAgain() = runBlocking {
        val p = Previews<String>(1000, { it.length.toLong() }); var tries = 0
        assertNull(p.make("pdf1") { tries++; throw java.io.IOException("damaged") })
        assertNull(p.make("pdf1") { tries++; "never" }); assertEquals(1, tries); assertTrue(p.isBroken("pdf1"))
        assertNull(p.make("pdf2") { tries++; throw SecurityException("password") }); assertEquals(2, tries) // a protected file: no crash either
        assertNull(p.make("pdf3") { tries++; throw OutOfMemoryError() }); assertTrue(p.isBroken("pdf3"))
        assertNull(p.make("pdf4") { null }); assertTrue(p.isBroken("pdf4")) // "no picture" is broken too
    }

    @Test fun aGoodPreviewIsKeptAndNotMadeTwice() = runBlocking {
        val p = Previews<String>(1000, { it.length.toLong() }); var made = 0
        assertEquals("page", p.make("a") { made++; "page" }); assertEquals("page", p.make("a") { made++; "again" })
        assertEquals(1, made); assertEquals("page", p.cached("a")); assertFalse(p.isBroken("a"))
    }

    @Test fun previewsAreMadeOneAtATime() = runBlocking {
        val p = Previews<String>(1000, { 1 }); val inside = java.util.concurrent.atomic.AtomicInteger(); val most = java.util.concurrent.atomic.AtomicInteger()
        val jobs = (1..6).map { n -> async(kotlinx.coroutines.Dispatchers.Default) { p.make("f$n") { most.accumulateAndGet(inside.incrementAndGet(), ::maxOf); Thread.sleep(15); inside.decrementAndGet(); "p$n" } } }
        jobs.forEach { it.await() }
        assertEquals(1, most.get())
    }

    @Test fun theLengthOfAVideo() {
        assertEquals("0:00", durationText(0)); assertEquals("0:07", durationText(7_999)); assertEquals("12:34", durationText(754_000)); assertEquals("1:02:03", durationText(3_723_000)); assertEquals("0:00", durationText(-5))
    }
    // --- 0.9.5 Aussehen: Monatskoepfe kleben; der Ort bleibt auch, wenn die neue Ansicht keine Koepfe hat
    @Test fun aHeaderStandsForTheFirstEntryAfterItSoThePlaceSurvivesAViewWithoutHeaders() {
        val keys = listOf("month0", "a", "b", "month1", "c")
        val anchors = MediaViewRules.anchorKeys(keys, listOf(true, false, false, true, false))
        assertEquals(listOf("a", "a", "b", "c", "c"), anchors)
        val noHeaders = listOf("a", "b", "c")
        assertEquals("the header of month 1 was on top: the list without headers stays at c", 2, MediaViewRules.anchorIndex(noHeaders, anchors[3]))
        assertEquals("with headers the header itself is found first, so it stays on top", 0, MediaViewRules.anchorIndex(anchors, "a"))
        assertEquals(emptyList<String>(), MediaViewRules.anchorKeys(emptyList(), emptyList()))
        assertEquals("a header without an entry after it keeps its own key", listOf("a", "month9"), MediaViewRules.anchorKeys(listOf("a", "month9"), listOf(false, true)))
    }

    @Test fun theHeaderThatStaysOnTopIsTheLastOneAtOrAboveTheTopRow() {
        val header = listOf(true, false, false, false, true, false, false)
        assertEquals(0, MediaViewRules.stickyHeader(header, 0)); assertEquals(0, MediaViewRules.stickyHeader(header, 3))
        assertEquals("the next header takes over as soon as its row is at the top", 4, MediaViewRules.stickyHeader(header, 4)); assertEquals(4, MediaViewRules.stickyHeader(header, 6))
        assertNull("a list without headers has none", MediaViewRules.stickyHeader(listOf(false, false), 1)); assertNull(MediaViewRules.stickyHeader(header, -1)); assertNull(MediaViewRules.stickyHeader(emptyList(), 0))
        assertEquals("an index past the end is the end", 4, MediaViewRules.stickyHeader(header.take(6), 99))
    }
}
