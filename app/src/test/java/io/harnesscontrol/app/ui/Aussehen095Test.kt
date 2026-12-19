package io.harnesscontrol.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 0.9.5 Aussehen: what the screens without a picture in the draft (dialogs, changes, scan, head and bars of the terminal, attach menu) take over from the look "Ruhe". Read from the source (as in Fluessig095Test):
 * the code font is the one of the draft (Geist Mono) wherever code or a command is shown, the margins are the named ones, the entries of every menu come in one after the other.
 */
class Aussehen095Test {
    private val ui = File("src/main/java/io/harnesscontrol/app/ui")
    private fun src(name: String) = File(ui, name).readText()

    @Test fun codeIsSetInTheCodeFontOfTheDraftExceptTheLiveTerminalText() {
        val hits = ui.walkTopDown().filter { it.isFile && it.extension == "kt" }.flatMap { f -> f.readLines().withIndex().filter { "FontFamily.Monospace" in it.value }.map { f.name to it.value } }.toList()
        assertEquals("only the picture of the live terminal keeps the system monospace (box drawing characters must line up): $hits", 1, hits.size)
        assertTrue(hits.single().second.contains("TERMINAL_TEXT"))
    }

    @Test fun theAttachMenuHasItsEntriesOneAfterTheOtherLikeTheOtherMenus() {
        val chat = src("ChatScreens.kt")
        val menu = chat.substring(chat.indexOf("DropdownMenu(expanded = attachMenu"), chat.indexOf("ToolLabel(Icons.Rounded.Bolt"))
        val entries = Regex("""DropdownMenuItem\(|AttachPasteItem\(""").findAll(menu).count()
        assertEquals("every entry of the attach menu is staggered", entries, Regex("""staffel\(attachIndex\+\+\)""").findAll(menu).count())
        assertTrue("the entries of the paste, the camera, the video and the file stay in this menu", entries == 5)
    }

    @Test fun theScreensWithoutAPictureUseTheNamedMargins() {
        for (f in listOf("TurnDiffUi.kt", "ShareScreens.kt")) assertTrue(f, src(f).contains("ThemaWerte.RAND_BLOCK"))
        assertTrue("the banners of the terminal", src("TerminalScreen.kt").contains("ThemaWerte.RAND_BLOCK"))
        assertTrue("the full width button of the changes has the height of the other gold buttons", src("TurnDiffUi.kt").contains("ThemaWerte.KNOPF_HOEHE"))
    }
}
