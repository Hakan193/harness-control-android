package io.harnesscontrol.app.share

import java.security.SecureRandom

/**
 * A server that lives in memory and behaves like the sharing API of the channel service will: tokens work once and run out, a redeemed token makes a request, the owner
 * decides, members can be revoked. It is the stand-in for tests, and for the demo in a debug build while the channel service cannot share yet.
 */
class FakeSharing(private val now: () -> Long = { System.currentTimeMillis() / 1000 }, private val knownSessions: Set<String> = emptySet(), private val serverName: String? = null) : SharingBackend {
    private class Issued(val grants: List<Grant>, val expires: Long, var used: Boolean = false)
    private val tokens = HashMap<String, Issued>()
    private val requests = LinkedHashMap<String, JoinRequest>()
    private val members = HashMap<String, MutableMap<String, Pair<Member, Set<Right>>>>() // session -> device -> member
    val instanceProfiles = HashMap<String, Profile>()
    val peopleProfiles = HashMap<String, Profile>()
    private var counter = 0
    private val random = SecureRandom()

    override suspend fun createInvite(grants: List<Grant>, ttlSeconds: Long): ShareResult<IssuedInvite> {
        if (grants.isEmpty() || grants.any { it.rights.isEmpty() }) return ShareResult.Failed("bad_field")
        if (knownSessions.isNotEmpty() && grants.any { it.session !in knownSessions }) return ShareResult.Failed("unknown_session")
        val token = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also(random::nextBytes)) // 128 bit, 22 characters
        val expires = now() + ttlSeconds.coerceIn(1, 86_400)
        tokens[token] = Issued(grants.map { Grant(it.session, normalized(it.rights)) }, expires)
        return ShareResult.Ok(IssuedInvite(token, expires, "i" + ByteArray(4).also(random::nextBytes).joinToString("") { "%02x".format(it) }))
    }

    override suspend fun redeem(token: String, device: DeviceInfo): ShareResult<RedeemInfo> {
        val t = tokens[token]
        if (t == null || t.used) return ShareResult.Failed("invite_unknown") // unknown or used: never say whether it ever existed
        if (now() >= t.expires) return ShareResult.Failed("invite_expired")
        t.used = true
        val id = "r${++counter}"
        requests[id] = JoinRequest(id, device.id, device.name, device.picture, t.grants)
        peopleProfiles[device.id] = Profile(device.name, null, device.picture)
        return ShareResult.Ok(RedeemInfo(id, serverName, t.grants.map { InvitedInstance(it.session, instanceProfiles[it.session]?.name, it.rights) }))
    }

    override suspend fun pendingRequests(): ShareResult<List<JoinRequest>> = ShareResult.Ok(requests.values.toList())

    override suspend fun resolve(requestId: String, approve: Boolean, grants: List<Grant>?): ShareResult<Unit> {
        val r = requests.remove(requestId) ?: return ShareResult.Failed("unknown_request")
        if (!approve) return ShareResult.Ok(Unit)
        for (g in r.grants) {
            val reduced = grants?.firstOrNull { it.session == g.session }?.rights?.let { normalized(it) intersect g.rights } ?: g.rights
            if (reduced.isEmpty()) continue
            val m = members.getOrPut(g.session) { HashMap() }
            val old = m[r.deviceId]?.second.orEmpty()
            m[r.deviceId] = Member(r.deviceId, r.name, r.picture, old + reduced) to (old + reduced)
        }
        return ShareResult.Ok(Unit)
    }

    override suspend fun members(session: String): ShareResult<List<Member>> = ShareResult.Ok(members[session]?.values?.map { it.first }.orEmpty().sortedBy { it.name })

    override suspend fun revoke(deviceId: String, session: String?): ShareResult<Unit> {
        for ((s, m) in members) if (session == null || session == s) m.remove(deviceId)
        return ShareResult.Ok(Unit)
    }

    override suspend fun setInstanceProfile(session: String, profile: Profile): ShareResult<Unit> {
        if (profile.name.length > Profile.MAX_NAME || (profile.description?.length ?: 0) > Profile.MAX_DESCRIPTION || (profile.picture?.size ?: 0) > Profile.MAX_PICTURE) return ShareResult.Failed("bad_field")
        instanceProfiles[session] = profile
        return ShareResult.Ok(Unit)
    }

    override suspend fun setMyProfile(deviceId: String, profile: Profile): ShareResult<Unit> {
        if (profile.name.length > Profile.MAX_NAME || (profile.picture?.size ?: 0) > Profile.MAX_PICTURE) return ShareResult.Failed("bad_field")
        peopleProfiles[deviceId] = profile
        return ShareResult.Ok(Unit)
    }

    /** Is [deviceId] allowed to do [right] in [session]? What the server enforces. */
    fun allowed(deviceId: String, session: String, right: Right): Boolean = right in members[session]?.get(deviceId)?.second.orEmpty()
}
