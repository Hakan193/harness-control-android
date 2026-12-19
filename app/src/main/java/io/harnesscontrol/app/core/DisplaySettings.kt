package io.harnesscontrol.app.core

/** which look the user wants. */
enum class ThemeChoice {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun ofName(n: String?): ThemeChoice = entries.firstOrNull { it.name == n } ?: SYSTEM
    }
}

fun isDark(choice: ThemeChoice, systemDark: Boolean): Boolean = when (choice) { ThemeChoice.SYSTEM -> systemDark; ThemeChoice.LIGHT -> false; ThemeChoice.DARK -> true }

/** no screenshots and no preview in the app switcher while the vault is open, the cover is shown, or the user wants it always; never in the picture mode of a debug build. */
fun secureWanted(vaultOpen: Boolean, coverShown: Boolean, userSwitch: Boolean, demoPictures: Boolean): Boolean = (vaultOpen || coverShown || userSwitch) && !demoPictures
