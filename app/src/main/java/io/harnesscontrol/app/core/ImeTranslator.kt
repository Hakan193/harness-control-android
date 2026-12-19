package io.harnesscontrol.app.core

import org.connectbot.terminal.VTermKey

/** Ctrl/Alt that come from outside the keyboard (the extra key row). An armed one is used up by one key. */
interface ExtraModifiers {
    val ctrlArmed: Boolean
    val altArmed: Boolean
    val shiftArmed: Boolean
    val fnArmed: Boolean
    fun consume()
}

/** What the terminal has to do for one input-method call: send bytes, or press a key through the emulator (it knows the cursor-key mode). */
sealed interface TermOut {
    class Bytes(val data: ByteArray) : TermOut {
        override fun toString() = "Bytes(${data.joinToString(",") { (it.toInt() and 0xff).toString() }})"
    }

    class Key(val vterm: Int, val mask: Int = 0) : TermOut
}

/**
 * Turns everything an on-screen keyboard can say into terminal input. Keyboards differ: AOSP/Gboard send single key
 * events, Samsung's and many others send text through commitText / setComposingText and backspace through
 * deleteSurroundingText. Here all of that ends in the same bytes. Pure logic, no Android classes, so it is unit-tested.
 *
 * Composing text is sent at once and corrected by backspaces if the keyboard changes it, so nothing waits for a "commit".
 */
class ImeTranslator(private val extra: ExtraModifiers? = null) {
    private var composing = ""

    private fun bytes(s: String): List<TermOut> = if (s.isEmpty()) emptyList() else listOf(TermOut.Bytes(s.toByteArray(Charsets.UTF_8)))

    /** Enter arrives as "\n" from some keyboards; a terminal wants "\r". */
    private fun text(s: String) = s.replace("\r\n", "\r").replace('\n', '\r')

    private fun ctrlOf(ch: Char): Char? = when (ch) {
        in 'a'..'z' -> (ch.code and 0x1f).toChar()
        in 'A'..'Z' -> (ch.code and 0x1f).toChar()
        in '@'..'_' -> (ch.code and 0x1f).toChar()
        ' ' -> 0.toChar()
        '?' -> 0x7f.toChar()
        else -> null
    }

    /** F1..F10 for Fn + digit 1..9, 0 (xterm sequences; F10 quits htop). */
    private val fKeys = mapOf(
        '1' to "\u001bOP", '2' to "\u001bOQ", '3' to "\u001bOR", '4' to "\u001bOS", '5' to "\u001b[15~",
        '6' to "\u001b[17~", '7' to "\u001b[18~", '8' to "\u001b[19~", '9' to "\u001b[20~", '0' to "\u001b[21~",
    )

    /** Applies the armed Fn/Shift/Ctrl/Alt of the extra row to one typed character. */
    private fun withExtra(s: String): String {
        val e = extra ?: return s
        if (!e.ctrlArmed && !e.altArmed && !e.shiftArmed && !e.fnArmed) return s
        if (s.length != 1) return s.also { e.consume() }
        var out = s
        if (e.fnArmed) fKeys[s[0]]?.let { e.consume(); return it }
        if (e.shiftArmed) out = out.uppercase()
        if (e.ctrlArmed) out = ctrlOf(s[0])?.toString() ?: out
        if (e.altArmed) out = "\u001b$out"
        e.consume()
        return out
    }

    fun commitText(t: CharSequence?): List<TermOut> {
        val s = t?.toString().orEmpty()
        val old = composing
        composing = ""
        return if (old.isEmpty()) bytes(withExtra(text(s))) else replace(old, text(s))
    }

    fun setComposingText(t: CharSequence?): List<TermOut> {
        val new = text(t?.toString().orEmpty())
        val old = composing
        composing = new
        return replace(old, new)
    }

    /** The text is already on the server; only the bookkeeping ends. */
    fun finishComposingText(): List<TermOut> {
        composing = ""
        return emptyList()
    }

    /** Backspaces for what is no longer shared, then the new tail. Compared by code points so an emoji is deleted whole. */
    private fun replace(old: String, new: String): List<TermOut> {
        val a = old.codePoints().toArray()
        val b = new.codePoints().toArray()
        var common = 0
        while (common < a.size && common < b.size && a[common] == b[common]) common++
        val del = a.size - common
        val tail = String(b, common, b.size - common)
        return bytes(DEL.toString().repeat(del) + tail)
    }

