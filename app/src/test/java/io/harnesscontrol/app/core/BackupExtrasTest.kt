package io.harnesscontrol.app.core

import io.harnesscontrol.app.voice.Profile
import io.harnesscontrol.app.voice.ProviderType
import io.harnesscontrol.app.voice.Purpose
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/** the backup also carries pins, bots, backgrounds, providers, settings and (with an own password) the vault. */
class BackupExtrasTest {
    private val fast = Kdf(memoryKiB = 64, iterations = 1, parallelism = 1)
    private val pw = "sicherung-passwort".toCharArray()
    private val vpw = "tresor-passwort-1".toCharArray()
    private val content = VaultContent(listOf(VaultItem("API_KEY", "für den Dienst", "wert-äöü-GEHEIM-123")), mapOf("speech:p1" to "dienst-schluessel-GEHEIM-456"))

    private fun extras(vault: JSONObject? = null) = BackupExtras(
        pinned = listOf("home.example:22:me|claude"),
        instances = listOf(BackupProfile("home.example:22:me|claude", "Bot Äö", "kurz", byteArrayOf(1, 2, 3))),
        me = BackupProfile("", "Ich", null, byteArrayOf(9)),
        bgGeneral = ChatBg(BgKind.SOLID, 0xFF112233.toInt(), 2, true, ClockTheme.COPPER),
        bgOwn = mapOf("home.example:22:me|claude" to ChatBg(BgKind.IMAGE)),
        bgImages = mapOf("bg_all.jpg" to byteArrayOf(5, 6, 7)),
        providers = listOf(BackupProvider(Purpose.SPEECH, Profile("p1", "Groq", ProviderType.OPENAI_COMPAT, "https://api.groq.com/openai/v1", "model-1", "voice-1"), true)),
        settings = mapOf("hc_lock.lock_app" to true, "hc_lock.lock_after" to "MIN_5", "hc.voice_dict_lang" to "de-DE"),
        vault = vault,
    )

    private fun apply(e: BackupExtras, pw: CharArray?, s: ExtrasSink) = kotlinx.coroutines.runBlocking { applyExtras(e, pw, s) }

    private fun data(e: BackupExtras) = BackupData("2026-12-17T10:00:00Z", emptyList(), emptyList(), emptyList(), extras = e)

    private fun failsWith(e: BackupError, block: () -> Unit) {
        try { block(); fail("expected $e") } catch (x: BackupException) { assertEquals(e, x.error) }
    }

    private fun assertSameExtras(a: BackupExtras, b: BackupExtras) {
        assertEquals(a.pinned, b.pinned)
        assertEquals(a.instances.map { listOf(it.key, it.name, it.description, it.picture?.toList()) }, b.instances.map { listOf(it.key, it.name, it.description, it.picture?.toList()) })
        assertEquals(listOf(a.me!!.name, a.me!!.picture!!.toList()), listOf(b.me!!.name, b.me!!.picture!!.toList()))
        assertEquals(a.bgGeneral, b.bgGeneral)
        assertEquals(a.bgOwn, b.bgOwn)
        assertEquals(a.bgImages.mapValues { it.value.toList() }, b.bgImages.mapValues { it.value.toList() })
        assertEquals(a.providers.map { listOf(it.purpose, it.profile, it.active) }, b.providers.map { listOf(it.purpose, it.profile, it.active) })
        assertEquals(a.settings, b.settings)
    }

    // --- round trip
    @Test fun everythingGoesThereAndBackInAPlainFile() {
        val sealed = VaultSeal.seal(content, vpw, fast)
        val back = Backup.decode(Backup.encode(data(extras(sealed)), null), null)
        assertSameExtras(extras(), back.extras)
        assertEquals(sealed.toString(), back.extras.vault.toString())
    }

    @Test fun everythingGoesThereAndBackInAnEncryptedFile() {
        val back = Backup.decode(Backup.encode(data(extras()), pw, fast), pw)
        assertSameExtras(extras(), back.extras)
        assertNull(back.extras.vault)
    }

    @Test fun theVersionIsSix() {
        assertEquals(6, JSONObject(String(Backup.encode(data(extras()), null))).getInt("version"))
    }

    @Test fun aFileOfTheVersionBeforeReadsAsWithoutExtras() {
        val plain5 = JSONObject().put("format", "hcbak").put("version", 5).put("encrypted", false)
            .put("data", JSONObject(String(Backup.encode(data(BackupExtras()), null))).getJSONObject("data").also { it.remove("extras") })
        val back = Backup.decode(plain5.toString().toByteArray(), null)
        assertTrue(back.extras.pinned.isEmpty() && back.extras.instances.isEmpty() && back.extras.me == null && back.extras.vault == null && back.extras.settings.isEmpty())
    }

