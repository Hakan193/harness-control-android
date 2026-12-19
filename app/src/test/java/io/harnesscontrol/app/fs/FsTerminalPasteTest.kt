package io.harnesscontrol.app.fs

import io.harnesscontrol.app.core.TerminalPaste
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** paste into the terminal. */
class FsTerminalPasteTest {
    // --- 20
    @Test fun nothingOrOnlySpacesIsNotPasted() {
        for (none in listOf<CharSequence?>(null, "", "   ", "\n\n", " \t\r\n")) assertNull(none?.toString(), TerminalPaste.prepare(none))
    }

    @Test fun aTextIsPastedAsItIsExceptForWindowsLineEndsAndNullBytes() {
        assertEquals("ls -la", TerminalPaste.prepare("ls -la"))
        assertEquals("a\nb\n", TerminalPaste.prepare("a\r\nb\r\n"))
        assertEquals("ab", TerminalPaste.prepare("a\u0000b"))
    }

    @Test fun aHugeTextIsCutAtTheLimit() {
        assertEquals(TerminalPaste.MAX, TerminalPaste.prepare("x".repeat(TerminalPaste.MAX + 500))!!.length)
        assertEquals(TerminalPaste.MAX, TerminalPaste.prepare("x".repeat(TerminalPaste.MAX))!!.length)
        assertTrue(TerminalPaste.MAX >= 10_000)
    }
}
