package io.harnesscontrol.app.core

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

class BackupTest {
    private val fast = Kdf(memoryKiB = 64, iterations = 1, parallelism = 1) // real parameters are tested once, below
    private val pw = "correct horse battery".toCharArray()
    private val secret = "-----BEGIN OPENSSH PRIVATE KEY-----\nPRIVATE-MARKER-1234\n-----END OPENSSH PRIVATE KEY-----\n"

    private val servers = listOf(
        Server("s1", "Home", "home.example", 22, "me", "k1", tmux = true, offerKey = false, altHost = "road.example", altPort = 22022),
        Server("s2", "Büro äöü", "192.0.2.7", 2222, "root", null, tmux = false, offerKey = true),
    )
    private val keys = listOf(
        BackupKey("k1", "laptop", "ssh-ed25519 AAAAC3Nza1 laptop", needsPassphrase = true, privateText = secret),
        BackupKey("k2", "phone", "ecdsa-sha2-nistp256 AAAAE2Vj2 phone", needsPassphrase = false, privateText = null), // Keystore key: cannot leave the phone
    )
    private val hosts = listOf(BackupHost("home.example:22", listOf(KnownKey("ssh-ed25519", "SHA256:abc"), KnownKey("ssh-rsa", "SHA256:def"))))
    private val data = BackupData("2026-12-13T10:00:00Z", servers, keys, hosts)

    private fun assertSame(a: BackupData, b: BackupData) {
        assertEquals(a.created, b.created)
        assertEquals(a.servers, b.servers) // data class: every field
        assertEquals(a.keys.map { listOf(it.id, it.label, it.publicLine, it.needsPassphrase, it.privateText) }, b.keys.map { listOf(it.id, it.label, it.publicLine, it.needsPassphrase, it.privateText) })
        assertEquals(a.hosts.map { it.server to it.keys }, b.hosts.map { it.server to it.keys })
    }

    private fun failsWith(e: BackupError, block: () -> Unit) {
        try { block(); fail("expected $e") } catch (x: BackupException) { assertEquals(e, x.error) }
    }

    // --- round trip
    @Test fun encryptedRoundTripKeepsEveryField() = assertSame(data, Backup.decode(Backup.encode(data, pw, fast), pw))

    @Test fun roundTripWithTheRealKeyDerivationSettings() = assertSame(data, Backup.decode(Backup.encode(data, pw), pw))

    @Test fun plainExportHasNoSecretsAndReadsBackWithoutAPassword() {
        val plain = data.let { BackupData(it.created, it.servers, it.keys.map { k -> BackupKey(k.id, k.label, k.publicLine, k.needsPassphrase, null) }, it.hosts) }
        val bytes = Backup.encode(plain, null)
        assertFalse(Backup.isEncrypted(bytes))
        assertFalse(String(bytes).contains("PRIVATE-MARKER"))
        assertSame(plain, Backup.decode(bytes, null))
    }

    @Test fun secretsNeverGoOutWithoutAPassword() = failsWith(BackupError.SECRETS_NEED_PASSWORD) { Backup.encode(data, null) }

    @Test fun anEmptyPasswordIsNoPassword() = failsWith(BackupError.SECRETS_NEED_PASSWORD) { Backup.encode(data, CharArray(0)) }

    // --- the file itself
    @Test fun fileIsJsonWithAVersionAndNothingReadableInside() {
        val bytes = Backup.encode(data, pw, fast)
        val j = JSONObject(String(bytes))
        assertEquals("hcbak", j.getString("format"))
        assertEquals(6, j.getInt("version"))
        assertTrue(Backup.isEncrypted(bytes))
        val text = String(bytes)
        for (leak in listOf("PRIVATE-MARKER", "home.example", "road.example", "Büro", "192.0.2.7", "SHA256:abc", "laptop")) assertFalse("leaks $leak", text.contains(leak))
        assertEquals("argon2id", j.getJSONObject("kdf").getString("alg"))
        assertEquals("aes-256-gcm", j.getJSONObject("cipher").getString("alg"))
    }