    /** Keyboards that send deleteSurroundingText for the backspace key: every character to the left is one DEL (0x7f). */
    fun deleteSurroundingText(left: Int, right: Int): List<TermOut> {
        if (composing.isNotEmpty() && left > 0) composing = composing.dropLastCodePoints(left)
        val out = mutableListOf<TermOut>()
        if (left > 0) out += TermOut.Bytes(ByteArray(left.coerceAtMost(MAX_DELETE)) { DEL.code.toByte() })
        if (right > 0) repeat(right.coerceAtMost(MAX_DELETE)) { out += TermOut.Key(VTermKey.DEL) }
        return out
    }

    private fun String.dropLastCodePoints(n: Int): String {
        val cps = codePoints().toArray()
        return if (n >= cps.size) "" else String(cps, 0, cps.size - n)
    }

    /**
     * A key event with ACTION_DOWN. Null = not handled here (system keys such as volume, Back).
     * [unicode] is the character the key would type (0 for none), [meta] the Android meta state.
     */
    fun keyDown(keyCode: Int, unicode: Int, meta: Int): List<TermOut>? {
        val mask = (if (meta and META_CTRL != 0 || extra?.ctrlArmed == true) MOD_CTRL else 0) or (if (meta and META_ALT != 0 || extra?.altArmed == true) MOD_ALT else 0) or (if (extra?.shiftArmed == true) MOD_SHIFT else 0)
        val special: TermOut? = when (keyCode) {
            KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> return listOf(TermOut.Bytes(byteArrayOf(13)))
            KEYCODE_DEL -> return listOf(TermOut.Bytes(byteArrayOf(DEL.code.toByte())))
            KEYCODE_FORWARD_DEL -> TermOut.Key(VTermKey.DEL, mask)
            KEYCODE_TAB -> TermOut.Key(VTermKey.TAB, mask)
            KEYCODE_ESCAPE -> TermOut.Key(VTermKey.ESCAPE, mask)
            KEYCODE_DPAD_UP -> TermOut.Key(VTermKey.UP, mask)
            KEYCODE_DPAD_DOWN -> TermOut.Key(VTermKey.DOWN, mask)
            KEYCODE_DPAD_LEFT -> TermOut.Key(VTermKey.LEFT, mask)
            KEYCODE_DPAD_RIGHT -> TermOut.Key(VTermKey.RIGHT, mask)
            KEYCODE_MOVE_HOME -> TermOut.Key(VTermKey.HOME, mask)
            KEYCODE_MOVE_END -> TermOut.Key(VTermKey.END, mask)
            KEYCODE_PAGE_UP -> TermOut.Key(VTermKey.PAGEUP, mask)
            KEYCODE_PAGE_DOWN -> TermOut.Key(VTermKey.PAGEDOWN, mask)
            else -> null
        }
        if (special != null) {
            extra?.consume()
            return listOf(special)
        }
        if (unicode <= 0 || unicode == 0x7f) return null
        val ch = String(Character.toChars(unicode))
        // a physical Ctrl/Alt is in [meta]; the row's one is applied by withExtra
        var s = ch
        if (meta and META_CTRL != 0 && ch.length == 1) s = ctrlOf(ch[0])?.toString() ?: ch
        if (meta and META_ALT != 0) s = "\u001b$s"
        return bytes(withExtra(s))
    }

    companion object {
        const val DEL = 0x7f.toChar()
        private const val MAX_DELETE = 64

        // android.view.KeyEvent values, repeated here so this class needs no Android classes
        const val KEYCODE_ENTER = 66
        const val KEYCODE_NUMPAD_ENTER = 160
        const val KEYCODE_DEL = 67
        const val KEYCODE_FORWARD_DEL = 112
        const val KEYCODE_TAB = 61
        const val KEYCODE_ESCAPE = 111
        const val KEYCODE_DPAD_UP = 19
        const val KEYCODE_DPAD_DOWN = 20
        const val KEYCODE_DPAD_LEFT = 21
        const val KEYCODE_DPAD_RIGHT = 22
        const val KEYCODE_MOVE_HOME = 122
        const val KEYCODE_MOVE_END = 123
        const val KEYCODE_PAGE_UP = 92
        const val KEYCODE_PAGE_DOWN = 93
        const val META_ALT = 0x02
        const val META_CTRL = 0x1000
    }
}
