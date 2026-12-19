package io.harnesscontrol.app.share

import kotlinx.coroutines.runBlocking
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class JoinTest {
    @get:Rule val tmp = TemporaryFolder()
    private var clock = 5_000L
    private val owner = FakeSharing({ clock })
    private val device = DeviceInfo("HC-7F3A-91C2", "ecdsa-sha2-nistp256 AAAA hc-device", "Anna", null)
    private fun invite(token: String) = ServerInvite("h", 22, "A".repeat(22), token, "i1")
    private var closed = 0
    private fun connector(result: (ServerInvite) -> GuestConnection = { GuestConnection.Open(owner) { closed++ } }) = GuestConnector { result(it) }

    private fun issue(): String = runBlocking { (owner.createInvite(listOf(Grant("work", setOf(Right.READ))), 3600) as ShareResult.Ok).value.token }

    @Test fun redeemingMakesAPendingRequestAndHangsUp() = runBlocking {
        val o = joinServer(invite(issue()), device, connector())
        assertTrue(o is JoinOutcome.Pending)
        val info = (o as JoinOutcome.Pending).info
        assertEquals(listOf("work"), info.instances.map { it.session }); assertEquals(setOf(Right.READ), info.instances.single().rights) // what is shared comes from the server, not from the code
        assertEquals(1, (owner.pendingRequests() as ShareResult.Ok).value.size)
        assertEquals(1, closed)
    }

    @Test fun aWrongFingerprintNeverSendsTheToken() = runBlocking {
        val o = joinServer(invite(issue()), device, connector { GuestConnection.FingerprintMismatch })
        assertTrue(o is JoinOutcome.FingerprintMismatch)
        assertTrue((owner.pendingRequests() as ShareResult.Ok).value.isEmpty())
    }

    @Test fun anUnreachableServerAndARefusedTokenAreTold() = runBlocking {
        assertTrue(joinServer(invite("t"), device, connector { GuestConnection.Unreachable }) is JoinOutcome.Unreachable)
        assertEquals("invite_unknown", (joinServer(invite("t"), device, connector { GuestConnection.TokenRefused }) as JoinOutcome.Refused).code)
    }

    @Test fun aUsedOrExpiredTokenIsRefusedByTheServer() = runBlocking {
        val t = issue()
        joinServer(invite(t), device, connector())
        assertEquals("invite_unknown", (joinServer(invite(t), device, connector()) as JoinOutcome.Refused).code)
        val t2 = issue(); clock += 3600
        assertEquals("invite_expired", (joinServer(invite(t2), device, connector()) as JoinOutcome.Refused).code)
    }

    @Test fun aServerThatCannotShareYetIsNotAFailure() = runBlocking {
        val na = object : SharingBackend by FakeSharing() { override suspend fun redeem(token: String, device: DeviceInfo) = ShareResult.NotAvailable }
        assertTrue(joinServer(invite("t"), device, connector { GuestConnection.Open(na) { } }) is JoinOutcome.NotAvailable)
    }

    @Test fun pinnedVerifierAcceptsOnlyTheNamedKey() = runBlocking {
        val good = PublicKey("ssh-ed25519", byteArrayOf(1, 2, 3, 4)); val other = PublicKey("ssh-ed25519", byteArrayOf(9, 9, 9, 9))
        val v = PinnedVerifier(FingerprintShort.of(KeyFingerprint.sha256(good.encoded))!!)
        assertTrue(v.verify(good)); assertFalse(v.verify(other)); assertFalse(PinnedVerifier("").verify(good))
    }

    @Test fun guestGrantsSurviveARestartAndGrowWithLaterInvites() {
        val f = File(tmp.root, "g.json")
        GuestGrants(f).put("s1", listOf(InvitedInstance("work", null, setOf(Right.READ))))
        val g = GuestGrants(f)
        assertEquals(setOf(Right.READ), g.rights("s1", "work"))
        g.put("s1", listOf(InvitedInstance("work", null, setOf(Right.WRITE)), InvitedInstance("docs", null, setOf(Right.READ))))
        val h = GuestGrants(f)
        assertEquals(setOf(Right.READ, Right.WRITE), h.rights("s1", "work")); assertEquals(setOf("work", "docs"), h.sessions("s1"))
        assertEquals(emptySet<Right>(), h.rights("s1", "nope")); assertEquals(emptySet<Right>(), h.rights("other", "work"))
        h.forget("s1"); assertTrue(GuestGrants(f).sessions("s1").isEmpty())
    }

    @Test fun profilesAreKeptAcrossARestart() {
        val f = File(tmp.root, "p.json")
        ProfileStore(f).apply { setPerson("HC-7F3A-91C2", Profile("Anna", null, byteArrayOf(1, 2, 3))); setInstance("srv|work", Profile("Example app", "Builds the example", null)) }
        val p = ProfileStore(f)
        assertEquals(Profile("Anna", null, byteArrayOf(1, 2, 3)), p.person("HC-7F3A-91C2")); assertEquals("Builds the example", p.instance("srv|work")!!.description)
        assertNull(p.person("HC-0000-0000")); assertNull(p.instance("x"))
    }
}
