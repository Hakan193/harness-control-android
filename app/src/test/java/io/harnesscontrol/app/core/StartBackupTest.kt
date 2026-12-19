package io.harnesscontrol.app.core

import io.harnesscontrol.app.sessions.ExtraField
import io.harnesscontrol.app.sessions.Remembered
import io.harnesscontrol.app.sessions.StartOptions
import io.harnesscontrol.app.sessions.StartPrefs
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** what the start dialog remembers (bypass, Code Mode, model, effort, free fields, pre-command) goes into the backup and comes back; format 5. */
class StartBackupTest {
    @get:Rule val tmp = TemporaryFolder()
    private val fast = Kdf(memoryKiB = 64, iterations = 1, parallelism = 1)
    private val pw = "correct horse battery".toCharArray()
    private val old = Server("old-id", "Home", "Home.example", 22, "me", null, tmux = true, offerKey = false)
    private val chosen = StartOptions(mapOf("bypass" to "1", "code_mode" to "1", "model" to "opus", "effort" to "high"), listOf(ExtraField("e1", "--add-dir '/a b'")), "source ~/.env", true, "")

    private fun prefs(name: String) = StartPrefs(File(tmp.root, name))
    private fun filled(): StartPrefs = prefs("a.json").also {
        it.saveLast("old-id", "claude", chosen)
        it.saveSession("old-id", "work", Remembered("claude", "/srv/bot", chosen))
        it.saveLast("gone-server", "claude", StartOptions().toggled("bypass", true)) // a server that no longer exists: nothing to carry
    }

    private fun data(p: StartPrefs, withText: Boolean = true) = BackupData("2026-12-15T00:00:00Z", listOf(old), emptyList(), emptyList(), start = p.export({ id -> if (id == old.id) serverIdentity(old) else null }, withText))

    @Test fun theStartChoiceTravelsThroughAnEncryptedBackupAndIsKeyedByTheServerNotItsId() {
        assertEquals("the entries of a server that is gone are not exported", setOf(serverIdentity(old)), data(filled()).start.map { it.server }.toSet())
        val back = Backup.decode(Backup.encode(data(filled()), pw, fast), pw)
        val fresh = old.copy(id = "new-id-after-restore")
        val into = prefs("b.json")
        assertEquals(2, into.importFrom(back.start) { identity -> if (identity == serverIdentity(fresh)) fresh.id else null })
        assertEquals(chosen, into.last("new-id-after-restore", "claude"))
        assertEquals("/srv/bot", into.session("new-id-after-restore", "work")!!.folder)
        assertEquals(chosen, into.session("new-id-after-restore", "work")!!.options)
        assertNull(into.last("gone-server", "claude"))
    }

    @Test fun aPlainBackupCarriesTheSwitchesButNeverTheTextOfTheUser() {
        val d = data(filled(), withText = false)
        assertFalse("no free text, so nothing that could hold a secret", d.hasSecrets)
        val bytes = Backup.encode(d, null)
        assertFalse(Backup.isEncrypted(bytes))
        val text = String(bytes); assertFalse(text.contains("source ~/.env")); assertFalse(text.contains("/a b"))
        val into = prefs("c.json"); into.importFrom(Backup.decode(bytes, null).start) { if (it == serverIdentity(old)) "x" else null }
        val got = into.last("x", "claude")!!
        assertTrue(got.on("bypass")); assertTrue(got.on("code_mode")); assertEquals("opus", got.value("model"))
        assertTrue(got.extras.isEmpty()); assertEquals("", got.pre); assertFalse(got.preOn)
    }

    @Test fun freeTextMakesTheBackupSecretSoItIsOnlyWrittenEncrypted() {
        assertTrue(data(filled()).hasSecrets)
        try { Backup.encode(data(filled()), null); fail("must need a password") } catch (e: BackupException) { assertEquals(BackupError.SECRETS_NEED_PASSWORD, e.error) }
    }

    @Test fun anImportKeepsWhatThisPhoneAlreadyRemembers() {
        val into = prefs("d.json"); val mine = StartOptions().with("model", "haiku"); into.saveLast("x", "claude", mine)
        assertEquals("only the session entry is new", 1, into.importFrom(data(filled()).start) { if (it == serverIdentity(old)) "x" else null })
        assertEquals(mine, into.last("x", "claude"))
    }

    @Test fun theFormatIsSixAnOlderFileReadsWithoutTheStartChoiceAndANewerOneIsRefused() {
        val plain = Backup.encode(data(filled(), withText = false), null)
        assertEquals(6, JSONObject(String(plain)).getInt("version"))
        val v4 = JSONObject(String(plain)).put("version", 4).also { it.getJSONObject("data").remove("start") }.toString().toByteArray()
        assertTrue(Backup.decode(v4, null).start.isEmpty())
        val v6 = JSONObject(String(plain)).put("version", 7).toString().toByteArray()
        try { Backup.decode(v6, null); fail("a newer file must be refused") } catch (e: BackupException) { assertEquals(BackupError.UNSUPPORTED_VERSION, e.error) }
        assertNotNull(Backup.decode(plain, null).start.firstOrNull())
    }
}
