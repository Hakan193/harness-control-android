package io.harnesscontrol.app.voice.auto

import io.harnesscontrol.app.voice.VoiceLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class WakeModelsTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val b = ByteArrayOutputStream()
        ZipOutputStream(b).use { z -> for ((n, c) in entries) { z.putNextEntry(ZipEntry(n)); z.write(c.toByteArray()); z.closeEntry() } }
        return b.toByteArray()
    }
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun models(root: File, data: ByteArray, sha: String = sha(data)) = WakeModels(root, mapOf(VoiceLang.DE to WakeModel("https://example.invalid/m.zip", sha, "m", 1))) { ByteArrayInputStream(data) }

    @Test fun aGoodModelIsUnpackedIntoItsFolderWithoutTheTopFolder() {
        val z = zip("m/am/final.mdl" to "MODEL", "m/conf/mfcc.conf" to "conf")
        val root = File(tmp.root, "models"); val m = models(root, z)
        assertNull(m.dir(VoiceLang.DE)); assertEquals(ModelResult.OK, m.install(VoiceLang.DE))
        assertEquals("MODEL", File(m.dir(VoiceLang.DE)!!, "am/final.mdl").readText()); assertEquals("conf", File(m.dir(VoiceLang.DE)!!, "conf/mfcc.conf").readText())
        assertEquals(listOf("vosk-de"), root.list()!!.toList()) // no temporary leftovers
    }

    @Test fun aWrongChecksumInstallsNothing() {
        val z = zip("m/am/final.mdl" to "MODEL"); val root = File(tmp.root, "models")
        assertEquals(ModelResult.CHECKSUM, models(root, z, sha = "0".repeat(64)).install(VoiceLang.DE)); assertNull(models(root, z).dir(VoiceLang.DE)); assertEquals(emptyList<String>(), root.list()!!.toList())
    }

    @Test fun aNameThatLeadsOutOfTheFolderIsRefusedAndNothingIsWrittenOutside() {
        val z = zip("m/am/final.mdl" to "MODEL", "m/../../evil.txt" to "x"); val root = File(tmp.root, "a/models")
        assertEquals(ModelResult.BROKEN, models(root, z).install(VoiceLang.DE)); assertFalse(File(tmp.root, "a/evil.txt").exists()); assertFalse(File(tmp.root, "evil.txt").exists()); assertNull(models(root, z).dir(VoiceLang.DE))
    }

    @Test fun aZipWithoutTheAcousticModelIsBroken() { val z = zip("m/readme" to "x"); assertEquals(ModelResult.BROKEN, models(File(tmp.root, "m"), z).install(VoiceLang.DE)) }

    @Test fun aDownloadThatBreaksIsANetworkProblemAndLeavesTheOldModel() {
        val z = zip("m/am/final.mdl" to "OLD"); val root = File(tmp.root, "models"); assertEquals(ModelResult.OK, models(root, z).install(VoiceLang.DE))
        val broken = WakeModels(root, mapOf(VoiceLang.DE to WakeModel("https://example.invalid/m.zip", sha(z), "m", 1))) { throw IOException("offline") }
        assertEquals(ModelResult.NETWORK, broken.install(VoiceLang.DE)); assertEquals("OLD", File(broken.dir(VoiceLang.DE)!!, "am/final.mdl").readText())
    }

    @Test fun aLanguageWithoutAModelIsBroken() { assertEquals(ModelResult.BROKEN, models(File(tmp.root, "m"), zip()).install(VoiceLang.EN)) }

    @Test fun theBuiltInCatalogPinsHttpsAndAChecksumForBothLanguages() {
        for (l in VoiceLang.entries) { val m = WAKE_MODELS.getValue(l); assertTrue(m.url.startsWith("https://")); assertEquals(64, m.sha256.length); assertNotNull(m.top) }
    }
}
