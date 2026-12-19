package io.harnesscontrol.app

import io.harnesscontrol.app.chat.stopAndSendOffered
import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.Remembered
import io.harnesscontrol.app.sessions.StartOptions
import io.harnesscontrol.app.sessions.initialOptions
import io.harnesscontrol.app.sessions.restartOptions
import io.harnesscontrol.app.vault.ENV_TARGET_DEFAULT
import io.harnesscontrol.app.vault.releaseNeedsOwnerCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** the small rules of the findings of the end-to-end run that have no file of their own. */
class F1512Test {
    private val claude = HARNESSES.first { it.id == "claude" }
    private val codex = HARNESSES.first { it.id == "codex" }
    private fun on(vararg ids: String) = ids.fold(StartOptions()) { o, i -> o.toggled(i, true) }

    // ---- "start again with chat" takes the switches of the session, not the last choice or the owner's default
    @Test fun aRestartOfASessionTheAppDidNotStartBeginsWithBypassAndCodeModeOff() {
        val o = restartOptions(claude, null)
        assertFalse("bypass is never switched on by itself", o.on("bypass")); assertFalse(o.on("code_mode")); assertTrue(o.on("continue"))
        assertEquals("high", o.value("effort")) // the ordinary preset stays
    }

    @Test fun aRestartTakesTheSwitchesTheSessionWasStartedWithAndOnlyOfTheSameAgent() {
        val was = Remembered("claude", "/srv/bot", on("code_mode").with("model", "opus"))
        val o = restartOptions(claude, was)
        assertTrue(o.on("code_mode")); assertFalse(o.on("bypass")); assertEquals("opus", o.value("model")); assertTrue(o.on("continue"))
        assertFalse(restartOptions(codex, was).on("code_mode")) // the remembered options belong to another agent
        assertTrue(restartOptions(claude, Remembered("claude", "/x", on("bypass"))).on("bypass")) // what was chosen then stays chosen
        assertTrue(initialOptions(claude, null).on("bypass")) // the owner's default of a NEW session is untouched
    }

    // ---- the vault
    @Test fun theTargetFileOfTheVaultIsNotPreFilledWithAFileInTheHomeFolder() {
        assertEquals("", ENV_TARGET_DEFAULT)
    }

    @Test fun withoutAFingerprintOnThePhoneEachReleaseAsksForTheScreenLockAndWithOneTheKeyAsksItself() {
        assertTrue(releaseNeedsOwnerCheck(biometric = false, credentialUsable = true))
        assertFalse(releaseNeedsOwnerCheck(biometric = true, credentialUsable = true)) // the Keystore key asks for the fingerprint at every use
        assertFalse(releaseNeedsOwnerCheck(biometric = false, credentialUsable = false)) // the vault cannot be opened then at all
    }

    // ---- the long press of the send button
    @Test fun stopAndSendIsOfferedOnlyWhileTheAssistantWorksAndSomethingIsTyped() {
        assertTrue(stopAndSendOffered(working = true, text = "do this instead", canWrite = true, sending = false))
        assertFalse(stopAndSendOffered(working = false, text = "do this", canWrite = true, sending = false))
        assertFalse(stopAndSendOffered(working = true, text = "  ", canWrite = true, sending = false))
        assertFalse(stopAndSendOffered(working = true, text = "x", canWrite = false, sending = false))
        assertFalse(stopAndSendOffered(working = true, text = "x", canWrite = true, sending = true))
    }

    // ---- the texts of this package (strings_f.xml): both languages, same placeholders, every one the screens ask for exists
    private val main = File("src/main")
    private fun strings(dir: String) = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_f.xml").readText()).associate { it.groupValues[1] to it.groupValues[2] }

    @Test fun bothLanguagesHaveTheTextsOfThisPackage() {
        val en = strings("values"); val de = strings("values-de")
        assertTrue(en.size >= 3)
        assertEquals(en.keys, de.keys)
        for ((k, v) in en) assertTrue("$k empty", v.isNotBlank() && de.getValue(k).isNotBlank())
        val asked = File(main, "java").walkTopDown().filter { it.extension == "kt" }.flatMap { f -> Regex("""R\.string\.(f_\w+)""").findAll(f.readText()).map { it.groupValues[1] } }.toSet()
        assertTrue(asked.size >= 3); assertEquals(emptySet<String>(), asked - en.keys)
    }
}
