package io.harnesscontrol.app.ui

import io.harnesscontrol.app.chat.ChatRef
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

/** Feinschliff block T: the quick settings tile (24). */
class ChatFsTTileTest {
    // --- 24: the tile opens the chat opened last; nothing stored or damaged means the list
    @Test fun lastChatSurvivesTheRoundTrip() {
        assertEquals(ChatRef("srv-1", "hc-alpha"), lastChatDecode(lastChatEncode(ChatRef("srv-1", "hc-alpha"))))
        assertEquals(ChatRef("srv-1", "a|b"), lastChatDecode(lastChatEncode(ChatRef("srv-1", "a|b"))))
    }

    @Test fun nothingOrDamagedStoredMeansNoChat() {
        for (s in listOf(null, "", "   ", "nobar", "|session", "server|", "|")) assertNull("'$s'", lastChatDecode(s))
    }

    @Test fun theTileIsDeclaredWithItsPermissionAndNoNewUsesPermission() {
        val m = File("src/main/AndroidManifest.xml").readText()
        val tile = Regex("""<service[^>]*ChatTile[^>]*>.*?</service>""", RegexOption.DOT_MATCHES_ALL).find(m)?.value.orEmpty()
        assertEquals(true, tile.contains("""android:permission="android.permission.BIND_QUICK_SETTINGS_TILE""""))
        assertEquals(true, tile.contains("""android:exported="true""""))
        assertEquals(true, tile.contains("android.service.quicksettings.action.QS_TILE"))
        assertEquals(false, Regex("""uses-permission android:name="[^"]*QUICK_SETTINGS""").containsMatchIn(m))
    }
}
