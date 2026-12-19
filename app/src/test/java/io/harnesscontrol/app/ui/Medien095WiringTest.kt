package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5 package "Medien": the entry points are wired and the names do not clash, the texts exist in both languages, the page only uses what the chat itself offers (point 8, guests).
 */
class Medien095WiringTest {
    private val main = File("src/main")
    private val chat = File(main, "java/io/harnesscontrol/app/ui/ChatScreens.kt").readText()
    private val page = File(main, "java/io/harnesscontrol/app/ui/MediaPage.kt").readText()
    private fun strings(dir: String, file: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/$file").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]|%d""").findAll(t).map { it.value }.sorted().toList()

    @Test fun aTapOnTheNameAndTheMenuOpenThePage() {
        assertEquals("one place for the name or picture, one for the menu", 2, Regex("""mediaTab = io\.harnesscontrol\.app\.chat\.MediaTab\.IMAGES""").findAll(chat).count())
        assertTrue(chat.contains("entry(Icons.Rounded.PhotoLibrary, R.string.media_menu)"))
        assertTrue(chat.contains("clickable(onClickLabel = mediaOpenDesc"))
        assertTrue("the menu entry of the page is not hidden from guests", !chat.contains("if (!guest) entry(Icons.Rounded.PhotoLibrary"))
    }

    @Test fun theFolderOnTheServerHasItsOwnNameSoTheTwoAreNotMixedUp() {
        for (dir in listOf("values", "values-de")) {
            val s = strings(dir, "strings.xml") + strings(dir, "strings_095m.xml")
            assertNotEquals(dir, s.getValue("chat_files"), s.getValue("media_menu"))
            assertTrue("$dir: ${s.getValue("chat_files")}", s.getValue("chat_files").contains("Server"))
            assertTrue(dir, s.getValue("chat_files_title").contains("%1\$s") && s.getValue("chat_files_title").contains("Server"))
        }
        assertTrue(strings("values-de", "strings.xml").getValue("help_chat").contains("\\\"Serverordner\\\" zeigt diesen Ordner"))
    }

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values", "strings_095m.xml"); val de = strings("values-de", "strings_095m.xml")
        assertTrue(en.size >= 30); assertEquals(en.keys, de.keys)
        for ((k, v) in en) { assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals("placeholders of $k", placeholders(v), placeholders(de.getValue(k))) }
    }

    @Test fun everyTextThePageAsksForExists() {
        val asked = Regex("""R\.string\.(media_\w+)""").findAll(page + chat).map { it.groupValues[1] }.toSet()
        assertTrue(asked.size >= 25)
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values", "strings_095m.xml").keys)
    }

    @Test fun everyEmptyStateIsOneClearSentence() {
        val de = strings("values-de", "strings_095m.xml")
        for (k in listOf("media_empty_images", "media_empty_videos", "media_empty_files", "media_empty_links", "media_empty_search", "media_empty_filter")) assertTrue(k, de.getValue(k).endsWith(".") && de.getValue(k).count { it == '.' } == 1)
    }

    @Test fun theLinkQuestionIsTheSameAsInTheBubble() {
        assertTrue(page.contains("R.string.md_open_link") && page.contains("R.string.md_open_link_text") && page.contains("Intent.CATEGORY_BROWSABLE"))
        assertTrue("the page opens nothing without the question", Regex("""startActivity\(Intent\(Intent\.ACTION_VIEW""").findAll(page).count() == 1)
    }

    @Test fun thePageDoesNotAddAnythingColouredOrGlassy() {
        assertTrue("no fixed colours: the theme only", !Regex("""Color\(0x|Color\.(Red|Green|Blue|Black|White|Gray|Yellow)|blur\(|RenderEffect""").containsMatchIn(page))
    }

    @Test fun noDeleteAndNoCopyOfTheHistoryOnTheDisk() {
        assertTrue(!Regex("""\.delete\(|deleteRecursively|writeText|writeBytes""").containsMatchIn(page))
        assertTrue(!page.contains("HistoryStore") && !page.contains("loadAll"))
    }

    // --- / 01:10
    @Test fun shapesOfThePageComeFromThemaWerteNotFromNumbers() {
        // 0.9.5 Aussehen: the radii of the draft (tiles 14 and 10, preview 12, PDF sheet 4, filter 16, menu 22) are named values in ThemaWerte; the page writes no radius as a number
        assertTrue("no radius as a number", !Regex("""RoundedCornerShape\(\s*[0-9]""").containsMatchIn(page) && !page.contains("CutCornerShape("))
        for (k in listOf("ECKE_KACHEL_GROSS", "ECKE_KACHEL_KLEIN", "ECKE_VORSCHAU", "ECKE_PDF_SEITE", "ECKE_FILTER", "ECKE_MENUE", "ECKE_MENUEZEILE")) assertTrue(k, page.contains("ThemaWerte.$k"))
    }

    @Test fun theViewOfATabIsStoredWhenItIsChangedAndTheFilterIsNeverStored() {
        assertTrue(chat.contains("MediaViewStore(") && chat.contains("PrefsText(pinPrefs)"))
        assertTrue(page.contains("views.set(tab, v)") && page.contains("views.get(it)"))
        assertTrue("the filter lives for this visit only", !page.contains("rememberSaveable") && !Regex("""extSel[^\n]*(views|PrefsText|edit\(\))""").containsMatchIn(page))
    }

    @Test fun theViewTextsAndTheFilterTextsExistInBothLanguages() {
        for (dir in listOf("values", "values-de")) {
            val s = strings(dir, "strings_095m.xml")
            for (k in listOf("media_view_button", "media_view_big", "media_view_small", "media_view_list", "media_filter_all", "media_filter_none", "media_filter_clear", "media_filter_chip", "media_tab_videos", "media_empty_videos", "media_empty_filter")) assertTrue("$dir $k", s.getValue(k).isNotBlank())
        }
        val de = strings("values-de", "strings_095m.xml")
        assertEquals("Alle", de.getValue("media_filter_all")); assertEquals("Ohne Endung", de.getValue("media_filter_none")); assertEquals("Filter aufheben", de.getValue("media_filter_clear"))
    }

    @Test fun previewsOnlyReadFilesThatAreOnThePhoneAlready() {
        val pv = File(main, "java/io/harnesscontrol/app/ui/MediaPreviews.kt").readText()
        assertTrue("the preview asks localFile, never the fetch", page.contains("env.localFile(att)") && !pv.contains("FileFetch") && !pv.contains("ChatHub") && !pv.contains("download"))
        assertTrue("one preview at a time, a broken file once", pv.contains("Previews<Preview>") && pv.contains("page.close()") && pv.contains("renderer.close()") && pv.contains("pfd.close()"))
    }
}
