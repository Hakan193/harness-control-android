package io.harnesscontrol.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the texts of strings_fs_n.xml exist in both languages with the same placeholders, and every `fs_n_` text the code asks for exists. */
class StringsFsNTest {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_fs_n.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue("no texts found", en.isNotEmpty())
        assertEquals("only in one language", en.keys, de.keys)
        for ((k, v) in en) { assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals("placeholders of $k", placeholders(v), placeholders(de.getValue(k))) }
    }

    @Test fun everyTextTheCodeAsksForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.(fs_n_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("no texts asked for", asked.isNotEmpty())
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values").keys)
    }

    private fun plurals(dir: String) = Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_fs_n.xml").readText())
        .associate { it.groupValues[1] to Regex("""quantity="(\w+)"""").findAll(it.groupValues[2]).map { q -> q.groupValues[1] }.toList() }

    @Test fun thePluralsExistInBothLanguagesWithOneAndOtherAndEveryOneTheCodeAsksForExists() {
        val en = plurals("values"); val de = plurals("values-de")
        assertEquals(en, de)
        for ((k, q) in en) assertEquals("$k", listOf("one", "other"), q)
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.plurals\.(fs_n_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("no plurals asked for", asked.isNotEmpty())
        assertEquals(emptySet<String>(), asked - en.keys)
    }
}
