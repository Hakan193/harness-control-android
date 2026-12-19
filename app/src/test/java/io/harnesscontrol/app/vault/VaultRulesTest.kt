package io.harnesscontrol.app.vault

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Rules of the vault that no screen test would notice: read from the sources and resources of the package D. */
class VaultRulesTest {
    private val main = File("src/main")
    private val kt = "java/io/harnesscontrol/app"
    private val mine = listOf("vault", "chat/SecretGuard.kt", "core/AutoLock.kt", "ui/Clipboard.kt", "ui/VaultScreens.kt")
        .map { File(main, "$kt/$it") }
        .flatMap { f -> f.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList() }

    @Test fun theFilesAreThere() {
        assertTrue("only ${mine.map { it.name }}", mine.map { it.name }.containsAll(listOf("EnvWriter.kt", "EnvFile.kt", "VaultStore.kt", "SecretGuard.kt", "AutoLock.kt", "Clipboard.kt", "VaultScreens.kt")))
    }

    @Test fun noLogNoPrintNoStackTraceInTheCodeThatTouchesSecrets() {
        val bad = Regex("""\bLog\.[a-z]|println\(|printStackTrace|Timber|Logger|System\.(out|err)""")
        val hits = mine.flatMap { f -> f.readLines().withIndex().filter { !it.value.trimStart().startsWith("*") && !it.value.trimStart().startsWith("//") && bad.containsMatchIn(it.value) }.map { "${f.name}:${it.index + 1}" } }
        assertTrue("log or print in: $hits", hits.isEmpty())
    }

    @Test fun theEnvWriterBuildsNoShellText() {
        val w = File(main, "$kt/vault/EnvWriter.kt").readText().lines().filter { !it.trimStart().startsWith("*") && !it.trimStart().startsWith("//") }.joinToString("\n")
        assertTrue("shell or exec in the writer", !Regex("""\.exec\(|ProcessBuilder|Runtime\.|\bsh -c|bash|openSession|openShell""").containsMatchIn(w))
        assertTrue("uses the file channel", w.contains("SftpClient"))
    }

    @Test fun noReadingOfThePlaintextIntoTheClipboardOrAnIntentOutsideTheSensitiveCopy() {
        val bad = Regex("""setPrimaryClip|ClipData\.newPlainText|ACTION_SEND|EXTRA_TEXT""")
        val hits = mine.filter { it.name != "Clipboard.kt" && bad.containsMatchIn(it.readText()) }.map { it.name }
        assertTrue("clipboard or intent outside Clipboard.kt: $hits", hits.isEmpty())
    }

    @Test fun theVaultAndTheKeyPagesCannotBeScreenshotted() {
        val a = File(main, "$kt/MainActivity.kt").readText()
        assertTrue("the flag is set, not only taken away", Regex("""addFlags\(WindowManager\.LayoutParams\.FLAG_SECURE\)""").containsMatchIn(a))
        assertTrue(a.contains("FLAG_SECURE"))
        assertTrue("secure while the vault or the cover is shown", Regex("""FLAG_SECURE""").containsMatchIn(a) && a.contains("VaultNav.open") && a.contains("appLocked"))
    }

    @Test fun dialogsThatTakeOrShowSecretsAreSecureWindows() {
        val v = File(main, "$kt/ui/VaultScreens.kt").readText()
        assertTrue(v.contains("SecureFlagPolicy.SecureOn"))
        assertEquals("add, write to server, secret found", 3, Regex("""properties = secureDialog""").findAll(v).count())
    }

    @Test fun theValueFieldHasNoSuggestionsAndIsHidden() {
        val v = File(main, "$kt/ui/VaultScreens.kt").readText()
        assertTrue(v.contains("PasswordVisualTransformation()") && v.contains("KeyboardType.Password"))
    }

    @Test fun theSwitchThatAllowsPicturesOfTheVaultExistsOnlyInDebugBuilds() {
        val a = File(main, "$kt/MainActivity.kt").readLines()
        val uses = a.filter { it.contains("demoPictures") && !it.trimStart().startsWith("//") && !it.trimStart().startsWith("/**") }
        assertTrue("$uses", uses.any { it.contains("FLAG_DEBUGGABLE != 0") && it.contains("hc_demo_pictures") })
        assertEquals("one place sets it", 1, uses.count { it.contains("demoPictures =") && !it.contains("by mutableStateOf") })
    }

    @Test fun theActivityLocksOnStopAndChecksOnStart() {
        val a = File(main, "$kt/MainActivity.kt").readText()
        assertTrue(a.contains("override fun onStop") && a.contains(".stopped()") && a.contains(".started()"))
    }

    @Test fun theVaultKeyNeedsTheFingerprintForEveryUse() {
        val k = File(main, "$kt/vault/KeystoreCrypto.kt").readText()
        assertTrue(k.contains("setUserAuthenticationRequired(true)") && k.contains("AUTH_BIOMETRIC_STRONG") && k.contains("setUserAuthenticationParameters(0"))
        assertTrue(k.contains("AES/GCM/NoPadding") && k.contains("AndroidKeyStore") && k.contains("setKeySize(256)"))
    }

    @Test fun theTextsExistInBothLanguagesAndSayNothingTechnical() {
        fun names(dir: String) = Regex("""<string name="([^"]+)"""").findAll(File(main, "res/$dir/strings_d.xml").readText()).map { it.groupValues[1] }.toSet()
        assertTrue(names("values").size > 30)
        assertEquals(names("values"), names("values-de"))
        val jargon = Regex("""\b(ssh|sftp|pty|pane|keystore|aes|gcm)\b""", RegexOption.IGNORE_CASE)
        for (dir in listOf("values", "values-de")) for (m in Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL).findAll(File(main, "res/$dir/strings_d.xml").readText()))
            if (!m.groupValues[1].startsWith("details_")) assertTrue("$dir/${m.groupValues[1]}: ${m.groupValues[2]}", !jargon.containsMatchIn(m.groupValues[2]))
    }

    @Test fun theSecurePagesHaveAHelpText() {
        val s = File(main, "res/values/strings_d.xml").readText()
        assertTrue(s.contains("""name="help_vault""""))
    }

    @Test fun theVaultIsNotPartOfTheBackupFile() {
        val b = File(main, "$kt/core/Backup.kt").readText()
        assertTrue("backup code touches the vault", !Regex("""VaultStore|vault\.json|VaultHub|hc-vault""").containsMatchIn(b))
        val x = File(main, "res/xml/data_extraction_rules.xml").readText()
        assertTrue(x.contains("<exclude domain=\"file\"") && File(main, "AndroidManifest.xml").readText().contains("""android:allowBackup="false""""))
    }

    @Test fun noExportedComponentWasAdded() {
        val m = File(main, "AndroidManifest.xml").readText()
        // the main activity and the share target (.ui.ShareActivity, it must be reachable from the share sheet of other apps) and the quick settings tile (.ui.ChatTile, bound by the system only: BIND_QUICK_SETTINGS_TILE, checked in ChatFsTTileTest); nothing else
        assertEquals("only the main activity, the share target and the quick settings tile are exported", 3, Regex("""android:exported="true"""").findAll(m).count())
        assertTrue(Regex("""<activity\s+android:name="\.ui\.ShareActivity"[^>]*android:exported="true"""", RegexOption.DOT_MATCHES_ALL).containsMatchIn(m.replace(Regex("""\s+"""), " ")))
    }
}
