package io.harnesscontrol.app.core

import io.harnesscontrol.app.keys.TextStore
import io.harnesscontrol.app.ui.DisplaySettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** (dark, light, system) and 21 (hide the preview). */
class DisplaySettingsTest {
    @Test fun systemFollowsThePhone() { assertTrue(isDark(ThemeChoice.SYSTEM, true)); assertFalse(isDark(ThemeChoice.SYSTEM, false)) }

    @Test fun lightAndDarkIgnoreThePhone() {
        for (sys in listOf(true, false)) { assertFalse(isDark(ThemeChoice.LIGHT, sys)); assertTrue(isDark(ThemeChoice.DARK, sys)) }
    }

    @Test fun aStoredNameComesBackAndAnythingElseIsSystem() {
        for (c in ThemeChoice.entries) assertEquals(c, ThemeChoice.ofName(c.name))
        for (bad in listOf(null, "", "dark", "NIGHT")) assertEquals(ThemeChoice.SYSTEM, ThemeChoice.ofName(bad))
    }

    // --- point 21
    @Test fun theVaultOrTheCoverOrTheSwitchHidesThePreview() {
        assertTrue(secureWanted(vaultOpen = true, coverShown = false, userSwitch = false, demoPictures = false))
        assertTrue(secureWanted(vaultOpen = false, coverShown = true, userSwitch = false, demoPictures = false))
        assertTrue(secureWanted(vaultOpen = false, coverShown = false, userSwitch = true, demoPictures = false))
    }

    @Test fun byDefaultNothingIsHidden() = assertFalse(secureWanted(vaultOpen = false, coverShown = false, userSwitch = false, demoPictures = false))

    @Test fun theDemoPictureModeOfADebugBuildStillWinsOverEverything() = assertFalse(secureWanted(vaultOpen = true, coverShown = true, userSwitch = true, demoPictures = true))

    private class MapStore(val m: MutableMap<String, String> = mutableMapOf()) : TextStore {
        override fun get(name: String) = m[name]
        override fun put(name: String, value: String) { m[name] = value }
        override fun remove(name: String) { m.remove(name) }
    }

    @Test fun theChoiceOfTheLookIsKeptAndTheStandardIsTheSystem() {
        val s = MapStore()
        assertEquals(ThemeChoice.SYSTEM, DisplaySettings(s).theme)
        val d = DisplaySettings(s); d.chooseTheme(ThemeChoice.DARK)
        assertEquals(ThemeChoice.DARK, d.theme); assertEquals(ThemeChoice.DARK, DisplaySettings(s).theme)
        d.chooseTheme(ThemeChoice.SYSTEM); assertEquals(ThemeChoice.SYSTEM, DisplaySettings(s).theme)
    }

    @Test fun hidingThePreviewIsOffFromTheFactoryAndKept() {
        val s = MapStore()
        assertFalse(DisplaySettings(s).hidePreview)
        val d = DisplaySettings(s); d.chooseHidePreview(true)
        assertTrue(d.hidePreview); assertTrue(DisplaySettings(s).hidePreview)
        d.chooseHidePreview(false); assertFalse(DisplaySettings(s).hidePreview)
    }

    @Test fun aGarbageStoreReadsAsTheStandard() {
        val s = MapStore(mutableMapOf("theme_choice" to "banana", "hide_preview" to "maybe"))
        val d = DisplaySettings(s); assertEquals(ThemeChoice.SYSTEM, d.theme); assertFalse(d.hidePreview)
    }

    @Test fun aRestoredSettingGoesThroughTheSameChoices() {
        val s = MapStore(); val d = DisplaySettings(s)
        assertTrue(d.restore("hc.display_theme_choice", "DARK")); assertTrue(d.restore("hc.display_hide_preview", "1")); assertTrue(d.restore("hc.display_terminal_font", "18.0"))
        assertEquals(ThemeChoice.DARK, DisplaySettings(s).theme); assertTrue(DisplaySettings(s).hidePreview); assertEquals(18f, DisplaySettings(s).terminalFont, 0f)
        assertFalse("not ours", d.restore("hc.voice_rate", "1.5")); assertFalse(d.restore("hc.display_theme_choice", true))
    }

    @Test fun theClockStrengthIsQuietFromTheFactoryIsKeptAndRestored() {
        val s = MapStore(); val d = DisplaySettings(s)
        assertEquals(ClockStrength.QUIET, d.clockStrength)
        d.chooseClockStrength(ClockStrength.STRONG); assertEquals(ClockStrength.STRONG, DisplaySettings(s).clockStrength)
        assertTrue(d.restore("hc.display_clock_strength", "medium")); assertEquals(ClockStrength.MEDIUM, DisplaySettings(s).clockStrength)
        assertEquals("a garbage value is the factory setting", ClockStrength.QUIET, DisplaySettings(MapStore(mutableMapOf("clock_strength" to "loud"))).clockStrength)
    }
}
