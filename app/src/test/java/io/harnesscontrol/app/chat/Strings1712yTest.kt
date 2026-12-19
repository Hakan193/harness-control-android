package io.harnesscontrol.app.chat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class Strings1712yTest {
    private val res = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/res").exists() }.resolve("src/main/res")
    private fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(res, "$dir/strings_1712y.xml").readText()).map { it.groupValues[1] }.toSet()

    @Test fun everyTextExistsInBothLanguages() { assertTrue(names("values").isNotEmpty()); assertEquals(names("values"), names("values-de")) }
}
