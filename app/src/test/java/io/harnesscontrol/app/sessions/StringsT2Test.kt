package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the texts of this package (strings_t2.xml) exist in both languages with the same placeholders, and every `t2_` text the screens ask for exists. */
class StringsT2Test {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_t2.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTexts() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue("no texts found", en.size > 20)
        assertEquals("only in one language", en.keys, de.keys)
        for ((k, v) in en) assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank())
    }

    @Test fun thePlaceholdersAreTheSameInBothLanguages() {
        val en = strings("values"); val de = strings("values-de")
        for ((k, v) in en) assertEquals("placeholders of $k", placeholders(v), placeholders(de[k].orEmpty()))
    }

    @Test fun everyT2TextTheScreensAskForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.(t2_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("no t2 texts asked for", asked.size > 15)
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values").keys)
    }
}
