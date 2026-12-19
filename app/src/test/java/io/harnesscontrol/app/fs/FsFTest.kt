package io.harnesscontrol.app.fs

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardOption
import io.harnesscontrol.app.chat.ChannelEvent
import io.harnesscontrol.app.chat.ChatState
import io.harnesscontrol.app.chat.OptionRole
import io.harnesscontrol.app.chat.noticeFor
import io.harnesscontrol.app.chat.noticeOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the settings page shows the real notification switches (no "comes soon" text), and the words of a notification come from the resources of the app, not from the service. */
class FsFTest {
    private val main = File("src/main")
    private fun text(path: String) = File(main, path).readText()
    private fun relay(yes: String, no: String) = Card("c", "work", "permission", "Allow Read?", listOf("Read: /etc/hostname"), listOf(CardOption("allow", yes, OptionRole.ALLOW), CardOption("deny", no, OptionRole.DENY)), false, false, false)
    private fun notice(c: Card) = noticeFor(ChatState(), ChannelEvent.CardOpened(1, 1.0, c))!!

    // --- F1
    @Test fun theNotificationSectionOfTheSettingsPageShowsTheRealSwitches() {
        val line = text("java/io/harnesscontrol/app/ui/SettingsScreen.kt").lines().single { "SettingsSection.NOTIFICATIONS -> Section" in it }
        assertTrue(line, "NotifySettingsSection()" in line)
        assertFalse(line, "fs_s_set_notifications_text" in line)
    }

    @Test fun theComeSoonTextIsGoneInBothLanguages() {
        for (dir in listOf("values", "values-de")) assertFalse(dir, "fs_s_set_notifications_text" in text("res/$dir/strings_fs_s.xml"))
    }

    // --- F2
    @Test fun theBodyOfAnApprovalNotificationUsesTheWordsOfTheAppNotTheLabelsOfTheService() {
        val n = notice(relay("Erlauben", "Ablehnen"))
        assertEquals(listOf("Allow", "Deny"), noticeOptions(n, "Allow", "Deny"))
        assertEquals(listOf("Erlauben", "Ablehnen"), noticeOptions(n, "Erlauben", "Ablehnen"))
    }

    @Test fun aCardThatIsNotARelayApprovalKeepsItsOwnLabels() {
        val ask = Card("c", "work", "ask", "Which one?", emptyList(), listOf(CardOption("1", "Blue", OptionRole.ALLOW), CardOption("2", "Red", OptionRole.DENY)), false, false, false)
        assertEquals(listOf("Blue", "Red"), noticeOptions(notice(ask), "Allow", "Deny"))
    }

    @Test fun theNotifierPutsTheOptionsThroughTheResources() {
        val src = text("java/io/harnesscontrol/app/chat/ChatNotifier.kt")
        assertTrue("noticeOptions(" in src)
        assertFalse("notice.options" in src)
    }

    @Test fun noNotificationFileHoldsAGermanOrEnglishSentenceInACodeString() {
        val files = listOf("ChatNotifier.kt", "NoticeActionReceiver.kt", "PushReceiver.kt", "NotifyModel.kt").map { text("java/io/harnesscontrol/app/chat/$it") }
        val words = Regex("""(?m)^(?!\s*(//|\*|/\*)).*"[^"]*\b(Erlauben|Ablehnen|Allow|Deny|Reply|Antworten|Fertig)\b[^"]*"""")
        for (f in files) assertFalse(words.find(f)?.value.orEmpty(), words.containsMatchIn(f))
    }
}
