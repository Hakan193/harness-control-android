package io.harnesscontrol.app.vault

import io.harnesscontrol.app.chat.AesGcmBox
import io.harnesscontrol.app.chat.BoxException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import javax.crypto.KeyGenerator

class VaultStoreTest {
    private val fake = "FAKE-sk-ant-" + "Qx7".repeat(12) + "-NICHT-ECHT"
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    /** Software stand-in for the Keystore key; [allow] plays the fingerprint. */
    private class Soft(key: javax.crypto.SecretKey) : VaultCrypto {
        val box = AesGcmBox { key }
        var allow = true
        var asked = 0
        override suspend fun seal(plain: ByteArray, aad: ByteArray): ByteArray? { asked++; return if (allow) box.seal(plain, aad) else null }
        override suspend fun open(sealed: ByteArray, aad: ByteArray): ByteArray? { asked++; return if (allow) box.open(sealed, aad) else null }
    }

    private fun file() = File.createTempFile("vault", ".json").also { it.deleteOnExit() }

    @Test fun theValueIsNotOnDiskInTheClear() = runBlocking {
        val f = file(); val s = VaultStore(f, Soft(key)) { 1000 }
        s.add("STRIPE_KEY", "payments", fake)
        val disk = f.readText()
        assertFalse("plain text on disk", disk.contains(fake) || disk.contains("Qx7Qx7"))
        assertTrue(disk.contains("STRIPE_KEY") && disk.contains("payments"))
        assertEquals(fake, s.reveal(s.entries.single().id))
    }

    @Test fun entriesSurviveARestart() = runBlocking {
        val f = file(); val c = Soft(key)
        VaultStore(f, c) { 5 }.add("A", "", "1")
        val again = VaultStore(f, c) { 6 }
        assertEquals(listOf("A"), again.entries.map { it.name }); assertEquals("1", again.reveal(again.entries.single().id))
    }

    @Test fun everyReleaseAsksTheFingerprintAndNoIsNo() = runBlocking {
        val c = Soft(key); val s = VaultStore(file(), c) { 1 }
        s.add("A", "", "1"); val id = s.entries.single().id
        val before = c.asked
        s.reveal(id); s.reveal(id)
        assertEquals("each release asks again", before + 2, c.asked)
        c.allow = false
        assertNull(s.reveal(id))
        assertNull(s.add("B", "", "2")); assertEquals(1, s.entries.size)
    }

    @Test fun aSwappedCipherTextIsDetected() = runBlocking {
        val f = file(); val c = Soft(key); val s = VaultStore(f, c) { 1 }
        s.add("A", "", "alpha"); s.add("B", "", "beta")
        val j = org.json.JSONObject(f.readText()); val arr = j.getJSONArray("entries")
        val a = arr.getJSONObject(0); val b = arr.getJSONObject(1); val t = a.getString("c"); a.put("c", b.getString("c")); b.put("c", t)
        f.writeText(j.toString())
        val re = VaultStore(f, c) { 1 }
        try { re.reveal(re.entries[0].id); fail("a cipher text moved to another entry was accepted") } catch (_: VaultException) {}
    }

    @Test fun theSameNameReplacesAndDeleteIsFinal() = runBlocking {
        val f = file(); val s = VaultStore(f, Soft(key)) { 1 }
        s.add("A", "one", "1"); s.add("A", "two", "2")
        assertEquals(1, s.entries.size); assertEquals("two", s.entries.single().note); assertEquals("2", s.reveal(s.entries.single().id))
        s.delete(s.entries.single().id)
        assertTrue(s.entries.isEmpty()); assertFalse(f.readText().contains("\"A\""))
    }

    @Test fun badNamesAreRefused() = runBlocking {
        val s = VaultStore(file(), Soft(key)) { 1 }
        for (n in listOf("", "A B", "1A", "A=1")) try { s.add(n, "", "v"); fail(n) } catch (_: VaultException) {}
        try { s.add("OK", "", ""); fail("empty") } catch (_: VaultException) {}
        Unit
    }

    @Test fun aDamagedFileReadsAsEmptyAndTheNextWriteStillWorks() = runBlocking {
        val f = file(); f.writeText("{ not json")
        val s = VaultStore(f, Soft(key)) { 1 }
        assertTrue(s.entries.isEmpty()); s.add("A", "", "1"); assertEquals(1, VaultStore(f, Soft(key)) { 1 }.entries.size)
    }

    @Test fun nothingBreaksOnTheWayThatPrintsTheValue() = runBlocking {
        val out = java.io.ByteArrayOutputStream(); val old = System.out; val olderr = System.err
        System.setOut(java.io.PrintStream(out)); System.setErr(java.io.PrintStream(out))
        try {
            val s = VaultStore(file(), Soft(key)) { 1 }; s.add("A", "", fake); s.reveal(s.entries.single().id)
            try { s.add("A B", "", fake) } catch (e: VaultException) { assertFalse((e.message ?: "").contains(fake)) }
            assertFalse(s.entries.single().toString().contains(fake))
        } finally { System.setOut(old); System.setErr(olderr) }
        assertFalse("printed: $out", out.toString().contains(fake))
    }
}
