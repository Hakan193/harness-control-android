package io.harnesscontrol.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** three static launcher shortcuts. */
class ShortcutsTest {
    private val main = File("src/main")
    private val xml get() = File(main, "res/xml/shortcuts.xml").readText()

    @Test fun theThreeShortcutsAreDeclaredWithTheirIdsAndTheExtraTheAppReads() {
        for (s in Shortcut.entries) {
            assertTrue("shortcut ${s.id}", xml.contains("""android:shortcutId="${s.id}""""))
            assertTrue("extra of ${s.id}", Regex("""android:name="${Shortcut.EXTRA}"\s+android:value="${s.id}"""").containsMatchIn(xml))
        }
        assertEquals(3, Regex("<shortcut\\b").findAll(xml).count())
    }

    @Test fun theyStartTheMainActivityOfThisApp() {
        assertEquals(3, Regex("""android:targetClass="io\.harnesscontrol\.app\.MainActivity"""").findAll(xml).count())
        assertEquals(3, Regex("""android:targetPackage="io\.harnesscontrol\.app"""").findAll(xml).count())
    }

    @Test fun theManifestPointsAtTheFileOnTheLauncherActivity() {
        val m = File(main, "AndroidManifest.xml").readText()
        assertTrue(Regex("""android\.app\.shortcuts"\s+android:resource="@xml/shortcuts"""").containsMatchIn(m))
    }

    @Test fun everyLabelExistsInBothLanguages() {
        val labels = Regex("""android:(?:shortcutShortLabel|shortcutLongLabel)="@string/(\w+)"""").findAll(xml).map { it.groupValues[1] }.toSet()
        assertTrue(labels.size >= 3)
        for (dir in listOf("values", "values-de")) { val t = File(main, "res/$dir/strings_fs_s.xml").readText(); for (l in labels) assertTrue("$dir/$l", t.contains("""name="$l"""")) }
    }

    @Test fun anIdBecomesItsShortcutAndAnythingElseIsNothing() {
        for (s in Shortcut.entries) assertEquals(s, Shortcut.of(s.id))
        for (bad in listOf(null, "", "NEW_CHAT", "other")) assertNull(Shortcut.of(bad))
    }

    @Test fun whereEachOneGoes() {
        assertEquals(ShortcutGo.NEW_CHAT, shortcutGo(Shortcut.NEW_CHAT, lastChatKnown = false, terminalLive = false))
        assertEquals(ShortcutGo.LAST_CHAT, shortcutGo(Shortcut.LAST_CHAT, lastChatKnown = true, terminalLive = false))
        assertEquals("no last chat yet: the list", ShortcutGo.CHAT_LIST, shortcutGo(Shortcut.LAST_CHAT, lastChatKnown = false, terminalLive = true))
        assertEquals(ShortcutGo.TERMINAL, shortcutGo(Shortcut.TERMINAL, lastChatKnown = false, terminalLive = true))
        assertEquals("no open terminal: the servers, where one is opened", ShortcutGo.SERVER_LIST, shortcutGo(Shortcut.TERMINAL, lastChatKnown = true, terminalLive = false))
    }
}
