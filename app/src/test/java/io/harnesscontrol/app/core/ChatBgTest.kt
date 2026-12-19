package io.harnesscontrol.app.core

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChatBgTest {
    @get:Rule val tmp = TemporaryFolder()
    private fun file() = File(tmp.root, "chatbg.json")

    @Test fun theDigitalTimeIsOffUntilSwitchedOnAndIsRemembered() {
        assertFalse(ChatBg().digital); assertFalse(ChatBgStore(file()).general().digital)
        val s = ChatBgStore(file()); s.setGeneral(ChatBg(BgKind.CLOCK, digital = true)); s.setOwn("a", ChatBg(BgKind.CLOCK, digital = false))
        val t = ChatBgStore(file()); assertTrue(t.general().digital); assertFalse(t.of("a").digital); assertTrue(t.of("b").digital)
        assertFalse(ChatBg.fromJson(org.json.JSONObject("""{"kind":"CLOCK"}"""))!!.digital)
    }

    @Test fun theClockThemeIsGoldUntilChosenAndIsRemembered() {
        assertEquals(ClockTheme.GOLD, ChatBg().clock); val s = ChatBgStore(file()); s.setGeneral(ChatBg(BgKind.CLOCK, clock = ClockTheme.MINIMAL)); s.setOwn("a", ChatBg(BgKind.CLOCK, clock = ClockTheme.CLASSIC))
        val t = ChatBgStore(file()); assertEquals(ClockTheme.MINIMAL, t.general().clock); assertEquals(ClockTheme.CLASSIC, t.of("a").clock); assertEquals(ClockTheme.MINIMAL, t.of("b").clock)
        assertEquals(ClockTheme.GOLD, ChatBg.fromJson(org.json.JSONObject("""{"kind":"CLOCK","clock":"UNBEKANNT"}"""))!!.clock); assertEquals(ClockTheme.GOLD, ChatBg.fromJson(org.json.JSONObject("""{"kind":"CLOCK"}"""))!!.clock)
    }

    @Test fun onlyTheGoldAndCopperClocksHaveAMovementAndOnlyTheClassicOneIsLight() {
        assertEquals(setOf(ClockTheme.GOLD, ClockTheme.COPPER), ClockTheme.entries.filter { it.hasMovement }.toSet()); assertEquals(listOf(ClockTheme.CLASSIC), ClockTheme.entries.filter { it.light })
        assertTrue(ChatBg(BgKind.CLOCK, clock = ClockTheme.GOLD).dark); assertTrue(ChatBg(BgKind.CLOCK, clock = ClockTheme.MINIMAL).dark); assertFalse(ChatBg(BgKind.CLOCK, clock = ClockTheme.CLASSIC).dark)
    }

    @Test fun theClockIsTheStandard() { val s = ChatBgStore(file()); assertEquals(BgKind.CLOCK, s.general().kind); assertEquals(BgKind.CLOCK, s.of("any").kind); assertFalse(s.hasOwn("any")) }

    @Test fun aChatFollowsTheGeneralChoiceUntilItHasItsOwn() {
        val s = ChatBgStore(file()); s.setGeneral(ChatBg(BgKind.SOLID, ChatBg.SWATCHES[2]))
        assertEquals(ChatBg.SWATCHES[2], s.of("a").color); s.setOwn("a", ChatBg(BgKind.PATTERN, ChatBg.SWATCHES[5], 3))
        assertEquals(BgKind.PATTERN, s.of("a").kind); assertEquals(3, s.of("a").pattern); assertEquals(BgKind.SOLID, s.of("b").kind); assertTrue(s.hasOwn("a"))
        s.setOwn("a", null); assertEquals(BgKind.SOLID, s.of("a").kind); assertFalse(s.hasOwn("a"))
    }

    @Test fun choicesSurviveARestart() {
        val s = ChatBgStore(file()); s.setGeneral(ChatBg(BgKind.GRADIENT)); s.setOwn("srv:22:me|alpha", ChatBg(BgKind.IMAGE)); s.setOwn("x", ChatBg(BgKind.SOLID, ChatBg.SWATCHES[4]))
        val t = ChatBgStore(file())
        assertEquals(BgKind.GRADIENT, t.general().kind); assertEquals(BgKind.IMAGE, t.of("srv:22:me|alpha").kind); assertEquals(ChatBg.SWATCHES[4], t.of("x").color); assertEquals(BgKind.GRADIENT, t.of("y").kind)
    }

    @Test fun aDamagedFileMeansNothingChosen() {
        file().writeText("{kaputt"); assertEquals(BgKind.CLOCK, ChatBgStore(file()).general().kind)
        file().writeText("""{"general":{"kind":"UNBEKANNT"},"chats":{"a":{"kind":"SOLID","color":1},"b":{"kind":"?"}}}"""); val s = ChatBgStore(file())
        assertEquals(BgKind.CLOCK, s.general().kind); assertEquals(BgKind.SOLID, s.of("a").kind); assertFalse(s.hasOwn("b"))
    }

    @Test fun thePatternNumberStaysInRange() {
        assertEquals(ChatBg.PATTERNS - 1, ChatBg.fromJson(JSONObject("""{"kind":"PATTERN","pattern":99}"""))!!.pattern); assertEquals(0, ChatBg.fromJson(JSONObject("""{"kind":"PATTERN","pattern":-4}"""))!!.pattern)
        assertNull(ChatBg.fromJson(JSONObject("""{"nokind":1}""")))
    }

    @Test fun darkOrLightFollowsTheBackground() {
        assertTrue(ChatBg(BgKind.CLOCK).dark); assertTrue(ChatBg(BgKind.GRADIENT).dark); assertTrue(ChatBg(BgKind.IMAGE).dark)
        for (c in ChatBg.SWATCHES.take(4)) assertTrue(ChatBg(BgKind.SOLID, c).dark); for (c in ChatBg.SWATCHES.drop(4)) assertFalse(ChatBg(BgKind.PATTERN, c).dark)
        assertEquals(0.0, ChatBg.luminance(0xFF000000.toInt()), 0.001); assertEquals(1.0, ChatBg.luminance(0xFFFFFFFF.toInt()), 0.001)
    }

    @Test fun pictureFileNamesAreSafeAndDifferPerChat() {
        assertEquals("bg_all.jpg", ChatBgStore.imageName(null)); val a = ChatBgStore.imageName("10.0.0.1:22:me|al pha/../x"); val b = ChatBgStore.imageName("10.0.0.1:22:me|beta")
        assertNotEquals(a, b); assertTrue(Regex("bg_[0-9a-f]{16}\\.jpg").matches(a)); assertEquals(a, ChatBgStore.imageName("10.0.0.1:22:me|al pha/../x"))
    }
}
