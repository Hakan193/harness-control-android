package io.harnesscontrol.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.core.ClockStrength
import io.harnesscontrol.app.core.TerminalFont
import io.harnesscontrol.app.core.ThemeChoice
import io.harnesscontrol.app.keys.TextStore

/** what the user chose for the look and for the preview in the app switcher. Kept in [store]; the screens read the state. */
class DisplaySettings(private val store: TextStore) {
    var theme by mutableStateOf(ThemeChoice.ofName(store.get("theme_choice")))
        private set

    /** Hide the picture of the app in the app switcher and from screenshots, all the time. Off from the factory: pictures of the app are wanted. */
    var hidePreview by mutableStateOf(store.get("hide_preview") == "1")
        private set

    /** the font size of the terminal in sp; the pinch of two fingers sets it, the settings page can too. */
    var terminalFont by mutableStateOf(TerminalFont.fromStore(store.get("terminal_font")))
        private set

    /** 0.9.5: how strong the clock shows behind messages (quiet from the factory, see [ClockStrength]). */
    var clockStrength by mutableStateOf(ClockStrength.ofKey(store.get("clock_strength")))
        private set

    fun chooseClockStrength(c: ClockStrength) { clockStrength = c; store.put("clock_strength", c.key) }

    fun chooseTerminalFont(sp: Float) { terminalFont = TerminalFont.clamp(sp); store.put("terminal_font", terminalFont.toString()) }

    fun chooseTheme(c: ThemeChoice) { theme = c; store.put("theme_choice", c.name) }
    fun chooseHidePreview(on: Boolean) { hidePreview = on; store.put("hide_preview", if (on) "1" else "0") }

    /** One listed setting of a backup ("hc.display_..."), through the same choices as the page. False if it is not one of ours (or has the wrong type). */
    fun restore(key: String, value: Any): Boolean {
        val v = value as? String ?: return false
        when (key) {
            "hc.display_theme_choice" -> chooseTheme(ThemeChoice.ofName(v))
            "hc.display_hide_preview" -> chooseHidePreview(v == "1")
            "hc.display_terminal_font" -> chooseTerminalFont(TerminalFont.fromStore(v))
            "hc.display_clock_strength" -> chooseClockStrength(ClockStrength.ofKey(v))
            else -> return false
        }
        return true
    }
}
