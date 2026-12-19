package io.harnesscontrol.app.share

import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

/**
 * The guest's way in against the real throwaway server: account `hc-guest` whose password is the one-time token (HC_TEST_GUEST_TOKEN), host key pinned by
 * the fingerprint of the invitation. The channel service there cannot share yet, so a good login ends in "not available", which is the honest answer.
 */
class JoinIntegrationTest {
    private val host = System.getenv("HC_TEST_HOST")
    private val port = System.getenv("HC_TEST_PORT")?.toIntOrNull() ?: 22
    private val token = System.getenv("HC_TEST_GUEST_TOKEN").orEmpty()
    private val device = DeviceInfo("HC-7F3A-91C2", "ecdsa-sha2-nistp256 AAAA hc-device", "Anna", null)
    private var fp = "" // the short form

    @Before fun learnTheRealFingerprint() = runBlocking {
        assumeTrue("no test server / guest token", host != null && token.isNotEmpty())
        val rec = object : HostKeyVerifier { override suspend fun verify(key: PublicKey): Boolean { fp = FingerprintShort.of(KeyFingerprint.sha256(key.encoded))!!; return false } }
        SshConn.open(host!!, port, "hc-guest", Auth.Password(token), rec)
        assertEquals(22, fp.length)
    }

    private fun invite(fingerprint: String = fp, tok: String = token, p: Int = port) = ServerInvite(host!!, p, fingerprint, tok, "i1")

    @Test fun rightFingerprintAndTokenReachTheServiceWhichSaysNotAvailable() = runBlocking {
        var trusted = ""
        val o = joinServer(invite(), device, SshGuestConnector { _, t -> trusted = t })
        assertTrue("got $o", o is JoinOutcome.NotAvailable)
        assertEquals("ssh-ed25519", trusted)
    }

    @Test fun aDifferentHostKeyIsRefusedBeforeTheTokenIsSent() = runBlocking {
        assertTrue(joinServer(invite(fingerprint = "A".repeat(22)), device, SshGuestConnector()) is JoinOutcome.FingerprintMismatch)
    }

    @Test fun aWrongTokenIsRefused() = runBlocking {
        assertTrue(joinServer(invite(tok = "x".repeat(40)), device, SshGuestConnector()) is JoinOutcome.Refused)
    }

    @Test fun noServerIsUnreachable() = runBlocking {
        assertTrue(joinServer(invite(p = 1), device, SshGuestConnector()) is JoinOutcome.Unreachable)
    }
}
