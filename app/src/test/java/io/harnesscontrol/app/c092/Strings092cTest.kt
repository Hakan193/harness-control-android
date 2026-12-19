package io.harnesscontrol.app.c092

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 0.9.2 C: the texts of strings_092c.xml exist in both languages with the same placeholders, and every c092 text the code asks for exists. */
class Strings092cTest {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<(?:string|plurals) name="([^"]+)"[^>]*>(.*?)</(?:string|plurals)>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_092c.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]|%d""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue(en.isNotEmpty())
        assertEquals(en.keys, de.keys)
        for ((k, v) in en) { assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals("placeholders of $k", placeholders(v), placeholders(de.getValue(k))) }
    }

    @Test fun everyTextTheCodeAsksForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.(?:string|plurals)\.(c092_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(asked.isNotEmpty())
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values").keys)
    }

    @Test fun theWidgetAndTheShareTargetAreDeclared() {
        val m = File(main, "AndroidManifest.xml").readText()
        assertTrue(m.contains(".chat.ChatWidget") && m.contains("@xml/chat_widget_info") && m.contains(".BubbleActivity") && m.contains("allowEmbedded=\"true\"") && m.contains(".chat.LiveStopReceiver"))
        assertTrue(File(main, "res/xml/shortcuts.xml").readText().contains("<share-target") && File(main, "res/xml/shortcuts.xml").readText().contains("io.harnesscontrol.app.category.SHARE_CHAT"))
    }
}
