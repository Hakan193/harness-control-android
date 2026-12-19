package io.harnesscontrol.app.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import io.harnesscontrol.app.chat.Attachment
import io.harnesscontrol.app.chat.FileFetch
import io.harnesscontrol.app.chat.Item
import io.harnesscontrol.app.chat.MediaTab
import io.harnesscontrol.app.chat.MediaView
import io.harnesscontrol.app.chat.MediaViewStore
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.Way
import io.harnesscontrol.app.keys.TextStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.rules.RuleChain
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runners.model.Statement
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.ConscryptMode
import java.time.Instant

/**
 * 0.9.5 package "Medien": the page of a chat with the tabs Bilder, Videos, Dateien and Links, drawn on the JVM with a stand-in for the fetch and the service. The numbers of the points are those of the order:
 * 1 tabs, 2 grid by month, 3 files with search, 4 links with the question, 5 "Im Chat zeigen", 6 selection, 7 gone, 8 empty states.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "de-w384dp-h832dp-440dpi")
@ConscryptMode(ConscryptMode.Mode.OFF)
class MediaPageTest {
    val rule = createComposeRule()
    @get:Rule val chain: TestRule = RuleChain.outerRule(RetryOnComposeRuntimeRace()).around(rule)

    private fun at(iso: String) = Instant.parse(iso).epochSecond.toDouble()
    private fun pic(fid: String, ts: Double) = TextItem("f:$fid", ts, Sender.USER, "$fid.jpg", Attachment("$fid.jpg", "", 1000, Way.UP, fid, "image/jpeg"))
    private fun file(fid: String, ts: Double, name: String, sender: Sender) = TextItem("f:$fid", ts, sender, name, Attachment(name, "", 2048, Way.DOWN, fid, "application/octet-stream"))
    private val items: List<Item> = listOf(
        TextItem("t1", at("2026-11-29T10:00:00Z"), Sender.ASSISTANT, "Doku: https://example.com/doc sowie http://localhost:3000 und http://192.168.0.5/x"),
        pic("i3", at("2026-11-30T12:00:00Z")), pic("i2", at("2026-12-02T12:00:00Z")), pic("i1", at("2026-12-15T12:00:00Z")),
        file("f1", at("2026-12-10T09:00:00Z"), "Report.pdf", Sender.ASSISTANT), file("f2", at("2026-12-11T09:00:00Z"), "notizen.txt", Sender.USER),
    )
    private val shown = mutableListOf<String>(); private val opened = mutableListOf<Attachment>(); private var closed = 0
    private class MapStore(val m: MutableMap<String, String> = HashMap()) : TextStore {
        override fun get(name: String) = m[name]
        override fun put(name: String, value: String) { m[name] = value }
        override fun remove(name: String) { m.remove(name) }
    }
    private var store = MapStore()

    private fun page(list: List<Item> = items, start: MediaTab = MediaTab.IMAGES, fetch: (Attachment) -> FileFetch = { FileFetch.Offline }, probe: (Attachment) -> Boolean? = { true }, localFile: (Attachment) -> java.io.File? = { null }, fontScale: Float = 1f) {
        rule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                MaterialTheme {
                    MediaPage("Bot", list, start, true, { s, _ -> if (s == Sender.ASSISTANT) "Bot" else null }, MediaViewStore(store), { fetch(it) }, { probe(it) }, { localFile(it) }, { opened += it }, { shown += it }, { closed++ })
                }
            }
        }
        until { rule.onAllNodesWithText("Wird geladen …").fetchSemanticsNodes().isEmpty() } // the index is made off the main thread
    }
    private fun until(c: () -> Boolean) = rule.waitUntil(5000, c)
    private fun tab(label: String) = rule.onNodeWithText(label)

    // --- 1: the tabs and what they open at
    @Test fun fourTabsWithTheirCountsAllSeenWithoutScrollingAndEachAtLeast48dpHigh() {
        page()
        tab("Bilder 3").assertIsDisplayed(); tab("Videos 0").assertIsDisplayed(); tab("Dateien 2").assertIsDisplayed(); tab("Links 1").assertIsDisplayed()
        val tabs = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        for (i in 0 until 4) assertTrue("tab $i ${tabs[i].getUnclippedBoundsInRoot()}", tabs[i].fetchSemanticsNode().size.height >= with(rule.density) { 48.dp.roundToPx() })
        assertTrue("the last tab ends inside the 384 dp of the phone", tabs[3].getUnclippedBoundsInRoot().right <= 384.dp)
    }

    // 0.9.5 Aussehen: at 130 % system font the four tabs may scroll, but none is cut and each can be reached
    @Test fun atFontScale130NoTabIsCutAndEachCanBeScrolledIntoView() {
        page(fontScale = 1.3f)
        for (l in listOf("Bilder 3", "Videos 0", "Dateien 2", "Links 1")) tab(l).performScrollTo().assertIsDisplayed()
        val tabs = rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab))
        for (i in 0 until 4) assertTrue("tab $i ${tabs[i].getUnclippedBoundsInRoot()}", tabs[i].fetchSemanticsNode().size.height >= with(rule.density) { 48.dp.roundToPx() })
    }

    @Test fun theHeadShowsTheChatNameInCapitalsAboveTheTitleMedien() {
        page(); rule.onNodeWithText("BOT").assertIsDisplayed(); rule.onNodeWithText("Medien").assertIsDisplayed()
    }

    @Test fun bigTilesCarryNameAndDayUnderThePictureAndNoMonthHeader() {
        page(many(3)); switchTo("Große Kacheln")
        rule.onNode(hasText("p3.jpg") and hasText(" · 15.12.2026")).assertIsDisplayed() // "Name · day" under the tile
        rule.onAllNodesWithText("DEZEMBER 2026").assertCountEquals0() // the day under the picture replaces the headers; small tiles and the list keep them
        switchTo("Kleine Kacheln"); rule.onNodeWithText("DEZEMBER 2026").assertIsDisplayed()
    }

    @Test fun thePageOpensAtTheTabItWasAskedFor() {
        page(start = MediaTab.FILES)
        rule.onNodeWithText("Report.pdf").assertIsDisplayed()
    }

    // --- 2: pictures by month, newest first
    @Test fun picturesStandUnderTheirMonthNewestFirst() {
        page()
        rule.onNodeWithText("DEZEMBER 2026").assertIsDisplayed(); rule.onNodeWithText("NOVEMBER 2026").assertIsDisplayed() // 0.9.5 Aussehen: month headers in capitals
        val top = { d: String -> rule.onNodeWithContentDescription(d, substring = true).getUnclippedBoundsInRoot().top.value }
        assertTrue("the newest picture before the older one", top("Bild i1.jpg") <= top("Bild i2.jpg"))
        assertTrue("December before November", top("Bild i2.jpg") < top("Bild i3.jpg"))
        val left = { d: String -> rule.onNodeWithContentDescription(d, substring = true).getUnclippedBoundsInRoot().left.value }
        assertTrue("left to right, newest first", left("Bild i1.jpg") < left("Bild i2.jpg"))
        for (n in listOf("i1", "i2", "i3")) assertTrue(n, rule.onNodeWithContentDescription("Bild $n.jpg", substring = true).getUnclippedBoundsInRoot().width >= 48.dp)
    }

    // --- 3: files with name, kind, size, date, sender, and the search
    @Test fun aFileShowsKindSizeDateAndWhoSentIt() {
        page(start = MediaTab.FILES)
        // 0.9.5 Aussehen: the day stands at the right of the name, the second line is "sender · kind · size"; the same four facts as before
        rule.onNode(hasText("Report.pdf") and hasText("Bot · PDF · 2 KB") and hasText("10.12.2026")).assertIsDisplayed() // sender = the agent, kind, size (2048 bytes), day
        rule.onNode(hasText("notizen.txt") and hasText("Du · Text · 2 KB") and hasText("11.12.2026")).assertIsDisplayed() // my own file: "Du"
    }

    @Test fun theSearchNarrowsTheFilesByName() {
        page(start = MediaTab.FILES)
        rule.onNode(hasSetTextAction()).performTextInput("notiz")
        until { rule.onAllNodesWithText("Report.pdf").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("notizen.txt").assertIsDisplayed()
        rule.onNode(hasSetTextAction()).performTextInput("zzz")
        until { rule.onAllNodesWithText("Keine Datei hat diesen Namen.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Keine Datei hat diesen Namen.").assertIsDisplayed()
    }

    @Test fun aTapOnAFileHandsItToTheFileCardOfTheChat() {
        page(start = MediaTab.FILES)
        rule.onNodeWithText("Report.pdf").performClick()
        assertEquals(listOf("Report.pdf"), opened.map { it.name })
    }

    // --- 4: links
    @Test fun linksShowTheAddressAndInnerAddressesAreLeftOut() {
        page(start = MediaTab.LINKS)
        rule.onNodeWithText("https://example.com/doc").assertIsDisplayed()
        rule.onAllNodesWithText("localhost", substring = true).assertCountEquals0(); rule.onAllNodesWithText("192.168", substring = true).assertCountEquals0()
    }

    @Test fun aLinkAsksBeforeItIsOpened() {
        page(start = MediaTab.LINKS)
        rule.onNodeWithText("https://example.com/doc").performClick()
        rule.onNodeWithText("Diesen Link öffnen?").assertIsDisplayed(); rule.onAllNodesWithText("https://example.com/doc").assertCountAtLeast2()
    }

    // --- 5: show in chat
    @Test fun showInChatNamesTheMessageOfTheEntry() {
        shown.clear(); page(start = MediaTab.FILES)
        rule.onAllNodesWithContentDescription("Im Chat zeigen")[0].performClick()
        assertEquals(listOf("f:f2"), shown) // the newest file is the first row
        shown.clear(); rule.onNodeWithText("Links 1").performClick()
        rule.onAllNodesWithContentDescription("Im Chat zeigen")[0].performClick()
        assertEquals(listOf("t1"), shown)
    }

    // --- 6: selection by long press
    @Test fun aLongPressSelectsAndTheBarOffersShareAndSave() {
        page(start = MediaTab.FILES)
        rule.onNodeWithText("notizen.txt").performTouchInput { longClick() }
        rule.onNodeWithText("1 ausgewählt").assertIsDisplayed()
        rule.onNodeWithContentDescription("Teilen").assertIsDisplayed(); rule.onNodeWithContentDescription("In einem Ordner speichern").assertIsDisplayed()
        rule.onNodeWithText("Report.pdf").performClick() // while something is selected a tap selects too
        rule.onNodeWithText("2 ausgewählt").assertIsDisplayed()
        rule.onNodeWithContentDescription("Auswahl aufheben").performClick()
        rule.onAllNodesWithText("2 ausgewählt").assertCountEquals0(); assertTrue("no delete anywhere", rule.onAllNodesWithContentDescription("Löschen").fetchSemanticsNodes().isEmpty())
    }

    // --- 7: what the service no longer has
    @Test fun aFileTheServiceDroppedSaysSoInsteadOfBeingEmpty() {
        page(start = MediaTab.FILES, probe = { it.name != "Report.pdf" })
        until { rule.onAllNodesWithText("Nicht mehr auf dem Server").fetchSemanticsNodes().size == 1 }
        rule.onNodeWithText("Nicht mehr auf dem Server").assertIsDisplayed()
        rule.onNodeWithText("Report.pdf").performClick(); assertTrue("a dropped file is not opened", opened.isEmpty())
    }

    @Test fun aPictureTheServiceDroppedSaysSoOnItsTile() {
        page(fetch = { FileFetch.Gone })
        until { rule.onAllNodesWithContentDescription("Nicht mehr auf dem Server", substring = true).fetchSemanticsNodes().size == 3 }
    }

    // --- 8: empty states
    @Test fun everyEmptyTabSaysInOneSentenceThatThereIsNothingYet() {
        page(emptyList())
        rule.onNodeWithText("In diesem Chat gibt es noch keine Bilder.").assertIsDisplayed()
        rule.onNodeWithText("Videos 0").performClick(); rule.onNodeWithText("In diesem Chat gibt es noch keine Videos.").assertIsDisplayed()
        rule.onNodeWithText("Dateien 0").performClick(); rule.onNodeWithText("In diesem Chat gibt es noch keine Dateien.").assertIsDisplayed()
        rule.onNodeWithText("Links 0").performClick(); rule.onNodeWithText("In diesem Chat gibt es noch keine Links.").assertIsDisplayed()
    }

    // --- Nachtrag 01:08: big tiles, small tiles, list; the choice per tab; the place stays
    private fun many(n: Int): List<Item> = (1..n).map { pic("p$it", at("2026-12-15T12:00:00Z") + it) } // p<n> is the newest
    private fun width(desc: String) = rule.onNodeWithContentDescription(desc, substring = true).getUnclippedBoundsInRoot().width.value
    private fun switchTo(label: String) { rule.onNodeWithContentDescription("Ansicht ändern").performClick(); rule.onNodeWithText(label).performClick() }

    @Test fun picturesStartAsSmallTilesFourInARowAndBigTilesAreTwo() {
        page(many(9))
        assertEquals("small: 4 side by side at 384 dp", 4, rule.onAllNodesWithContentDescription("Bild p", substring = true).fetchSemanticsNodes().count { it.positionInRoot.y == rule.onNodeWithContentDescription("Bild p9.jpg", substring = true).fetchSemanticsNode().positionInRoot.y })
        assertTrue(width("Bild p9.jpg") in 80f..100f)
        switchTo("Große Kacheln")
        assertTrue("big: about half the width", width("Bild p9.jpg") in 170f..195f)
        assertEquals(MediaView.BIG, MediaViewStore(store).get(MediaTab.IMAGES))
    }

    @Test fun theListShowsSmallPreviewNameSizeDateAndSenderOfAPicture() {
        page(many(3)); switchTo("Liste")
        rule.onNode(hasText("p3.jpg") and hasText("Du · 1000 B") and hasText("15.12.2026")).assertIsDisplayed() // name, "sender · size", day (all three lines look alike, so the row is found by its name)
        assertEquals(MediaView.LIST, MediaViewStore(store).get(MediaTab.IMAGES)); assertEquals("files keep their own choice", MediaView.LIST, MediaViewStore(store).get(MediaTab.FILES))
    }

    @Test fun theChoiceIsKeptPerTabAndAfterARestart() {
        store = MapStore(mutableMapOf("media_view_files" to "BIG", "media_view_images" to "LIST"))
        page(many(3), start = MediaTab.FILES)
        rule.onNodeWithText("Bilder 3").performClick(); rule.onNodeWithText("p3.jpg").assertIsDisplayed() // the pictures were kept as a list
    }

    @Test fun aDamagedStoredViewFallsBackToThePreset() {
        store = MapStore(mutableMapOf("media_view_images" to "HUGE"))
        page(many(9)); assertTrue(width("Bild p9.jpg") in 80f..100f)
    }

    @Test fun theActiveViewIsMarkedAsSelectedInTheMenu() {
        page(many(3)); rule.onNodeWithContentDescription("Ansicht ändern").performClick()
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and hasText("Kleine Kacheln")).assertExists() // a selectable row carries its text itself (merged), so text and "selected" are on one node
        rule.onAllNodes(SemanticsMatcher.expectValue(SemanticsProperties.Selected, true) and (hasText("Große Kacheln") or hasText("Liste"))).assertCountEquals0() // and only that one
    }

    @Test fun theLinksTabHasNoViewButton() {
        page(start = MediaTab.LINKS); assertTrue(rule.onAllNodesWithContentDescription("Ansicht ändern").fetchSemanticsNodes().isEmpty())
    }

    @Test fun openingAndShowInChatAndSelectionWorkInEveryView() {
        page(start = MediaTab.FILES)
        for (v in listOf("Große Kacheln", "Kleine Kacheln", "Liste")) {
            shown.clear(); opened.clear(); switchTo(v)
            rule.onNodeWithText("Report.pdf").performClick(); assertEquals(v, listOf("Report.pdf"), opened.map { it.name })
            rule.onNodeWithText("notizen.txt").performTouchInput { longClick() }; rule.onNodeWithText("1 ausgewählt").assertIsDisplayed()
            rule.onAllNodesWithContentDescription("Im Chat zeigen")[0].performClick(); assertEquals(v, listOf("f:f2"), shown) // the button of the bar comes first
            rule.onNodeWithContentDescription("Auswahl aufheben").performClick()
        }
    }

    @Test fun theSelectionStaysWhenTheViewChanges() {
        page(start = MediaTab.FILES)
        rule.onNodeWithText("notizen.txt").performTouchInput { longClick() }; rule.onNodeWithText("1 ausgewählt").assertIsDisplayed()
        switchTo("Große Kacheln")
        rule.onNodeWithText("1 ausgewählt").assertIsDisplayed()
        rule.onNodeWithText("Report.pdf").performClick() // still in selecting mode: a tap selects the second
        rule.onNodeWithText("2 ausgewählt").assertIsDisplayed()
    }

    @Test fun theTopEntryStaysOnTopWhenTheViewChanges() {
        page(many(40))
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(20) // the grid only: the row of the tabs scrolls sideways too, so hasScrollAction() would find two
        val top = rule.onAllNodesWithContentDescription("Bild p", substring = true).fetchSemanticsNodes().minByOrNull { it.positionInRoot.y * 1000 + it.positionInRoot.x }!!
        val name = top.config[SemanticsProperties.ContentDescription].first().substringAfter("Bild ").substringBefore(",")
        switchTo("Liste")
        until { rule.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText(name).assertIsDisplayed()
        val listTop = rule.onNodeWithText("Bilder 40").getUnclippedBoundsInRoot().bottom.value // the tabs end where the list starts
        assertTrue("the entry that was on top is still at the top of the list (below the header that stays on top)", rule.onNodeWithText(name).getUnclippedBoundsInRoot().top.value - listTop < 100f)
    }

    // --- Nachtrag 01:10: videos and the filter by ending
    private fun clip(fid: String, name: String, mime: String = "video/mp4") = TextItem("f:$fid", at("2026-12-12T09:00:00Z"), Sender.ASSISTANT, name, Attachment(name, "", 5 * 1024 * 1024, Way.DOWN, fid, mime))
    private val mixed: List<Item> = items + listOf(clip("v1", "Clip.mp4"), clip("v2", "Walk.MOV", "application/octet-stream"), file("f3", at("2026-12-09T09:00:00Z"), "Zahlen.xlsx", Sender.USER), file("f4", at("2026-12-09T10:00:00Z"), "Plan.PDF", Sender.USER))

    @Test fun videosAreOnlyUnderVideosAndShowNameAndSizeWithoutAPreview() {
        page(mixed, start = MediaTab.VIDEOS)
        tab("Videos 2").assertIsDisplayed(); tab("Dateien 4").assertIsDisplayed(); tab("Bilder 3").assertIsDisplayed()
        rule.onNodeWithText("Clip.mp4").assertIsDisplayed(); rule.onNodeWithText("Walk.MOV").assertIsDisplayed()
        rule.onNodeWithText("Clip.mp4").performClick(); assertEquals(listOf("Clip.mp4"), opened.map { it.name }) // opens like a file
        // 0.9.5 Aussehen: a video tile carries "name · day", no size; the size is in the second line of the list
        switchTo("Liste"); assertEquals("both videos show their size in the list", 2, rule.onAllNodesWithText("Bot · " + sizeText(5L * 1024 * 1024)).fetchSemanticsNodes().size)
        rule.onNodeWithText("Dateien 4").performClick(); assertTrue(rule.onAllNodesWithText("Clip.mp4").fetchSemanticsNodes().isEmpty())
    }

    @Test fun aBrokenVideoOrPdfShowsItsSignAndNoCrash() {
        val junk = java.io.File.createTempFile("junk", ".bin").apply { writeText("not a video, not a pdf"); deleteOnExit() }
        page(mixed, start = MediaTab.VIDEOS, localFile = { junk })
        rule.onNodeWithText("Clip.mp4").assertIsDisplayed(); rule.onNodeWithText("Dateien 4").performClick(); rule.onNodeWithText("Report.pdf").assertIsDisplayed()
        switchTo("Große Kacheln"); rule.onNodeWithText("Report.pdf").assertIsDisplayed(); assertTrue("the sign of a PDF with its kind", rule.onAllNodesWithText("PDF").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun theFilterRowHasAllAndEachEndingWithItsNumberMostFrequentFirst() {
        page(mixed, start = MediaTab.FILES)
        rule.onNodeWithText("Alle").assertIsDisplayed()
        val chips = listOf("PDF 2", "TXT 1", "XLSX 1").map { rule.onNodeWithText(it).apply { assertIsDisplayed() }.getUnclippedBoundsInRoot().left.value }
        assertEquals("most frequent first, then alphabetical", chips.sorted(), chips)
    }

    @Test fun severalEndingsCanBeChosenAndAllClearsThem() {
        page(mixed, start = MediaTab.FILES)
        rule.onNodeWithText("PDF 2").performClick(); rule.onNodeWithText("XLSX 1").performClick()
        until { rule.onAllNodesWithText("notizen.txt").fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithText("Report.pdf").assertIsDisplayed(); rule.onNodeWithText("Zahlen.xlsx").assertIsDisplayed()
        rule.onNodeWithText("Alle").performClick(); until { rule.onAllNodesWithText("notizen.txt").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun searchAndFilterWorkTogetherAndNoHitSaysSoWithAButtonToClear() {
        page(mixed, start = MediaTab.FILES)
        rule.onNodeWithText("PDF 2").performClick(); rule.onNode(hasSetTextAction()).performTextInput("zahlen")
        until { rule.onAllNodesWithText("Keine Datei mit dieser Endung und diesem Namen.").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Filter aufheben").performClick()
        until { rule.onAllNodesWithText("Zahlen.xlsx").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Zahlen.xlsx").assertIsDisplayed()
    }

    @Test fun theFilterIsNotKeptWhenThePageIsOpenedAgain() {
        page(mixed, start = MediaTab.FILES); rule.onNodeWithText("PDF 2").performClick()
        until { rule.onAllNodesWithText("notizen.txt").fetchSemanticsNodes().isEmpty() }
        assertTrue("nothing about the filter in the stored settings", store.m.keys.none { it.contains("filter") || it.contains("ext") })
    }

    @Test fun theBackArrowClosesThePage() {
        closed = 0; page()
        rule.onNodeWithContentDescription("Zurück").performClick(); assertEquals(1, closed)
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountEquals0() { assertEquals(0, fetchSemanticsNodes().size) }
private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountAtLeast2() { assertTrue(fetchSemanticsNodes().size >= 2) }
private fun androidx.compose.ui.test.SemanticsNodeInteractionCollection.assertCountAtLeast1() { assertTrue(fetchSemanticsNodes().isNotEmpty()) }

/**
 * Compose 1.13.0 under Robolectric throws, in about one test of 40 and only in the first composition of a test (the NPE is inside `CompositionImpl.addPendingInvalidationsLocked`, no code of the app is on the stack
 * below `setContent`), `Cannot invoke "RecomposeScopeImpl.invalidateForResult(Object)" because "scope" is null`. Alone every test passes (6 of 6); the other Compose test classes of the app never showed it.
 * The test is run again, at most twice, and only for exactly this NPE; every other failure counts at once.
 */
private class RetryOnComposeRuntimeRace : TestRule {
    override fun apply(base: Statement, description: Description) = object : Statement() {
        override fun evaluate() {
            var left = 2
            while (true) {
                try { base.evaluate(); return } catch (e: NullPointerException) {
                    if (left-- == 0 || e.message?.contains("RecomposeScopeImpl.invalidateForResult") != true) throw e
                }
            }
        }
    }
}
