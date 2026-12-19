package io.harnesscontrol.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** strings_fs_k.xml exists in both languages with the same placeholders, German with real umlauts, and every fs_k_ text the code asks for exists. */
class StringsFsKTest {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_fs_k.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue("no texts found", en.isNotEmpty()); assertEquals(en.keys, de.keys)
        for ((k, v) in en) { assertTrue(k, v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals(k, placeholders(v), placeholders(de.getValue(k))) }
    }
    @Test fun germanHasRealUmlautsNoTranscriptions() {
        val de = strings("values-de").values.joinToString(" ")
        assertTrue(de.contains("ä") && de.contains("ü")); assertFalse(Regex("""\b(verfuegbar|Spaeter|pruefen|Pruefsumme)\b""").containsMatchIn(de))
    }
    @Test fun everyTextTheCodeAsksForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.(fs_k_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(asked.isNotEmpty()); assertEquals(emptySet<String>(), asked - strings("values").keys)
    }
}
