package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.chat.Card
import io.harnesscontrol.app.chat.CardOption
import io.harnesscontrol.app.chat.OptionRole
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DangerTest {
    private fun card(title: String, vararg ctx: String) = Card("c", "s", "permission", title, ctx.toList(), listOf(CardOption("1", "Ja", OptionRole.ALLOW), CardOption("2", "Nein", OptionRole.DENY)), false, false, false)

    @Test fun deleteDeployBypassForcePushAndFriendsAreDangerous() {
        for (t in listOf("Datei löschen?", "Delete the folder?", "Ordner entfernen", "rm -rf build ausführen?", "Deploy auf Produktion?", "Bypass einschalten", "git push --force", "Datei überschreiben?", "sudo systemctl restart", "DROP TABLE users", "cp --force a b ausführen?"))
            assertTrue(t, isDangerous(card(t)))
    }

    @Test fun theContextCountsToo() { assertTrue(isDangerous(card("Befehl ausführen?", "Bash: rm -rf /tmp/x"))) }

    @Test fun harmlessQuestionsAreNot() { for (t in listOf("Weitermachen?", "Tests starten?", "Which variant?", "Datei lesen?", "Karte anlegen?", "Normalize the text")) assertFalse(t, isDangerous(card(t))) }
}
