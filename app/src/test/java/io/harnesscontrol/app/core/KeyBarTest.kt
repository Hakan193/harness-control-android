package io.harnesscontrol.app.core

import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The extra key row (22 keys in two rows of 11, see KeyBar.kt). One test per key for the bytes it sends. */
class KeyBarTest {
    private fun bytes(outs: List<TermOut>): String = outs.joinToString("") {
        when (it) {
            is TermOut.Bytes -> String(it.data, Charsets.ISO_8859_1).map { c -> if (c.code in 32..126) c.toString() else "\\x%02x".format(c.code) }.joinToString("")
            is TermOut.Key -> "<key${it.vterm}/${it.mask}>"
        }
    }

    private fun send(k: BarKey, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false, fn: Boolean = false) =
        bytes(BarSend.send(k, ModSnapshot(ctrl, alt, shift, fn)))

    // ---- layout
    @Test fun layoutIsTwoRowsOfEleven() {
        assertEquals(
            listOf(
                listOf("ESC", "SLASH", "DASH", "BACKSLASH", "PIPE", "TILDE", "STAR", "HOME", "UP", "END", "PGUP"),
                listOf("TAB", "CTRL", "ALT", "SHIFT", "FN", "ENTER", "DEL", "LEFT", "DOWN", "RIGHT", "PGDN"),
            ),
            BarKey.ROWS.map { r -> r.map { it.name } },
        )
    }

    @Test fun allKeysAreOnTheBarOnceEach() {
        val shown = BarKey.ROWS.flatten()
        assertEquals(22, shown.size); assertEquals(BarKey.entries.toSet(), shown.toSet()); assertEquals(22, BarKey.entries.size)
    }

    private fun col(k: BarKey) = BarKey.ROWS.first { k in it }.indexOf(k) + 1

    @Test fun theArrowsFormAnUpsideDownT() {
        assertEquals(col(BarKey.DOWN), col(BarKey.UP)); assertEquals(col(BarKey.DOWN) - 1, col(BarKey.LEFT)); assertEquals(col(BarKey.DOWN) + 1, col(BarKey.RIGHT))
        assertEquals(BarKey.ROWS[0].indexOf(BarKey.UP), BarKey.ROWS[1].indexOf(BarKey.DOWN)); assertTrue(BarKey.ROWS[0].indexOf(BarKey.UP) < BarKey.ROWS[1].indexOf(BarKey.LEFT) + 2)
        assertEquals(col(BarKey.HOME), col(BarKey.LEFT)); assertEquals(col(BarKey.END), col(BarKey.RIGHT)); assertEquals(col(BarKey.PGUP), col(BarKey.PGDN))
        assertTrue(BarKey.ROWS.indexOfFirst { BarKey.UP in it } < BarKey.ROWS.indexOfFirst { BarKey.DOWN in it })
    }

    @Test fun bothRowsHaveTheSameLength() = assertEquals(BarKey.ROWS[0].size, BarKey.ROWS[1].size)

    @Test fun forwardDeleteSendsTheDeleteKeySequence() = assertEquals("\\x1b[3~", send(BarKey.DEL))

    @Test fun forwardDeleteWithCtrlCarriesTheModifier() = assertEquals("\\x1b[3;5~", BarSend.send(BarKey.DEL, ModSnapshot(true, false, false, false)).let { o -> (o.single() as TermOut.Bytes).data.toString(Charsets.ISO_8859_1).map { c -> if (c.code < 32) "\\x%02x".format(c.code) else c.toString() }.joinToString("") })

    // ---- one test per key: what arrives at the server
    @Test fun esc() = assertEquals("\\x1b", send(BarKey.ESC))
    @Test fun slash() = assertEquals("/", send(BarKey.SLASH))
    @Test fun dash() = assertEquals("-", send(BarKey.DASH))
    @Test fun home() = assertEquals("\\x1b[H", send(BarKey.HOME))
    @Test fun end() = assertEquals("\\x1b[F", send(BarKey.END))
    @Test fun pageUp() = assertEquals("\\x1b[5~", send(BarKey.PGUP))
    @Test fun pageDown() = assertEquals("\\x1b[6~", send(BarKey.PGDN))
    @Test fun tab() = assertEquals("\\x09", send(BarKey.TAB))
    @Test fun shiftTabIsBackTab() = assertEquals("\\x1b[Z", send(BarKey.TAB, shift = true)) // Claude Code mode switch
    @Test fun enter() = assertEquals("\\x0d", send(BarKey.ENTER))
    @Test fun backslash() = assertEquals("\\", send(BarKey.BACKSLASH))
    @Test fun pipe() = assertEquals("|", send(BarKey.PIPE))
    @Test fun tilde() = assertEquals("~", send(BarKey.TILDE))
    @Test fun star() = assertEquals("*", send(BarKey.STAR))
    @Test fun arrowsGoThroughTheEmulatorWhichKnowsTheCursorKeyMode() {
        assertEquals("<key${VTermKey.UP}/0>", send(BarKey.UP))
        assertEquals("<key${VTermKey.DOWN}/0>", send(BarKey.DOWN))
        assertEquals("<key${VTermKey.LEFT}/0>", send(BarKey.LEFT))
        assertEquals("<key${VTermKey.RIGHT}/0>", send(BarKey.RIGHT))
    }

