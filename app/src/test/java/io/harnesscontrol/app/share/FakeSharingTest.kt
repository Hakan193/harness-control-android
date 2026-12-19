package io.harnesscontrol.app.share

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The stand-in against the draft: the rules a real channel service must keep as well. */
class FakeSharingTest {
    private var clock = 1_000_000L
    private val s = FakeSharing({ clock }, setOf("work", "docs"))
    private val anna = DeviceInfo("HC-7F3A-91C2", "ecdsa-sha2-nistp256 AAAA anna", "Anna", null)
    private fun grants() = listOf(Grant("work", setOf(Right.READ, Right.WRITE)), Grant("docs", setOf(Right.READ)))
    private fun <T> ok(r: ShareResult<T>): T = (r as? ShareResult.Ok)?.value ?: throw AssertionError("not ok: $r")
    private fun code(r: ShareResult<*>) = (r as ShareResult.Failed).code

    @Test fun inviteJoinApproveRevokeWholeWay() = runBlocking {
        val inv = ok(s.createInvite(grants(), 86_400))
        assertTrue(inv.token.length >= 22); assertEquals(clock + 86_400, inv.expires)
        val info = ok(s.redeem(inv.token, anna)); val req = info.requestId
        assertEquals(listOf("work", "docs"), info.instances.map { it.session }) // the guest learns what is shared from the answer
        val pending = ok(s.pendingRequests()).single()
        assertEquals(req, pending.id); assertEquals("HC-7F3A-91C2", pending.deviceId); assertEquals(2, pending.grants.size)
        assertFalse("not allowed before the owner says yes", s.allowed(anna.id, "work", Right.READ))
        ok(s.resolve(req, true))
        assertTrue(s.allowed(anna.id, "work", Right.WRITE)); assertFalse(s.allowed(anna.id, "work", Right.APPROVE)); assertTrue(s.allowed(anna.id, "docs", Right.READ))
        assertEquals(listOf("Anna"), ok(s.members("work")).map { it.name })
        ok(s.revoke(anna.id, "work"))
        assertFalse(s.allowed(anna.id, "work", Right.READ)); assertTrue("other instance stays", s.allowed(anna.id, "docs", Right.READ))
        ok(s.revoke(anna.id, null))
        assertTrue(ok(s.members("docs")).isEmpty())
    }

    @Test fun aTokenWorksOnceOnly() = runBlocking {
        val inv = ok(s.createInvite(grants(), 3600))
        ok(s.redeem(inv.token, anna))
        assertEquals("invite_unknown", code(s.redeem(inv.token, DeviceInfo("HC-0000-0001", "k", "Eve", null))))
    }

    @Test fun anExpiredOrInventedTokenIsRefusedWithoutSayingWhy() = runBlocking {
        val inv = ok(s.createInvite(grants(), 3600))
        clock += 3600
        assertEquals("invite_expired", code(s.redeem(inv.token, anna)))
        assertEquals("invite_unknown", code(s.redeem("x".repeat(40), anna)))
    }

    @Test fun timeToLiveIsCappedAtOneDay() = runBlocking { assertEquals(clock + 86_400, ok(s.createInvite(grants(), 10 * 86_400)).expires) }

    @Test fun emptyOrUnknownGrantsAreRefused() = runBlocking {
        assertEquals("bad_field", code(s.createInvite(emptyList(), 100)))
        assertEquals("bad_field", code(s.createInvite(listOf(Grant("work", emptySet())), 100)))
        assertEquals("unknown_session", code(s.createInvite(listOf(Grant("nope", setOf(Right.READ))), 100)))
    }

    @Test fun theOwnerMayOnlyReduceNeverAddRights() = runBlocking {
        val req = ok(s.redeem(ok(s.createInvite(listOf(Grant("work", setOf(Right.READ, Right.WRITE))), 100)).token, anna)).requestId
        ok(s.resolve(req, true, listOf(Grant("work", setOf(Right.READ, Right.APPROVE, Right.PREVIEW)))))
        assertTrue(s.allowed(anna.id, "work", Right.READ)); assertFalse("approve was never offered", s.allowed(anna.id, "work", Right.APPROVE)); assertFalse(s.allowed(anna.id, "work", Right.WRITE))
    }

    @Test fun refusingRemovesTheRequestAndAnswersOnlyOnce() = runBlocking {
        val req = ok(s.redeem(ok(s.createInvite(grants(), 100)).token, anna)).requestId
        ok(s.resolve(req, false))
        assertTrue(ok(s.pendingRequests()).isEmpty()); assertFalse(s.allowed(anna.id, "work", Right.READ))
        assertEquals("unknown_request", code(s.resolve(req, true)))
    }

    @Test fun aSecondInviteAddsRightsInsteadOfReplacingThem() = runBlocking {
        ok(s.resolve(ok(s.redeem(ok(s.createInvite(listOf(Grant("work", setOf(Right.READ))), 100)).token, anna)).requestId, true))
        ok(s.resolve(ok(s.redeem(ok(s.createInvite(listOf(Grant("work", setOf(Right.WRITE))), 100)).token, anna)).requestId, true))
        assertTrue(s.allowed(anna.id, "work", Right.READ) && s.allowed(anna.id, "work", Right.WRITE))
    }

    @Test fun profilesRespectTheLimits() = runBlocking {
        ok(s.setInstanceProfile("work", Profile("Example app", "Builds the example", ByteArray(100))))
        assertEquals("Example app", s.instanceProfiles["work"]!!.name)
        assertEquals("bad_field", code(s.setInstanceProfile("work", Profile("x".repeat(41)))))
        assertEquals("bad_field", code(s.setMyProfile("HC-7F3A-91C2", Profile("Anna", null, ByteArray(Profile.MAX_PICTURE + 1)))))
        ok(s.setMyProfile("HC-7F3A-91C2", Profile("Anna B.")))
    }
}