    @Test fun anEncryptedFileOfTheVersionBeforeReadsToo() {
        val inner = JSONObject(String(Backup.encode(data(BackupExtras()), null))).getJSONObject("data").also { it.remove("extras") }
        val b64 = Base64.getEncoder()
        val salt = ByteArray(16) { it.toByte() }; val nonce = ByteArray(12) { (it + 1).toByte() }
        val key = Backup.deriveKey(pw, salt, fast)
        val sealed = Backup.gcm(javax.crypto.Cipher.ENCRYPT_MODE, key, nonce, Backup.aad(5, fast, b64.encodeToString(salt), b64.encodeToString(nonce)), inner.toString().toByteArray())
        val file = JSONObject().put("format", "hcbak").put("version", 5).put("encrypted", true)
            .put("kdf", JSONObject().put("alg", "argon2id").put("m", fast.memoryKiB).put("t", fast.iterations).put("p", fast.parallelism).put("salt", b64.encodeToString(salt)))
            .put("cipher", JSONObject().put("alg", "aes-256-gcm").put("nonce", b64.encodeToString(nonce))).put("data", b64.encodeToString(sealed))
        val back = Backup.decode(file.toString().toByteArray(), pw)
        assertEquals("2026-12-17T10:00:00Z", back.created)
        assertTrue(back.extras.pinned.isEmpty())
    }

    @Test fun aDamagedExtrasPartDoesNotSpoilTheRest() {
        val j = JSONObject(String(Backup.encode(data(extras()), null)))
        j.getJSONObject("data").getJSONObject("extras").put("pinned", "kaputt").put("providers", JSONObject())
        val back = Backup.decode(j.toString().toByteArray(), null)
        assertTrue(back.extras.pinned.isEmpty() && back.extras.providers.isEmpty())
        assertEquals("Bot Äö", back.extras.instances[0].name)
    }

    // --- the settings: a fixed list
    @Test fun unknownKeysAndWrongTypesAreDropped() {
        val o = JSONObject().put("hc_lock.lock_app", true).put("hc_lock.lock_after", true).put("hc.my_name", "x").put("other.key", 1).put("hc.voice_dict_lang", "en-US")
        assertEquals(mapOf("hc_lock.lock_app" to true, "hc.voice_dict_lang" to "en-US"), BackupSettings.clean(o))
    }

    // --- the sealed vault
    @Test fun theVaultBlockOpensWithItsPasswordOnly() {
        val b = VaultSeal.seal(content, vpw, fast)
        val back = VaultSeal.open(b, vpw)
        assertEquals(listOf("API_KEY", "für den Dienst", "wert-äöü-GEHEIM-123"), back.entries.map { listOf(it.name, it.note, it.value) }[0])
        assertEquals(content.serviceKeys, back.serviceKeys)
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { VaultSeal.open(b, "tresor-passwort-2".toCharArray()) }
    }

    @Test fun theVaultBlockShowsNothingInClearAndIsNewEachTime() {
        val a = VaultSeal.seal(content, vpw, fast).toString(); val b = VaultSeal.seal(content, vpw, fast).toString()
        assertFalse(a.contains("GEHEIM") || a.contains("API_KEY") || a.contains("Dienst"))
        assertNotEquals(a, b)
    }

    @Test fun oneChangedByteInTheVaultBlockIsDetected() {
        val b = JSONObject(VaultSeal.seal(content, vpw, fast).toString())
        val raw = Base64.getDecoder().decode(b.getString("data")); raw[raw.size / 2] = (raw[raw.size / 2].toInt() xor 1).toByte()
        b.put("data", Base64.getEncoder().encodeToString(raw))
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { VaultSeal.open(b, vpw) }
    }

    @Test fun aChangedCostSettingInTheVaultBlockIsDetected() {
        val b = JSONObject(VaultSeal.seal(content, vpw, fast).toString())
        b.getJSONObject("kdf").put("t", 2)
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { VaultSeal.open(b, vpw) }
    }

    @Test fun aWholeBackupFileIsNotAVaultBlock() {
        failsWith(BackupError.NOT_A_BACKUP) { VaultSeal.open(JSONObject(String(Backup.encode(data(BackupExtras()), pw, fast))), pw) }
        failsWith(BackupError.NOT_A_BACKUP) { VaultSeal.open(JSONObject(), pw) }
    }

    @Test fun theRealVaultCostIsHigherThanTheFileCostAndStillInsideWhatTheReaderAccepts() {
        assertTrue("memory", VaultSeal.KDF.memoryKiB > Kdf.DEFAULT.memoryKiB)
        assertTrue("passes", VaultSeal.KDF.iterations > Kdf.DEFAULT.iterations)
        assertTrue(VaultSeal.KDF.memoryKiB <= Kdf.MAX_MEMORY_KIB && VaultSeal.KDF.iterations <= Kdf.MAX_ITERATIONS)
        assertEquals(1, VaultSeal.open(VaultSeal.seal(content, vpw), vpw).entries.size) // with the real cost, once
    }

