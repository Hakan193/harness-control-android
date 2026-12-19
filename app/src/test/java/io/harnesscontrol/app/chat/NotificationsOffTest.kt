package io.harnesscontrol.app.chat

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationsOffTest {
    @Test fun offOnlyWhenTheRightCanBeAskedForAndIsNotGranted() {
        assertTrue(notificationsOff(33, false)); assertTrue(notificationsOff(35, false))
        assertFalse(notificationsOff(33, true)); assertFalse(notificationsOff(32, false)); assertFalse(notificationsOff(26, true))
    }

    @Test fun theStateFollowsTheRightBothWays() {
        ChatHub.noteNotifications(34, false); assertTrue(ChatHub.notificationsOff)
        ChatHub.noteNotifications(34, true); assertFalse(ChatHub.notificationsOff)
        ChatHub.noteNotifications(34, false); ChatHub.noteNotifications(30, false); assertFalse(ChatHub.notificationsOff)
    }

    private val res = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/res").exists() }.resolve("src/main/res")
    private fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(res, "$dir/strings_1712f.xml").readText()).map { it.groupValues[1] }.toSet()

    @Test fun everyTextExistsInBothLanguages() { assertTrue(names("values").isNotEmpty()); assertEquals(names("values"), names("values-de")) }
}
