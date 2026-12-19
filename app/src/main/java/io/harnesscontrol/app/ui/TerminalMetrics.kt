package io.harnesscontrol.app.ui

import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.core.PtySize
import io.harnesscontrol.app.core.TerminalFont
import kotlin.math.ceil

/** The standard font of the terminal; the screen and the size calculation must use the same value (the user's own is [DisplaySettings.terminalFont]). */
const val TERMINAL_FONT_SP = TerminalFont.DEFAULT

/** Height of everything on the terminal screen that is not the terminal: the header row and the two rows of extra keys. */
const val TERMINAL_CHROME_DP = 48 + 2 * 50

/** The window area the terminal screen can use: the app window minus status bar, navigation bar and cutout (the on-screen keyboard is not subtracted). */
class Viewport(val widthPx: Int, val heightPx: Int, val density: Density)

/**
 * How many columns and rows the terminal will have on this screen. Used before connecting, so the server
 * is told the real size from the first byte and its welcome text is not laid out for 80x24 and then cut off.
 * Cell size is measured like the terminal library does: width of "M", height of ascent plus descent, rounded up.
 */
fun terminalSizeFor(v: Viewport, fontSp: Float = TERMINAL_FONT_SP): PtySize {
    val paint = TextPaint().apply {
        typeface = Typeface.MONOSPACE
        textSize = with(v.density) { fontSp.sp.toPx() }
    }
    val cellW = paint.measureText("M")
    val cellH = ceil(paint.fontMetrics.descent - paint.fontMetrics.ascent).takeIf { it > 0f } ?: 20f
    val chrome = with(v.density) { TERMINAL_CHROME_DP.dp.toPx() }.toInt()
    return PtySize.fit(v.widthPx, v.heightPx - chrome, cellW, cellH)
}
