package io.harnesscontrol.app.core

import kotlin.math.roundToInt

/** the font size of the terminal in sp, as the library allows it (6 to 30) and as the user left it. */
object TerminalFont {
    const val MIN = 6f
    const val MAX = 30f
    const val DEFAULT = 13f

    fun clamp(sp: Float): Float = sp.coerceIn(MIN, MAX)

    /** The size after a two-finger pinch that scaled by [scale]: to half a sp, inside the limits. A pinch that only wobbles by a percent changes nothing. */
    fun afterPinch(current: Float, scale: Float): Float = clamp((current * scale * 2).roundToInt() / 2f)

    fun fromStore(s: String?): Float = s?.toFloatOrNull()?.takeIf { it.isFinite() }?.let(::clamp) ?: DEFAULT
}
