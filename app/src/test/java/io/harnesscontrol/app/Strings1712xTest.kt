package io.harnesscontrol.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** -X: the texts of strings_1712x.xml exist in both languages with the same placeholders, and every text of that file the code asks for exists. */
class Strings1712xTest {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_1712x.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue("no texts found", en.isNotEmpty())
        assertEquals("only in one language", en.keys, de.keys)
        for ((k, v) in en) { assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals("placeholders of $k", placeholders(v), placeholders(de.getValue(k))) }
    }

    @Test fun everyTextTheCodeAsksForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.((?:lock|bak)1712_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("no texts asked for", asked.isNotEmpty())
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values").keys)
    }
}
