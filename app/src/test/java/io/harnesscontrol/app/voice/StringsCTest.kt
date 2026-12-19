package io.harnesscontrol.app.voice

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StringsCTest {
    private val res = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/res").exists() }.resolve("src/main/res")
    private fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(res, "$dir/strings_c.xml").readText()).map { it.groupValues[1] }.toSet()

    @Test fun everyTextOfPackageCExistsInBothLanguages() { assertTrue(names("values").size > 20); assertEquals(names("values"), names("values-de")) }

    @Test fun everyErrorOfTheVoiceHasATextInTheScreenCode() {
        val ui = File(res, "../java/io/harnesscontrol/app/ui/VoiceUi.kt").readText()
        for (e in VoiceError.entries) assertTrue("no text for $e", ui.contains("VoiceError.$e ->"))
    }
}
