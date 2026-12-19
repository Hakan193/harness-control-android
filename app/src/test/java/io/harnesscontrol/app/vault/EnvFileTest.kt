package io.harnesscontrol.app.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvFileTest {
    @Test fun onlyPlainVariableNamesPass() {
        for (n in listOf("A", "STRIPE_KEY", "_x1", "a_b_C9")) assertTrue(n, EnvFile.validName(n))
        for (n in listOf("", "1A", "A-B", "A B", "A=B", "A;B", "A\nB", "A\$(x)", "ä", "A".repeat(129))) assertFalse(n, EnvFile.validName(n))
    }

    @Test fun aValueMayNotBreakTheLineOrBeEmpty() {
        assertTrue(EnvFile.validValue("abc def \"q\" \$x `y` \\ #z"))
        for (v in listOf("", "a\nb", "a\rb", "a\u0000b", "x".repeat(8193))) assertFalse(v.take(20), EnvFile.validValue(v))
    }

    @Test fun plainValuesStayPlainAndOddOnesAreQuoted() {
        assertEquals("K=abc123_-./:=+@%,", EnvFile.render("K", "abc123_-./:=+@%,"))
        assertEquals("K=\"a b\"", EnvFile.render("K", "a b"))
        assertEquals("K=\"a\\\"b\\\\c\\\$d\\`e\"", EnvFile.render("K", "a\"b\\c\$d`e"))
        assertEquals("K=\"#x\"", EnvFile.render("K", "#x"))
        assertEquals("K=\"'q'\"", EnvFile.render("K", "'q'"))
    }

    /** What dotenv readers and `source` do with a double-quoted value. */
    private fun unquote(line: String): String {
        val v = line.substringAfter('=')
        if (!v.startsWith("\"")) return v
        val sb = StringBuilder(); var i = 1
        while (i < v.length - 1) { if (v[i] == '\\') { sb.append(v[i + 1]); i += 2 } else { sb.append(v[i]); i++ } }
        return sb.toString()
    }

    @Test fun quotingSurvivesReadingBack() {
        for (v in listOf("plain", "a b", "q\"uote", "back\\slash", "\$HOME", "`id`", "#hash", "end\\", "'s'", "=eq", " lead", "trail ", "ü ö ß", "a\\\"b")) assertEquals(v, unquote(EnvFile.render("K", v)))
    }

    @Test fun mergeReplacesTheLineAndKeepsEverythingElse() {
        val old = "# keys\nA=1\nSTRIPE_KEY=old\nB=2\n"
        assertEquals("# keys\nA=1\nSTRIPE_KEY=new\nB=2\n", EnvFile.merge(old, "STRIPE_KEY", "new"))
    }

    @Test fun mergeAppendsAndAddsTheMissingLineBreak() {
        assertEquals("A=1\nB=2\n", EnvFile.merge("A=1\n", "B", "2"))
        assertEquals("A=1\nB=2\n", EnvFile.merge("A=1", "B", "2"))
        assertEquals("B=2\n", EnvFile.merge("", "B", "2"))
    }

    @Test fun mergeTouchesOnlyTheExactName() {
        val old = "STRIPE_KEY_2=a\nMY_STRIPE_KEY=b\n#STRIPE_KEY=c\n  # STRIPE_KEY=d\nSTRIPE_KEYS=e\n"
        assertEquals(old + "STRIPE_KEY=n\n", EnvFile.merge(old, "STRIPE_KEY", "n"))
    }

    @Test fun mergeKeepsAnExportPrefixAndReplacesEveryDoubleEntry() {
        assertEquals("export K=n\nX=1\nK=n\n", EnvFile.merge("export K=a\nX=1\nK=b\n", "K", "n"))
        assertEquals("K=n\n", EnvFile.merge("K = old\n", "K", "n"))
    }

    @Test fun mergeKeepsWindowsLineBreaksOfTheFile() {
        assertEquals("A=1\r\nK=n\r\n", EnvFile.merge("A=1\r\nK=o\r\n", "K", "n"))
        assertEquals("A=1\r\nK=n\r\n", EnvFile.merge("A=1\r\n", "K", "n"))
    }

    @Test fun aNewValueIsNeverInterpretedAsPartOfTheReplacement() {
        // $1, \1 and & mean something in regex replacement strings; here they are plain text
        assertEquals("K=\"\\\$1 \\\\1 &\"\n", EnvFile.merge("K=o\n", "K", "\$1 \\1 &"))
    }

    @Test fun onlyEnvFilesCanBeTheTarget() {
        val h = "/home/u"
        assertEquals("/home/u/.env", EnvPath.resolve("~/.env", h))
        assertEquals("/srv/app/.env", EnvPath.resolve("/srv/app/.env", h))
        assertEquals("/srv/app/.env.production", EnvPath.resolve("/srv/app/.env.production", h))
        assertEquals("/srv/app/prod.env", EnvPath.resolve("/srv/app/prod.env", h))
        for (p in listOf("~/.ssh/authorized_keys", "/etc/passwd", "~/.bashrc", "/srv/app/.environment", "/srv/app/env", "/srv/app/.env/", "/srv/app/.envrc")) assertNull(p, EnvPath.resolve(p, h))
    }

    @Test fun oddPathsAreRefused() {
        val h = "/home/u"
        for (p in listOf("", ".env", "~", "~/", "~x/.env", "/srv/../etc/.env", "/srv/./app/.env", "/srv//app/.env", "/srv/app/.env\u0000", "/srv/ap\np/.env", "/srv/app/.env\n", "/srv/a b/\$(x)/.env;", "relative/.env", "/" + "a/".repeat(600) + ".env")) {
            assertNull(p.replace("\n", "\\n").replace("\u0000", "\\0"), EnvPath.resolve(p, h))
        }
        // a space or shell syntax in a folder name is fine: no shell is involved
        assertEquals("/srv/a b/\$(x)/.env", EnvPath.resolve("/srv/a b/\$(x)/.env", h))
    }
}
