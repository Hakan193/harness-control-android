package io.harnesscontrol.app.fs

import io.harnesscontrol.app.core.Funktionen
import io.harnesscontrol.app.core.SettingsSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the texts of strings_fs_s.xml exist in both languages with the same placeholders, every text the code asks for exists, and the settings page has a title for each section. */
class FsStringsTest {
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_fs_s.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
    private fun placeholders(t: String) = Regex("""%\d\$[sd]""").findAll(t).map { it.value }.sorted().toList()

    @Test fun bothLanguagesHaveTheSameTextsAndPlaceholders() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue("no texts found", en.isNotEmpty())
        assertEquals("only in one language", en.keys, de.keys)
        for ((k, v) in en) { assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank()); assertEquals("placeholders of $k", placeholders(v), placeholders(de.getValue(k))) }
    }

    @Test fun everyTextTheCodeAsksForExists() {
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.(fs_s_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue("no texts asked for", asked.isNotEmpty())
        assertEquals("asked for but missing", emptySet<String>(), asked - strings("values").keys)
    }

    @Test fun everySectionOfTheSettingsPageHasATitleInBothLanguages() {
        for (dir in listOf("values", "values-de")) for (s in SettingsSection.entries) assertTrue("$dir fs_s_set_${s.key}", "fs_s_set_${s.key}" in strings(dir).keys)
    }

    @Test fun theSectionsComeInTheOrderOfThePage() {
        assertEquals(listOf("voice", "lock", "background", "display", "functions", "notifications", "backup", "security", "terminal", "about"), SettingsSection.entries.map { it.key })
    }

    @Test fun germanTextsUseRealUmlautsAndNoDigraphSubstitutes() {
        val de = strings("values-de").values.joinToString(" ")
        assertTrue(!Regex("""\b(fuer|ueber|Ueber|koennen|moechte|Einstellungen oeffnen)\b""").containsMatchIn(de))
    }

    /** 0.9.2 integration: the labels of the switches of the page "Funktionen" (res name fn_<key>) exist in both languages; English in values, German (= the title of the list) in values-de. */
    @Test fun everySwitchOfThePageHasAnEnglishAndAGermanLabel() {
        fun labels(dir: String) = Regex("""<string name="(fn_[^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_fn.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }
        val en = labels("values"); val de = labels("values-de")
        assertEquals(Funktionen.alle.map { "fn_${it.first}" }.toSet(), en.keys)
        assertEquals(en.keys, de.keys)
        for ((key, title, _) in Funktionen.alle) {
            assertEquals("German label of $key is the title of the list", title, de.getValue("fn_$key"))
            assertTrue("English label of $key is not the German one", en.getValue("fn_$key").isNotBlank() && en.getValue("fn_$key") != de.getValue("fn_$key"))
        }
    }

    /** The labels are found by name at run time (getIdentifier), so the resource shrinker of the release build would drop them: res/raw/keep.xml must keep them (aapt2 dump on the release APK: 0 fn_ strings without it). */
    @Test fun theShrinkerKeepsTheLabelsOfTheFunctionSwitches() {
        val keep = File(main, "res/raw/keep.xml")
        assertTrue("res/raw/keep.xml missing", keep.isFile)
        assertTrue(Regex("""tools:keep="[^"]*@string/fn_\*""").containsMatchIn(keep.readText()))
    }
}

