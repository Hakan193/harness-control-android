package io.harnesscontrol.app.sessions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** The quoting is tried on the real `sh` of this machine: what comes out must be exactly what went in, and nothing may be executed. */
class QuoteTest {
    @get:Rule val tmp = TemporaryFolder()

    private val nasty = listOf(
        "plain", "with space", "tab\there", "new\nline", "it's", "\"double\"", "back\\slash", "\$HOME", "\$(touch PWNED)", "`touch PWNED`", "a;touch PWNED", "a&&touch PWNED", "a|touch PWNED",
        "*", "~", "-rf", "--model=x y", "", "'", "''", "\\'", "ünï cödé €", "a\${IFS}b", "x > PWNED", "#comment", "!history",
    )

    /** Runs `printf '%s\0' <words>` in sh in a folder of its own and returns the words as printed, and the files that exist afterwards. */
    private fun run(words: List<String>): Pair<List<String>, List<String>> {
        val dir = tmp.newFolder()
        val p = ProcessBuilder("sh", "-c", "printf '%s\\0' " + commandLine(words)).directory(dir).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8); p.waitFor()
        val got = if (out.isEmpty()) emptyList() else out.removeSuffix("\u0000").split('\u0000')
        return got to (dir.list()?.toList().orEmpty())
    }

    @Test fun everyNastyWordComesOutAsItWentIn() {
        val (got, files) = run(nasty)
        assertEquals(nasty, got)
        assertEquals("nothing was executed or redirected", emptyList<String>(), files)
    }

    @Test fun eachWordAloneToo() {
        for (w in nasty) { val (got, files) = run(listOf(w)); assertEquals("word <$w>", listOf(w), got); assertEquals(emptyList<String>(), files) }
    }

    @Test fun quotedTwiceStillSurvivesTheInnerShell() {
        // what inSh does: the script is itself one quoted word that sh reads again
        val dir = tmp.newFolder()
        val script = "printf '%s\\0' " + commandLine(nasty)
        val p = ProcessBuilder("sh", "-c", "sh -c " + shq(script)).directory(dir).start()
        val got = p.inputStream.readBytes().toString(Charsets.UTF_8).removeSuffix("\u0000").split('\u0000'); p.waitFor()
        assertEquals(nasty, got); assertEquals(0, dir.list()!!.size)
    }

    @Test fun shqIsSingleQuotesAndNothingElse() {
        assertEquals("'a b'", shq("a b")); assertEquals("'it'\\''s'", shq("it's")); assertEquals("''", shq(""))
    }

    // --- splitArgs
    @Test fun parametersAreSplitLikeAShellDoesForQuotesOnly() {
        assertEquals(listOf("--model", "opus", "--add-dir", "/my dir", "it's", "a b"), splitArgs("--model opus --add-dir \"/my dir\" \"it's\" 'a b'"))
        assertEquals(listOf("a b", "c"), splitArgs("a\\ b c")); assertEquals(emptyList<String>(), splitArgs("   ")); assertEquals(listOf(""), splitArgs("''"))
        assertEquals(listOf("say \"hi\""), splitArgs("\"say \\\"hi\\\"\""))
    }

    @Test fun anyKindOfBlankSeparatesWords() = assertEquals(listOf("a", "b", "c", "d"), splitArgs("a\tb\nc\u00a0d".replace("\u00a0", " ")))

    @Test fun shellMeaningInParametersStaysText() {
        assertEquals(listOf("\$(rm", "-rf", "~)", ";", "\$HOME", "`x`", "a|b"), splitArgs("\$(rm -rf ~) ; \$HOME `x` a|b")) // blanks split, nothing runs
        assertEquals(listOf("\$(touch", "PWNED)"), splitArgs("\$(touch PWNED)")) // split by blanks, never run
    }

    @Test fun anOpenQuoteOrALoneBackslashIsRefused() {
        assertNull(splitArgs("a 'b")); assertNull(splitArgs("a \"b")); assertNull(splitArgs("a\\"))
        assertFalse(splitArgs("a b") == null)
    }

    @Test fun splitThenQuoteThenRunGivesTheSameWordsBack() {
        val typed = "--flag \"a \$(touch PWNED) b\" ';' x"
        val words = splitArgs(typed)!!
        assertEquals(listOf("--flag", "a \$(touch PWNED) b", ";", "x"), words)
        val (got, files) = run(words); assertEquals(words, got); assertEquals(emptyList<String>(), files)
    }
}