    // --- applying: all or nothing
    private class Sink : ExtrasSink {
        val calls = mutableListOf<String>()
        override fun pinned(keys: List<String>) { calls += "pinned" }
        override fun instances(list: List<BackupProfile>) { calls += "instances" }
        override fun me(p: BackupProfile) { calls += "me" }
        override fun backgrounds(general: ChatBg?, own: Map<String, ChatBg>, images: Map<String, ByteArray>) { calls += "backgrounds" }
        override fun providers(list: List<BackupProvider>) { calls += "providers" }
        override fun settings(values: Map<String, Any>) { calls += "settings" }
        override suspend fun vault(content: VaultContent): Int { calls += "vault"; return content.entries.size }
    }

    @Test fun withTheRightPasswordEverythingIsWritten() {
        val s = Sink()
        val r = apply(extras(VaultSeal.seal(content, vpw, fast)), vpw, s)
        assertEquals(setOf("pinned", "instances", "me", "backgrounds", "providers", "settings", "vault"), s.calls.toSet())
        assertEquals(1, r.vaultRestored); assertFalse(r.vaultLeftOut)
    }

    @Test fun aWrongVaultPasswordChangesNothing() {
        val s = Sink()
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { apply(extras(VaultSeal.seal(content, vpw, fast)), "falsch-falsch".toCharArray(), s) }
        assertEquals("nothing may be written", emptyList<String>(), s.calls)
    }

    @Test fun aChangedVaultBlockChangesNothing() {
        val b = JSONObject(VaultSeal.seal(content, vpw, fast).toString())
        val raw = Base64.getDecoder().decode(b.getString("data")); raw[0] = (raw[0].toInt() xor 1).toByte(); b.put("data", Base64.getEncoder().encodeToString(raw))
        val s = Sink()
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { apply(extras(b), vpw, s) }
        assertEquals(emptyList<String>(), s.calls)
    }

    @Test fun withoutAPasswordTheVaultIsLeftOutAndTheRestIsWritten() {
        for (none in listOf(null, CharArray(0))) {
            val s = Sink()
            val r = apply(extras(VaultSeal.seal(content, vpw, fast)), none, s)
            assertFalse("vault must stay out", "vault" in s.calls)
            assertTrue("pinned" in s.calls && "providers" in s.calls)
            assertEquals(-1, r.vaultRestored); assertTrue(r.vaultLeftOut)
        }
    }

    @Test fun aFileWithoutVaultNeedsNoPassword() {
        val s = Sink()
        val r = apply(extras(null), vpw, s)
        assertFalse("vault" in s.calls); assertEquals(-1, r.vaultRestored); assertFalse(r.vaultLeftOut)
    }

    @Test fun theBackupFileItselfNeverHoldsTheVaultInClear() {
        val file = String(Backup.encode(data(extras(VaultSeal.seal(content, vpw, fast))), null))
        assertFalse(file.contains("GEHEIM") || file.contains("wert-"))
    }

    @Test fun anImageTotalAboveTheLimitIsCutOffNotTheWholeBackup() {
        val imgs = linkedMapOf("a.jpg" to ByteArray(600), "b.jpg" to ByteArray(600), "c.jpg" to ByteArray(300))
        assertEquals(listOf("a.jpg", "c.jpg"), BackupSettings.capImages(imgs, 1000).keys.toList().let { if ("b.jpg" in it) emptyList() else it })
        assertArrayEquals(ByteArray(600), BackupSettings.capImages(imgs, 1000).getValue("a.jpg"))
    }

    @Test fun onlyTheFileNamesOfTheBackgroundsAreAccepted() {
        for (ok in listOf("bg_all.jpg", ChatBgStore.imageName(null), ChatBgStore.imageName("home.example:22:me|claude"))) assertTrue(ok, BackupSettings.isImageName(ok))
        for (bad in listOf("../servers.json", "bg_all.jpg/../x", "keys.json", "bg_.jpg", "bg_ABCDEF0123456789.jpg", "/data/bg_all.jpg", "bg_all.jpg.sh")) assertFalse(bad, BackupSettings.isImageName(bad))
    }

    @Test fun theSettingsOfThisVersionAreListed() {
        val o = JSONObject().put("hc.voice_rate", "1.5").put("hc.display_theme_choice", "DARK").put("hc.display_hide_preview", "1").put("hc.display_terminal_font", "18.0").put("hc.display_other", "x")
        assertEquals(mapOf("hc.voice_rate" to "1.5", "hc.display_theme_choice" to "DARK", "hc.display_hide_preview" to "1", "hc.display_terminal_font" to "18.0"), BackupSettings.clean(o))
    }

    @Test fun theSettingsAreTakenFromThePreferencesByTheirListedNames() {
        val files = mapOf("hc" to mapOf("voice_rate" to "1.25", "display_theme_choice" to "LIGHT", "my_name" to "Phone", "voice_offline" to true), "hc_lock" to mapOf("lock_app" to true, "lock_asked" to true))
        assertEquals(mapOf("hc.voice_rate" to "1.25", "hc.display_theme_choice" to "LIGHT", "hc.voice_offline" to true, "hc_lock.lock_app" to true), BackupSettings.collect { files[it].orEmpty() })
    }
}
