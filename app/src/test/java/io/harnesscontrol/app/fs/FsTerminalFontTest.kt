package io.harnesscontrol.app.fs

import io.harnesscontrol.app.core.TerminalFont
import io.harnesscontrol.app.keys.TextStore
import io.harnesscontrol.app.ui.DisplaySettings
import org.junit.Assert.assertEquals
import org.junit.Test

/** the font size of the terminal. */
class FsTerminalFontTest {
    // --- 19
    @Test fun theFontIsKeptBetweenSixAndThirty() {
        assertEquals(6f, TerminalFont.clamp(5.9f), 0f); assertEquals(6f, TerminalFont.clamp(6f), 0f)
        assertEquals(30f, TerminalFont.clamp(30.1f), 0f); assertEquals(30f, TerminalFont.clamp(30f), 0f)
        assertEquals(13f, TerminalFont.clamp(13f), 0f)
    }

    @Test fun aPinchScalesTheFontAndStaysInsideTheLimits() {
        assertEquals(19.5f, TerminalFont.afterPinch(13f, 1.5f), 0f)
        assertEquals(6f, TerminalFont.afterPinch(13f, 0.1f), 0f)
        assertEquals(30f, TerminalFont.afterPinch(13f, 5f), 0f)
        assertEquals(13f, TerminalFont.afterPinch(13f, 1f), 0f)
        assertEquals("a tiny move is no change", 13f, TerminalFont.afterPinch(13f, 1.01f), 0f)
    }

    @Test fun aStoredFontComesBackAndTheStandardIsThirteen() {
        assertEquals(13f, TerminalFont.DEFAULT, 0f)
        assertEquals(18f, TerminalFont.fromStore("18"), 0f); assertEquals(30f, TerminalFont.fromStore("99"), 0f); assertEquals(6f, TerminalFont.fromStore("1"), 0f)
        for (bad in listOf(null, "", "big", "NaN")) assertEquals(13f, TerminalFont.fromStore(bad), 0f)
    }

    private class MapStore(val m: MutableMap<String, String> = mutableMapOf()) : TextStore {
        override fun get(name: String) = m[name]
        override fun put(name: String, value: String) { m[name] = value }
        override fun remove(name: String) { m.remove(name) }
    }

    @Test fun theSizeTheUserLeftIsThereAtTheNextOpeningAndIsClamped() {
        val s = MapStore()
        assertEquals(13f, DisplaySettings(s).terminalFont, 0f)
        DisplaySettings(s).chooseTerminalFont(19.5f)
        assertEquals(19.5f, DisplaySettings(s).terminalFont, 0f)
        DisplaySettings(s).chooseTerminalFont(99f)
        assertEquals(30f, DisplaySettings(s).terminalFont, 0f)
    }
}
