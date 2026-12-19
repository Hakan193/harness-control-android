package io.harnesscontrol.app.core

import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImeTranslatorTest {
    /** Everything the translator asks for, as one string: bytes as text, keys as <name>. DEL shows as ␡, CR as ⏎. */
    private fun show(outs: List<TermOut>?): String = outs!!.joinToString("") {
        when (it) {
            is TermOut.Bytes -> String(it.data, Charsets.UTF_8).replace("\u007f", "␡").replace("\r", "⏎").replace("\u001b", "<ESC>").replace(Regex("[\u0000-\u001f]")) { c -> "^" + (c.value[0].code + 64).toChar() }
            is TermOut.Key -> "<key${it.vterm}/${it.mask}>"
        }
    }

    @Test fun commitTextGoesOutAsUtf8WithUmlautsAndEmoji() {
        val t = ImeTranslator()
        assertEquals("grüße äöü ß", show(t.commitText("grüße äöü ß")))
        val b = t.commitText("a😀")!!.single() as TermOut.Bytes
        assertEquals(listOf(0x61, 0xF0, 0x9F, 0x98, 0x80), b.data.map { it.toInt() and 0xff })
    }

    @Test fun newlineFromTheKeyboardBecomesCarriageReturn() {
        val t = ImeTranslator()
        assertEquals("ls⏎", show(t.commitText("ls\n")))
        assertEquals("⏎", show(t.commitText("\r\n")))
    }

    @Test fun composingTextIsSentAtOnceAndOnlyTheDifferenceFollows() {
        val t = ImeTranslator()
        assertEquals("h", show(t.setComposingText("h")))
        assertEquals("el", show(t.setComposingText("hel")))
        assertEquals("lo", show(t.setComposingText("hello")))
        assertEquals("", show(t.finishComposingText())) // nothing is sent twice
        assertEquals(" ", show(t.commitText(" ")))
    }

    @Test fun commitAfterComposingReplacesInsteadOfDuplicating() {
        val t = ImeTranslator()
        t.setComposingText("hello")
        assertEquals("", show(t.commitText("hello"))) // same text: nothing more to send
    }

    @Test fun anAutocorrectedWordIsFixedWithBackspaces() {
        val t = ImeTranslator()
        t.setComposingText("teh")
        // the keyboard replaces "teh" by "the": common prefix "t", then two backspaces and "he"
        assertEquals("␡␡he", show(t.commitText("the")))
    }

    @Test fun commitWithoutComposingJustSends() {
        assertEquals("x", show(ImeTranslator().commitText("x")))
    }

    @Test fun backspaceViaDeleteSurroundingTextIsDel() {
        val t = ImeTranslator()
        assertEquals("␡", show(t.deleteSurroundingText(1, 0)))
        assertEquals("␡␡␡", show(t.deleteSurroundingText(3, 0)))
        assertEquals("<key10/0>", show(t.deleteSurroundingText(0, 1))) // forward delete
        assertEquals("", show(t.deleteSurroundingText(0, 0)))
    }

    @Test fun deletingInsideAComposingWordShortensIt() {
        val t = ImeTranslator()
        t.setComposingText("abc")
        t.deleteSurroundingText(1, 0) // the keyboard removed "c" itself; the server got one DEL
        assertEquals("d", show(t.setComposingText("abd"))) // so only "d" is new
    }

    @Test fun backspaceKeyEventIsDelNotBackspaceCode() {
        val t = ImeTranslator()
        assertEquals("␡", show(t.keyDown(ImeTranslator.KEYCODE_DEL, 0, 0)))
    }

    @Test fun enterKeyEventIsCarriageReturn() {
        val t = ImeTranslator()
        assertEquals("⏎", show(t.keyDown(ImeTranslator.KEYCODE_ENTER, '\n'.code, 0)))
        assertEquals("⏎", show(t.keyDown(ImeTranslator.KEYCODE_NUMPAD_ENTER, 0, 0)))
    }

    @Test fun letterKeyEventAndPhysicalCtrl() {
        val t = ImeTranslator()
        assertEquals("c", show(t.keyDown(31, 'c'.code, 0)))
        assertEquals("^C", show(t.keyDown(31, 'c'.code, ImeTranslator.META_CTRL)))
        assertEquals("<ESC>x", show(t.keyDown(52, 'x'.code, ImeTranslator.META_ALT)))
    }

    @Test fun navigationKeysGoThroughTheEmulator() {
        val t = ImeTranslator()
        assertEquals("<key${VTermKey.UP}/0>", show(t.keyDown(ImeTranslator.KEYCODE_DPAD_UP, 0, 0)))
        assertEquals("<key${VTermKey.TAB}/0>", show(t.keyDown(ImeTranslator.KEYCODE_TAB, 0, 0)))
        assertEquals("<key${VTermKey.ESCAPE}/0>", show(t.keyDown(ImeTranslator.KEYCODE_ESCAPE, 0, 0)))
        assertEquals("<key${VTermKey.LEFT}/${MOD_CTRL}>", show(t.keyDown(ImeTranslator.KEYCODE_DPAD_LEFT, 0, ImeTranslator.META_CTRL)))
    }

    @Test fun systemKeysAreNotHandled() {
        assertNull(ImeTranslator().keyDown(25 /* volume down */, 0, 0))
    }

    private class Armed(var ctrl: Boolean = false, var alt: Boolean = false, var shift: Boolean = false, var fn: Boolean = false) : ExtraModifiers {
        var used = 0
        override val ctrlArmed get() = ctrl
        override val altArmed get() = alt
        override val shiftArmed get() = shift
        override val fnArmed get() = fn
        override fun consume() { used++; ctrl = false; alt = false; shift = false; fn = false }
    }

    @Test fun ctrlFromTheExtraRowAppliesToTheNextTypedCharacterOnly() {
        val m = Armed(ctrl = true)
        val t = ImeTranslator(m)
        assertEquals("^C", show(t.commitText("c")))
        assertEquals("c", show(t.commitText("c")))
        assertEquals(1, m.used)
    }

    @Test fun altFromTheExtraRowSendsEscapePrefix() {
        val m = Armed(alt = true)
        assertEquals("<ESC>b", show(ImeTranslator(m).commitText("b")))
    }

    @Test fun fnPlusDigitIsAFunctionKeyF1ToF10() {
        val expected = listOf("<ESC>OP", "<ESC>OQ", "<ESC>OR", "<ESC>OS", "<ESC>[15~", "<ESC>[17~", "<ESC>[18~", "<ESC>[19~", "<ESC>[20~", "<ESC>[21~") // F10 = htop quit
        val digits = "1234567890"
        for ((i, d) in digits.withIndex()) {
            val m = Armed(fn = true)
            assertEquals("F${i + 1}", expected[i], show(ImeTranslator(m).commitText(d.toString())))
            assertEquals(1, m.used)
        }
    }

    @Test fun fnWithALetterJustTypesTheLetterAndIsUsedUp() {
        val m = Armed(fn = true)
        assertEquals("x", show(ImeTranslator(m).commitText("x")))
        assertEquals(1, m.used)
    }

    @Test fun shiftFromTheRowMakesTheNextLetterCapital() {
        val m = Armed(shift = true)
        assertEquals("Q", show(ImeTranslator(m).commitText("q")))
    }
}
