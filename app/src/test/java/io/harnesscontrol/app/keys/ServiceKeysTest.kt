package io.harnesscontrol.app.keys

import io.harnesscontrol.app.chat.AesGcmBox
import java.io.File
import javax.crypto.KeyGenerator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapStore : TextStore {
    val m = LinkedHashMap<String, String>()
    override fun get(name: String) = m[name]
    override fun put(name: String, value: String) { m[name] = value }
    override fun remove(name: String) { m.remove(name) }
}

class ServiceKeysTest {
    private val aes = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val store = MapStore()
    private val keys = ServiceKeys(AesGcmBox { aes }, store)
    private val secret = "gsk_TEST_not_a_real_key_0123456789"

    @Test fun aSavedKeyComesBackAndIsNeverStoredAsPlainText() {
        keys.save("dictation:p1", secret)
        assertEquals(secret, keys.load("dictation:p1")); assertTrue(keys.has("dictation:p1"))
        assertTrue("something was written", store.m.isNotEmpty())
        for ((k, v) in store.m) { assertFalse("name $k", k.contains(secret)); assertFalse("value of $k", v.contains(secret)); assertFalse(String(java.util.Base64.getDecoder().decode(v), Charsets.ISO_8859_1).contains(secret)) }
    }

    @Test fun anUnknownKeyIsNull() { assertNull(keys.load("dictation:none")); assertFalse(keys.has("dictation:none")) }

    @Test fun deletingRemovesIt() { keys.save("a", secret); keys.delete("a"); assertNull(keys.load("a")); assertTrue(store.m.isEmpty()) }

    @Test fun aSealedKeyMovedToAnotherNameDoesNotOpen() {
        keys.save("speech:p1", secret)
        store.m["speech:p2"] = store.m.getValue(keyOf("speech:p1"))
        assertNull(keys.load("speech:p2"))
    }

    @Test fun aChangedValueDoesNotOpenAndIsNotAnError() {
        keys.save("a", secret)
        val k = keyOf("a"); val v = store.m.getValue(k)
        store.m[k] = v.dropLast(4) + (if (v.takeLast(4) == "AAAA") "BBBB" else "AAAA")
        assertNull(keys.load("a"))
        store.m[k] = "not base64 !!"
        assertNull(keys.load("a"))
    }

    @Test fun twoSavesOfTheSameKeyLookDifferent() {
        keys.save("a", secret); val one = store.m.values.single()
        keys.save("a", secret); assertTrue(one != store.m.values.single())
    }

    /** The store may keep names under a prefix; the only entry is the one of [name]. */
    private fun keyOf(name: String) = store.m.keys.first { it.endsWith(name) }

    // --- never in a backup
    private val root = generateSequence(File("").absoluteFile) { it.parentFile }.first { File(it, "src/main/AndroidManifest.xml").exists() }

    @Test fun theAppAllowsNoBackupAndNoDeviceTransferOfPreferences() {
        val manifest = File(root, "src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android:allowBackup=\"false\""))
        val rules = File(root, "src/main/res/xml/data_extraction_rules.xml").readText()
        for (section in listOf("cloud-backup", "device-transfer")) {
            val body = rules.substringAfter("<$section>").substringBefore("</$section>")
            assertTrue("$section excludes sharedpref", body.contains("<exclude domain=\"sharedpref\""))
        }
    }

    @Test fun theOwnBackupFileNeverHandsOutProviderKeys() {
        val backup = File(root, "src/main/java/io/harnesscontrol/app/core/Backup.kt").readText()
        assertFalse(backup.contains("ServiceKeys")); assertFalse(backup.contains("hc_service_keys"))
    }
}