    @Test fun everyExportUsesNewSaltAndNonce() {
        val a = JSONObject(String(Backup.encode(data, pw, fast)))
        val b = JSONObject(String(Backup.encode(data, pw, fast)))
        assertNotEquals(a.getJSONObject("kdf").getString("salt"), b.getJSONObject("kdf").getString("salt"))
        assertNotEquals(a.getJSONObject("cipher").getString("nonce"), b.getJSONObject("cipher").getString("nonce"))
        assertNotEquals(a.getString("data"), b.getString("data"))
    }

    // --- wrong password, damaged or changed file
    @Test fun wrongPasswordFails() = failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { Backup.decode(Backup.encode(data, pw, fast), "wrong".toCharArray()) }

    @Test fun passwordThatDiffersByOneCharacterFails() = failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { Backup.decode(Backup.encode(data, pw, fast), "correct horse battery ".toCharArray()) }

    @Test fun missingPasswordIsReportedAsSuch() = failsWith(BackupError.NEEDS_PASSWORD) { Backup.decode(Backup.encode(data, pw, fast), null) }

    @Test fun aFlippedByteInTheEncryptedDataFails() {
        val j = JSONObject(String(Backup.encode(data, pw, fast)))
        val raw = Base64.getDecoder().decode(j.getString("data"))
        raw[raw.size / 2] = (raw[raw.size / 2].toInt() xor 1).toByte()
        j.put("data", Base64.getEncoder().encodeToString(raw))
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { Backup.decode(j.toString().toByteArray(), pw) }
    }

    @Test fun aChangedHeaderFailsEvenIfTheDataIsUntouched() {
        // version, key derivation settings and nonce are part of what is authenticated
        for (edit in listOf<(JSONObject) -> Unit>(
            { it.getJSONObject("kdf").put("t", 2) },
            { it.getJSONObject("kdf").put("m", 128) },
            { it.getJSONObject("kdf").put("salt", Base64.getEncoder().encodeToString(ByteArray(16))) },
            { it.getJSONObject("cipher").put("nonce", Base64.getEncoder().encodeToString(ByteArray(12))) },
        )) {
            val j = JSONObject(String(Backup.encode(data, pw, fast)))
            edit(j)
            failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { Backup.decode(j.toString().toByteArray(), pw) }
        }
    }

    @Test fun aChangedVersionNumberFailsTheAuthentication() {
        // the version in the file is read by the decoder and authenticated with the data: it cannot be rewritten to steer the reader
        val j = JSONObject(String(Backup.encode(data, pw, fast))).put("version", 0)
        failsWith(BackupError.WRONG_PASSWORD_OR_DAMAGED) { Backup.decode(j.toString().toByteArray(), pw) }
    }

    @Test fun truncatedOrForeignFilesAreNotBackups() {
        val ok = Backup.encode(data, pw, fast)
        failsWith(BackupError.NOT_A_BACKUP) { Backup.decode(ok.copyOf(ok.size / 2), pw) }
        failsWith(BackupError.NOT_A_BACKUP) { Backup.decode("hello".toByteArray(), pw) }
        failsWith(BackupError.NOT_A_BACKUP) { Backup.decode("{}".toByteArray(), null) }
        failsWith(BackupError.NOT_A_BACKUP) { Backup.decode(ByteArray(0), null) }
    }

    @Test fun aNewerFileVersionIsRefusedNotMisread() {
        val j = JSONObject(String(Backup.encode(data, pw, fast))).put("version", 7)
        failsWith(BackupError.UNSUPPORTED_VERSION) { Backup.decode(j.toString().toByteArray(), pw) }
    }

    @Test fun absurdKeyDerivationSettingsAreRefusedBeforeAnyWork() {
        val j = JSONObject(String(Backup.encode(data, pw, fast)))
        j.getJSONObject("kdf").put("m", 4_000_000)
        failsWith(BackupError.NOT_A_BACKUP) { Backup.decode(j.toString().toByteArray(), pw) }
    }

    // --- duplicates and the import plan
    private val existing = listOf(Server("e1", "Mine", "HOME.example", 22, "me", null))

    @Test fun duplicateIsHostPortUserIgnoringCaseOfTheHost() {
        val plan = planImport(data, existing, emptyMap())
        assertEquals(listOf("s2"), plan.newServers.map { it.id })
        assertEquals(listOf("e1" to "s1"), plan.duplicates.map { it.first.id to it.second.id })
    }