    // ---- modifiers on keys
    @Test fun ctrlOnCharacters() {
        assertEquals("\\x1f", send(BarKey.SLASH, ctrl = true))
        assertEquals("\\x1c", send(BarKey.BACKSLASH, ctrl = true))
    }

    @Test fun altPrefixesEscape() = assertEquals("\\x1b/", send(BarKey.SLASH, alt = true))

    @Test fun modifiedNavigationUsesTheXtermParameter() {
        assertEquals("\\x1b[1;2H", send(BarKey.HOME, shift = true))
        assertEquals("\\x1b[1;3F", send(BarKey.END, alt = true))
        assertEquals("\\x1b[5;5~", send(BarKey.PGUP, ctrl = true))
        assertEquals("\\x1b[6;6~", send(BarKey.PGDN, ctrl = true, shift = true))
    }

    @Test fun modifiedArrowsCarryTheMaskForTheEmulator() {
        assertEquals("<key${VTermKey.LEFT}/${MOD_CTRL}>", send(BarKey.LEFT, ctrl = true))
        assertEquals("<key${VTermKey.UP}/${MOD_SHIFT or MOD_ALT}>", send(BarKey.UP, shift = true, alt = true))
    }

    @Test fun modifierKeysSendNothingThemselves() {
        for (k in listOf(BarKey.CTRL, BarKey.ALT, BarKey.SHIFT, BarKey.FN)) assertEquals("", send(k))
    }

    // ---- modifier state: tap = next key only, long press = held
    @Test fun tapArmsAndTapAgainDisarms() {
        val m = BarMods()
        m.tap(BarKey.CTRL); assertEquals(ModState.ARMED, m.ctrl)
        m.tap(BarKey.CTRL); assertEquals(ModState.OFF, m.ctrl)
    }

    @Test fun longPressHoldsUntilTapped() {
        val m = BarMods()
        m.hold(BarKey.SHIFT); assertEquals(ModState.LOCKED, m.shift)
        m.clearTransients(); m.clearTransients()
        assertEquals(ModState.LOCKED, m.shift) // survives any number of keys
        m.tap(BarKey.SHIFT); assertEquals(ModState.OFF, m.shift)
    }

    @Test fun anArmedModifierIsUsedUpByOneKeyAHeldOneIsNot() {
        val m = BarMods()
        m.tap(BarKey.CTRL); m.hold(BarKey.ALT); m.tap(BarKey.SHIFT); m.tap(BarKey.FN)
        assertEquals(ModSnapshot(true, true, true, true), m.snapshot())
        m.clearTransients()
        assertEquals(ModSnapshot(false, true, false, false), m.snapshot())
    }

    @Test fun allFourModifiersAreIndependent() {
        val m = BarMods()
        for (k in listOf(BarKey.CTRL, BarKey.ALT, BarKey.SHIFT, BarKey.FN)) assertTrue(k.isModifier)
        m.tap(BarKey.FN)
        assertEquals(ModSnapshot(false, false, false, true), m.snapshot())
    }

    @Test fun nonModifierKeysDoNotTouchTheState() {
        val m = BarMods()
        BarKey.entries.filter { !it.isModifier }.forEach { m.tap(it); m.hold(it) }
        assertEquals(ModSnapshot(false, false, false, false), m.snapshot())
    }

    @Test fun changeCallbackFiresOnlyWhenSomethingChanged() {
        var n = 0
        val m = BarMods { n++ }
        m.clearTransients(); assertEquals(0, n)
        m.tap(BarKey.ALT); assertEquals(1, n)
        m.clearTransients(); assertEquals(2, n)
        assertFalse(m.snapshot().alt)
    }
}
