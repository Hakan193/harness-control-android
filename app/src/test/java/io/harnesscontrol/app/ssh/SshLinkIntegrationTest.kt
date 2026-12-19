package io.harnesscontrol.app.ssh

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SshSigning
import java.security.Signature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import io.harnesscontrol.app.core.HostKeyPolicy
import io.harnesscontrol.app.core.HostKeyQuestion
import io.harnesscontrol.app.core.KnownHosts
import io.harnesscontrol.app.core.KnownKey
import java.io.File

/**
 * Real connection against a throwaway server. Skipped unless HC_TEST_HOST, HC_TEST_PORT,
 * HC_TEST_USER, HC_TEST_PW and HC_TEST_KEYDIR are set in the environment.
 */
class SshLinkIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val user = System.getenv("HC_TEST_USER").orEmpty()
    private val pw = System.getenv("HC_TEST_PW").orEmpty()
    private val keyDir = System.getenv("HC_TEST_KEYDIR")?.let(::File)

    private class Recording(val accept: Boolean = true) : HostKeyVerifier {
        var seen: PublicKey? = null
        override suspend fun verify(key: PublicKey): Boolean {
            seen = key
            return accept
        }
    }

    @Before fun requireServer() = assumeTrue("no test server configured", host != null && keyDir != null)

    private suspend fun open(auth: Auth, v: HostKeyVerifier = Recording()) = SshLink.open(host!!, port, user, auth, v)

    private suspend fun readUntil(link: SshLink, marker: String): String = withTimeout(15_000) {
        val sb = StringBuilder()
        while (!sb.contains(marker)) sb.append(String(link.output.receive(), Charsets.UTF_8))
        sb.toString()
    }

    private fun key(name: String) = File(keyDir!!, name).readText()

    @Test fun passwordLoginShellAndEd25519HostKey() = runBlocking {
        val v = Recording()
        val r = open(Auth.Password(pw), v)
        assertTrue("got ${r::class.simpleName} ${(r as? OpenResult.AuthFailed)?.methods} ${(r as? OpenResult.Failed)?.detail}", r is OpenResult.Ok)
        val link = (r as OpenResult.Ok).link
        assertEquals("ssh-ed25519", v.seen!!.type)
        link.write("echo mark-\$((6*7))\n".toByteArray())
        assertTrue(readUntil(link, "mark-42").contains("mark-42"))
        link.close()
    }

    /** Emulator: the welcome text was cut off because the server was told 80x24 and the screen was narrower. */
    @Test fun serverSeesTheRequestedTerminalSize() = runBlocking {
        val r = SshLink.open(host!!, port, user, Auth.Password(pw), Recording(), cols = 57, rows = 31)
        val link = (r as OpenResult.Ok).link
        link.write("echo size-[$(stty size)]\n".toByteArray())
        assertTrue(readUntil(link, "size-[31 57]").contains("size-[31 57]"))
        link.close()
    }

    /** tmux: the second connection to the same named session shows what the first one left there. */
    @Test fun tmuxAttachesToTheSameSessionAfterTheConnectionIsGone() = runBlocking {
        val name = "hcit${System.nanoTime() % 100000}"
        val first = (SshLink.open(host!!, port, user, Auth.Password(pw), Recording(), tmuxSession = name) as OpenResult.Ok)
        assertTrue(!first.tmuxMissing)
        first.link.write("echo remembered-\$((6*7))\n".toByteArray())
        readUntil(first.link, "remembered-42")
        first.link.close() // the connection is gone, tmux keeps the session
        try {
            val second = (SshLink.open(host!!, port, user, Auth.Password(pw), Recording(), tmuxSession = name) as OpenResult.Ok)
            val screen = readUntil(second.link, "remembered-42")
            assertTrue(screen.contains("remembered-42"))
            // exactly one session of that name, not a new one per connect
            assertEquals("1", second.link.exec("tmux ls | grep -c '^$name:'")!!.output.trim())
            second.link.close()
        } finally {
            val c = (SshLink.open(host!!, port, user, Auth.Password(pw), Recording()) as OpenResult.Ok).link
            c.exec("tmux kill-session -t $name")
            c.close()
        }
    }

    /** No tmux on the server: a plain shell and a flag for the hint, not "command not found" and a closed session. */
    @Test fun missingTmuxGivesAPlainShellAndTheFlag() = runBlocking {
        val r = (SshLink.open(host!!, port, user, Auth.Password(pw), Recording(), tmuxSession = "x", tmuxBinary = "tmux-not-installed-xyz") as OpenResult.Ok)
        assertTrue(r.tmuxMissing)
        r.link.write("echo plain-\$((6*7))\n".toByteArray())
        assertTrue(readUntil(r.link, "plain-42").contains("plain-42"))
        r.link.close()
    }

    @Test fun execReturnsExitCodeAndOutput() = runBlocking {
        val link = (open(Auth.Password(pw)) as OpenResult.Ok).link
        val ok = link.exec("echo hi; exit 3")!!
        assertEquals(3L, ok.exitCode)
        assertEquals("hi", ok.output.trim())
        link.close()
    }

    /** Field report: right after login the title said "connection ended" although the shell was alive. The channel must stay open and answer for as long as the shell lives. */
    @Test fun theShellStaysOpenAndAnswersWhileItLives() = runBlocking {
        val link = (open(Auth.Password(pw)) as OpenResult.Ok).link
        kotlinx.coroutines.delay(4_000) // idle after login, as on the phone
        assertTrue(link.isOpen)
        assertTrue(link.output.isClosedForReceive.not())
        assertTrue(link.alive())
        link.write("echo still-\$((6*7))\n".toByteArray())
        assertTrue(readUntil(link, "still-42").contains("still-42"))
        assertTrue(!link.endedByServer()) // no exit status: the shell is running
        link.close()
    }

    /** A shell the server ended by itself (exit, detach) must not be mistaken for a dropped connection. */
    @Test fun endedByServerIsTrueAfterExitAndFalseAfterALocalClose() = runBlocking {
        val a = (open(Auth.Password(pw)) as OpenResult.Ok).link
        a.write("exit\n".toByteArray())
        for (c in a.output) { /* drain until closed */ }
        assertTrue(a.endedByServer())
        val b = (open(Auth.Password(pw)) as OpenResult.Ok).link
        b.close()
        assertTrue(!b.endedByServer())
        Unit
    }

    /** Found in the emulator: reading the fingerprint dialog for longer than the connect timeout aborted the login. */
    @Test fun timeSpentAskingTheUserDoesNotCountAsConnectTimeout() = runBlocking {
        val slow = object : HostKeyVerifier {
            override suspend fun verify(key: PublicKey): Boolean {
                kotlinx.coroutines.delay(1500)
                return true
            }
        }
        val r = SshLink.open(host!!, port, user, Auth.Password(pw), slow, connectTimeoutMs = 500)
        assertTrue("got ${r::class.simpleName} ${(r as? OpenResult.Failed)?.detail}", r is OpenResult.Ok)
        (r as OpenResult.Ok).link.close()
    }

    /** Emulator: the library's own handshake limit (30 s by default) ended the login while the fingerprint dialog was open. */
    @Test fun fingerprintDialogOpenForLongerThanTheLibraryHandshakeLimit() = runBlocking {
        val slow = object : HostKeyVerifier {
            override suspend fun verify(key: PublicKey): Boolean {
                kotlinx.coroutines.delay(40_000)
                return true
            }
        }
        val r = SshLink.open(host!!, port, user, Auth.Password(pw), slow)
        assertTrue("got ${r::class.simpleName} ${(r as? OpenResult.Failed)?.detail}", r is OpenResult.Ok)
        (r as OpenResult.Ok).link.close()
    }

    @Test fun connectTimeoutStillApplies() = runBlocking {
        // 192.0.2.1 is reserved for documentation and never answers (or is refused at once; either way not Ok).
        val r = SshLink.open("192.0.2.1", 22, user, Auth.Password(pw), Recording(), connectTimeoutMs = 300)
        assertTrue("got ${r::class.simpleName}", r is OpenResult.Failed)
    }

    @Test fun resizeReachesServer() = runBlocking {
        val link = (open(Auth.Password(pw)) as OpenResult.Ok).link
        link.resize(100, 30)
        link.write("echo size=\$(stty size)=end\n".toByteArray())
        assertTrue(readUntil(link, "size=30 100=end").isNotEmpty())
        link.close()
    }

    @Test fun keyLoginsEd25519EcdsaRsa() = runBlocking {
        for (name in listOf("key_ed25519", "key_ecdsa", "key_rsa")) {
            val r = open(Auth.KeyText(key(name), null))
            assertTrue("$name: got ${r::class.simpleName}", r is OpenResult.Ok)
            (r as OpenResult.Ok).link.close()
        }
    }

    /** Same path as the Android Keystore key: public blob + DER signature from an outside signer. A software key stands in for the Keystore. */
    @Test fun externalEcSignerLogin() = runBlocking {
        val pair = SshKeys.decodePemPrivateKey(key("key_ecdsa"), null)
        val signer = suspend { data: ByteArray ->
            Signature.getInstance("SHA256withECDSA").run { initSign(pair.private); update(data); sign() }
        }
        val handler = EcSignerHandler(SshSigning.encodePublicKeyBlob(pair.public)) { signer(it) }
        val r = open(Auth.Handler(handler))
        assertTrue("got ${r::class.simpleName}", r is OpenResult.Ok)
        (r as OpenResult.Ok).link.close()
        // declined fingerprint prompt: no login, and the handler says so
        val declined = EcSignerHandler(SshSigning.encodePublicKeyBlob(pair.public)) { null }
        assertTrue(open(Auth.Handler(declined)) is OpenResult.AuthFailed)
        assertTrue(declined.cancelled)
    }

    @Test fun passphraseKeyNeedsRightPassphrase() = runBlocking {
        val pem = key("key_ed25519_pp")
        val pass = key("key_ed25519_pp.pass")
        assertTrue(open(Auth.KeyText(pem, "wrong-" + pass)) is OpenResult.BadKey)
        val ok = open(Auth.KeyText(pem, pass))
        assertTrue("got ${ok::class.simpleName}", ok is OpenResult.Ok)
        (ok as OpenResult.Ok).link.close()
    }

    @Test fun wrongPasswordIsRejected() = runBlocking {
        val r = open(Auth.Password(pw + "x"))
        assertTrue("got ${r::class.simpleName}", r is OpenResult.AuthFailed)
    }

    @Test fun untrustedHostKeyStopsBeforeLogin() = runBlocking {
        val r = open(Auth.Password(pw), Recording(accept = false))
        assertTrue("got ${r::class.simpleName}", r is OpenResult.HostKeyRejected)
    }

    @Test fun unreachablePortGivesFailedNotCrash() = runBlocking {
        val r = SshLink.open(host!!, 1, user, Auth.Password("x"), Recording())
        if (r !is OpenResult.Failed) fail("got ${r::class.simpleName}")
    }

    @Test fun firstContactThenKnownThenForgedStoredKeyWarns() = runBlocking {
        val hosts = KnownHosts(File.createTempFile("known", ".json").apply { deleteOnExit() })
        val asked = mutableListOf<HostKeyQuestion>()
        fun policy(answer: Boolean) = HostKeyPolicy(hosts, host!!, port) { q -> asked += q; answer }

        val first = open(Auth.Password(pw), policy(true))
        assertTrue(first is OpenResult.Ok)
        (first as OpenResult.Ok).link.close()
        assertTrue(asked.single() is HostKeyQuestion.First)

        asked.clear() // second visit: known, no question
        val second = open(Auth.Password(pw), policy(false))
        assertTrue(second is OpenResult.Ok)
        (second as OpenResult.Ok).link.close()
        assertTrue(asked.isEmpty())

        // someone swaps the server: simulate by remembering a different fingerprint for it
        hosts.trust(host!!, port, KnownKey("ssh-ed25519", "SHA256:forged"), replace = true)
        val third = open(Auth.Password(pw), policy(false))
        assertTrue("got ${third::class.simpleName}", third is OpenResult.HostKeyRejected)
        assertTrue(asked.single() is HostKeyQuestion.Changed)
    }
}