    @Test fun anotherPortOrAnotherUserIsNotADuplicate() {
        val other = listOf(Server("x", "a", "home.example", 2222, "me", null), Server("y", "b", "home.example", 22, "you", null))
        assertTrue(planImport(data, other, emptyMap()).duplicates.isEmpty())
    }

    @Test fun skipKeepsTheExistingEntryUntouched() {
        val plan = planImport(data, existing, emptyMap())
        var n = 0
        val out = applyImport(plan, DuplicateMode.SKIP, existing, emptyMap()) { "new-${++n}" }
        assertEquals(existing[0], out[0]) // untouched, including name "Mine"
        assertEquals(listOf("e1", "new-1"), out.map { it.id })
        assertEquals("Büro äöü", out[1].name)
    }

    @Test fun mergeUpdatesTheExistingEntryKeepsItsIdAndTakesTheMappedKey() {
        val plan = planImport(data, existing, emptyMap())
        val out = applyImport(plan, DuplicateMode.MERGE, existing, mapOf("k1" to "local-key")) { "n" }
        val merged = out.first { it.id == "e1" }
        assertEquals("Home", merged.name) // name, tmux and second address come from the backup
        assertEquals("road.example", merged.altHost)
        assertEquals(22022, merged.altPort)
        assertEquals(false, merged.offerKey)
        assertEquals("local-key", merged.keyId)
        assertEquals(2, out.size)
    }

    @Test fun mergeDoesNotReplaceAKeyTheExistingEntryAlreadyHas() {
        val withKey = listOf(existing[0].copy(keyId = "mine"))
        val out = applyImport(planImport(data, withKey, emptyMap()), DuplicateMode.MERGE, withKey, mapOf("k1" to "other")) { "n" }
        assertEquals("mine", out.first { it.id == "e1" }.keyId)
    }

    @Test fun newServersGetFreshIdsAndTheirKeysAreMappedOrDropped() {
        val plan = planImport(data, emptyList(), emptyMap())
        var n = 0
        val out = applyImport(plan, DuplicateMode.SKIP, emptyList(), mapOf("k1" to "local-1")) { "id${++n}" }
        assertEquals(listOf("id1", "id2"), out.map { it.id })
        assertEquals("local-1", out[0].keyId)
        assertEquals(null, out[1].keyId)
        assertEquals(servers.map { it.copy(id = "", keyId = null) }, out.map { it.copy(id = "", keyId = null) }) // every other field identical
    }

    @Test fun aServerWhoseKeyCannotTravelGetsPasswordLoginInstead() {
        val out = applyImport(planImport(data, emptyList(), emptyMap()), DuplicateMode.SKIP, emptyList(), emptyMap()) { "i" }
        assertEquals(null, out[0].keyId) // k1 was not imported (no mapping)
    }

    @Test fun keysAlreadyOnThePhoneAreRecognisedByTheirPublicPart() {
        val plan = planImport(data, emptyList(), mapOf("ssh-ed25519 AAAAC3Nza1" to "local-7"))
        assertEquals(mapOf("k1" to "local-7"), plan.knownKeys)
        assertEquals(emptyList<String>(), plan.newKeys.map { it.id })
        assertEquals(1, plan.lostKeys) // k2 is a Keystore key without private text
    }

    @Test fun theCountsForThePreviewAddUp() {
        val plan = planImport(data, existing, emptyMap())
        assertEquals(1, plan.newServers.size)
        assertEquals(1, plan.duplicates.size)
        assertEquals(1, plan.newKeys.size) // k1 has private text
        assertEquals(1, plan.lostKeys) // k2 cannot travel
    }

    @Test fun mergeTakesTheBypassChoiceOfTheBackupAndSkipDoesNot() {
        val incoming = BackupData("2026-12-13T10:00:00Z", servers.map { it.copy(bypassAuto = true) }, keys, hosts)
        val plan = planImport(incoming, existing, emptyMap())
        assertFalse(existing[0].bypassAuto)
        assertTrue(applyImport(plan, DuplicateMode.MERGE, existing, emptyMap()) { "n" }.first { it.id == "e1" }.bypassAuto)
        assertFalse(applyImport(plan, DuplicateMode.SKIP, existing, emptyMap()) { "n" }.first { it.id == "e1" }.bypassAuto)
    }
}
