package io.harnesscontrol.app.core

import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class HostKeyPolicyTest {
    @get:Rule val tmp = TemporaryFolder()

    private val keyA = PublicKey("ssh-ed25519", byteArrayOf(1, 2, 3, 4))
    private val keyB = PublicKey("ssh-ed25519", byteArrayOf(9, 9, 9, 9))
    private val rsa = PublicKey("ssh-rsa", byteArrayOf(5, 5, 5))
    private fun known(file: File = File(tmp.root, "known.json")) = KnownHosts(file)
    private fun fp(k: PublicKey) = KeyFingerprint.sha256(k.encoded)

    private class Asker(val answer: Boolean) {
        val asked = mutableListOf<HostKeyQuestion>()
        suspend fun ask(q: HostKeyQuestion): Boolean { asked += q; return answer }
    }

    private fun policy(h: KnownHosts, a: Asker) = HostKeyPolicy(h, "srv", 22, a::ask)

    @Test fun checkLogic() {
        val a = KnownKey("ssh-ed25519", "SHA256:a")
        assertEquals(HostKeyStatus.NEW, checkHostKey(emptyList(), a))
        assertEquals(HostKeyStatus.KNOWN, checkHostKey(listOf(a), a))
        assertEquals(HostKeyStatus.CHANGED, checkHostKey(listOf(a), KnownKey("ssh-ed25519", "SHA256:b")))
        assertEquals(HostKeyStatus.CHANGED, checkHostKey(listOf(a), KnownKey("ssh-rsa", "SHA256:a")))
    }

    @Test fun newKeyIsAskedAndRememberedAcrossRestart() = runBlocking {
        val file = File(tmp.root, "k.json")
        val asker = Asker(true)
        assertTrue(policy(known(file), asker).verify(keyA))
        assertEquals(1, asker.asked.size)
        assertTrue(asker.asked[0] is HostKeyQuestion.First)
        // "restart": new KnownHosts object from the same file -> same key is known, no question
        val second = Asker(false)
        assertTrue(policy(known(file), second).verify(keyA))
        assertEquals(0, second.asked.size)
    }

    @Test fun refusedNewKeyIsNotRemembered() = runBlocking {
        val h = known()
        assertFalse(policy(h, Asker(false)).verify(keyA))
        assertTrue(h.entries("srv", 22).isEmpty())
    }

    @Test fun changedKeyWarnsAndRefusalKeepsOldKey() = runBlocking {
        val h = known()
        policy(h, Asker(true)).verify(keyA)
        val asker = Asker(false)
        assertFalse(policy(h, asker).verify(keyB))
        val q = asker.asked.single() as HostKeyQuestion.Changed
        assertEquals(fp(keyA), q.known.single().fingerprint)
        assertEquals(fp(keyB), q.offered.fingerprint)
        assertEquals(listOf(KnownKey("ssh-ed25519", fp(keyA))), h.entries("srv", 22))
        // and the old key still gets in without a question
        assertTrue(policy(h, Asker(false)).verify(keyA))
    }

    @Test fun changedKeyAcceptedReplacesOld() = runBlocking {
        val h = known()
        policy(h, Asker(true)).verify(keyA)
        assertTrue(policy(h, Asker(true)).verify(keyB))
        assertEquals(listOf(KnownKey("ssh-ed25519", fp(keyB))), h.entries("srv", 22))
        val again = Asker(false)
        assertFalse(policy(h, again).verify(keyA)) // the old key is now the strange one
        assertEquals(1, again.asked.size)
    }

    @Test fun otherKeyTypeForKnownServerIsAlsoAWarning() = runBlocking {
        val h = known()
        policy(h, Asker(true)).verify(keyA)
        val asker = Asker(false)
        assertFalse(policy(h, asker).verify(rsa))
        assertTrue(asker.asked.single() is HostKeyQuestion.Changed)
    }

    @Test fun keysAreKeptPerServerAndPort() = runBlocking<Unit> {
        val h = known()
        HostKeyPolicy(h, "srv", 22) { true }.verify(keyA)
        val asker = Asker(false)
        HostKeyPolicy(h, "srv", 2222) { asker.ask(it) }.verify(keyA)
        assertTrue(asker.asked.single() is HostKeyQuestion.First)
        HostKeyPolicy(h, "SRV", 22) { error("must be known: host names are case-insensitive") }.verify(keyA)
    }

    @Test fun damagedFileReadsAsNothingKnown() {
        val f = File(tmp.root, "bad.json").apply { writeText("{{{ not json") }
        assertTrue(known(f).entries("srv", 22).isEmpty())
    }
}
