package io.harnesscontrol.app.core

import org.connectbot.terminal.ModifierManager
import org.connectbot.terminal.VTermKey

/**
 * The keys of the extra row above the phone keyboard: all 22 in two rows of 11, in the order of [ROWS]. The arrows form an upside-down T: UP above DOWN,
 * LEFT under HOME, RIGHT under END, PGUP above PGDN (the same column numbers).
 */
enum class BarKey {
    ESC, SLASH, DASH, HOME, UP, END, PGUP,
    TAB, CTRL, ALT, LEFT, DOWN, RIGHT, PGDN,
    SHIFT, FN, BACKSLASH, PIPE, TILDE, STAR, ENTER, DEL,
    ;

    val isModifier get() = this == CTRL || this == ALT || this == SHIFT || this == FN

    companion object {
        val ROWS: List<List<BarKey>> = listOf(
            listOf(ESC, SLASH, DASH, BACKSLASH, PIPE, TILDE, STAR, HOME, UP, END, PGUP),
            listOf(TAB, CTRL, ALT, SHIFT, FN, ENTER, DEL, LEFT, DOWN, RIGHT, PGDN),
        )
    }
}

/** Modifier bits of the terminal's key dispatch (libvterm: shift 1, alt 2, ctrl 4; the library's own constants are not public). */
const val MOD_SHIFT = 1
const val MOD_ALT = 2
const val MOD_CTRL = 4

/** OFF -> ARMED (next key only) by a tap; LOCKED (until tapped) by a long press. */
enum class ModState { OFF, ARMED, LOCKED }

data class ModSnapshot(val ctrl: Boolean, val alt: Boolean, val shift: Boolean, val fn: Boolean) {
    val mask get() = (if (ctrl) MOD_CTRL else 0) or (if (alt) MOD_ALT else 0) or (if (shift) MOD_SHIFT else 0)
}

/** What a key of the row sends. Pure: bytes for everything with one fixed sequence, the emulator for arrows (it knows the cursor-key mode). */
object BarSend {
    private fun esc(s: String) = listOf<TermOut>(TermOut.Bytes(("\u001b" + s).toByteArray(Charsets.ISO_8859_1)))
    private fun raw(s: String) = listOf<TermOut>(TermOut.Bytes(s.toByteArray(Charsets.ISO_8859_1)))

    /** xterm modifier parameter: 1 + shift 1 + alt 2 + ctrl 4. */
    private fun param(m: ModSnapshot) = 1 + m.mask.let { (if (it and MOD_SHIFT != 0) 1 else 0) + (if (it and MOD_ALT != 0) 2 else 0) + (if (it and MOD_CTRL != 0) 4 else 0) }

    private fun nav(m: ModSnapshot, plain: String, number: Int, letter: Char?): List<TermOut> =
        if (m.mask == 0) esc(plain)
        else if (letter != null) esc("[1;${param(m)}$letter") else esc("[$number;${param(m)}~")

    private fun char(c: Char, m: ModSnapshot): List<TermOut> {
        var s = c.toString()
        if (m.ctrl) s = when (c) { '/', '-' -> "\u001f"; '\\' -> "\u001c"; else -> s }
        if (m.alt) s = "\u001b$s"
        return raw(s)
    }

    fun send(key: BarKey, m: ModSnapshot): List<TermOut> = when (key) {
        BarKey.CTRL, BarKey.ALT, BarKey.SHIFT, BarKey.FN -> emptyList()
        BarKey.ESC -> esc("")
        BarKey.ENTER -> raw("\r")
        BarKey.TAB -> if (m.shift) esc("[Z") else raw("\t") // Shift+Tab: backtab, e.g. Claude Code's mode switch
        BarKey.SLASH -> char('/', m)
        BarKey.DASH -> char('-', m)
        BarKey.BACKSLASH -> char('\\', m)
        BarKey.PIPE -> char('|', m)
        BarKey.TILDE -> char('~', m)
        BarKey.STAR -> char('*', m)
        BarKey.HOME -> nav(m, "[H", 1, 'H')
        BarKey.END -> nav(m, "[F", 4, 'F')
        BarKey.DEL -> nav(m, "[3~", 3, null) // forward delete
        BarKey.PGUP -> nav(m, "[5~", 5, null)
        BarKey.PGDN -> nav(m, "[6~", 6, null)
        BarKey.UP -> listOf(TermOut.Key(VTermKey.UP, m.mask))
        BarKey.DOWN -> listOf(TermOut.Key(VTermKey.DOWN, m.mask))
        BarKey.LEFT -> listOf(TermOut.Key(VTermKey.LEFT, m.mask))
        BarKey.RIGHT -> listOf(TermOut.Key(VTermKey.RIGHT, m.mask))
    }
}

/**
 * Ctrl, Alt, Shift and Fn of the extra row. The phone keyboard's characters pass through [ImeTranslator], which asks this object.
 * A tap arms a modifier for the next key, a long press holds it until it is tapped again (like Termux).
 */
class BarMods(private val changed: () -> Unit = {}) : ModifierManager, ExtraModifiers {
    @Volatile var ctrl = ModState.OFF
        private set

    @Volatile var alt = ModState.OFF
        private set

    @Volatile var shift = ModState.OFF
        private set

    @Volatile var fn = ModState.OFF
        private set

    private fun get(k: BarKey) = when (k) { BarKey.CTRL -> ctrl; BarKey.ALT -> alt; BarKey.SHIFT -> shift; BarKey.FN -> fn; else -> null }
    private fun set(k: BarKey, s: ModState) {
        when (k) { BarKey.CTRL -> ctrl = s; BarKey.ALT -> alt = s; BarKey.SHIFT -> shift = s; BarKey.FN -> fn = s; else -> return }
        changed()
    }

    fun tap(key: BarKey) {
        val s = get(key) ?: return
        set(key, if (s == ModState.OFF) ModState.ARMED else ModState.OFF)
    }

    fun hold(key: BarKey) {
        if (get(key) != null) set(key, ModState.LOCKED)
    }

    fun snapshot() = ModSnapshot(ctrl != ModState.OFF, alt != ModState.OFF, shift != ModState.OFF, fn != ModState.OFF)

    override val ctrlArmed get() = ctrl != ModState.OFF
    override val altArmed get() = alt != ModState.OFF
    override val shiftArmed get() = shift != ModState.OFF
    override val fnArmed get() = fn != ModState.OFF
    override fun consume() = clearTransients()

    override fun isCtrlActive() = ctrlArmed
    override fun isAltActive() = altArmed
    override fun isShiftActive() = shiftArmed

    /** After a key: armed modifiers are used up, held ones stay. */
    override fun clearTransients() {
        var any = false
        if (ctrl == ModState.ARMED) { ctrl = ModState.OFF; any = true }
        if (alt == ModState.ARMED) { alt = ModState.OFF; any = true }
        if (shift == ModState.ARMED) { shift = ModState.OFF; any = true }
        if (fn == ModState.ARMED) { fn = ModState.OFF; any = true }
        if (any) changed()
    }
}
