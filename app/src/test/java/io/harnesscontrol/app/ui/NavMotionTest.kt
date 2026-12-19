package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.ChatRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NavMotionTest {
    private val chat = Screen.Chat(ChatRef("s1", "work"))

    @Test fun theManifestAsksForPredictiveBack() { // without this flag the system never shows the preview and BackHandler fires at once
        val m = File("src/main/AndroidManifest.xml").readText()
        assertTrue(m, Regex("""<application[^>]*android:enableOnBackInvokedCallback="true"""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(m))
    }

    @Test fun theValuesAreThoseOfTheConcept() { assertEquals(250, NAV_MS); assertEquals(48, PARALLAX_DP); assertEquals(0.26f, PUSH_AWAY, 0f) }

    @Test fun twoObjectsOfTheSamePageAreOneKey() {
        assertEquals(navKeyOf(chat), navKeyOf(Screen.Chat(ChatRef("s1", "work"))))
        assertNotEquals(navKeyOf(chat), navKeyOf(Screen.Chat(ChatRef("s1", "other"))))
        assertNotEquals(navKeyOf(chat), navKeyOf(Screen.Chat(ChatRef("s2", "work"))))
        assertEquals(navKeyOf(Screen.Edit(null)), navKeyOf(Screen.Edit(null)))
        assertNotEquals(navKeyOf(Screen.Chats), navKeyOf(Screen.Settings))
        assertNotEquals(navKeyOf(Screen.Sessions("a")), navKeyOf(Screen.NewSession("a")))
    }

    @Test fun theChatListIsTheGroundAndWhatOpensFromItIsDeeper() {
        assertEquals(0, navDepth(navKeyOf(Screen.Chats)))
        for (s in listOf(chat, Screen.Settings, Screen.List, Screen.Share, Screen.Sessions("a"))) assertEquals(s::class.simpleName, 1, navDepth(navKeyOf(s)))
        for (s in listOf(Screen.Edit(null), Screen.Backup, Screen.Keys, Screen.Terminal, Screen.NewSession("a"))) assertEquals(s::class.simpleName, 2, navDepth(navKeyOf(s)))
    }

    @Test fun deeperPushesShallowerPopsEqualFades() {
        assertEquals(NavDirection.PUSH, navDirection(navKeyOf(Screen.Chats), navKeyOf(chat)))
        assertEquals(NavDirection.POP, navDirection(navKeyOf(chat), navKeyOf(Screen.Chats)))
        assertEquals(NavDirection.PUSH, navDirection(navKeyOf(Screen.List), navKeyOf(Screen.Keys)))
        assertEquals(NavDirection.POP, navDirection(navKeyOf(Screen.Keys), navKeyOf(Screen.List)))
        assertEquals(NavDirection.FADE, navDirection(navKeyOf(chat), navKeyOf(Screen.Settings)))
    }

    @Test fun backLeadsToTheListOrOnePageUp() {
        for (s in listOf(chat, Screen.Settings, Screen.List, Screen.Share)) assertEquals(s::class.simpleName, Screen.Chats, backTarget(s))
        for (s in listOf(Screen.Edit(null), Screen.Backup, Screen.Keys)) assertEquals(s::class.simpleName, Screen.List, backTarget(s))
        assertNull("the list leaves the app", backTarget(Screen.Chats))
        assertNull("the terminal has its own back", backTarget(Screen.Terminal))
        assertNull("the sessions page has its own back", backTarget(Screen.Sessions("a")))
    }
}
