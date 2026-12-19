package io.harnesscontrol.app.share

/** Name, short text and picture (PNG/JPEG bytes, at most [MAX_PICTURE]) of an instance or of a person. */
class Profile(val name: String, val description: String? = null, val picture: ByteArray? = null) {
    override fun equals(other: Any?) = other is Profile && name == other.name && description == other.description && picture.contentEquals(other.picture)
    override fun hashCode() = name.hashCode() * 31 + (description?.hashCode() ?: 0)

    companion object {
        const val MAX_NAME = 40
        const val MAX_DESCRIPTION = 200
        const val MAX_PICTURE = 20 * 1024
    }
}

/** What an invitation made on one server looks like to its owner. [expires] in Unix seconds. */
class IssuedInvite(val token: String, val expires: Long, val inviteId: String)

/** A guest who used an invitation and waits for the owner's decision. */
class JoinRequest(val id: String, val deviceId: String, val name: String, val picture: ByteArray?, val grants: List<Grant>)

class Member(val deviceId: String, val name: String, val picture: ByteArray?, val rights: Set<Right>)

/** The device of the person who joins: what the server may know about it. */
class DeviceInfo(val id: String, val publicKeyLine: String, val name: String, val picture: ByteArray?)

sealed interface ShareResult<out T> {
    class Ok<T>(val value: T) : ShareResult<T>

    /** The server does not know these requests (an older channel service): "sharing is not available there". */
    data object NotAvailable : ShareResult<Nothing>

    /** The server said no; [code] is its error code (invite_unknown, invite_expired, unknown_request, forbidden ...) or "network". */
    class Failed(val code: String) : ShareResult<Nothing>
}

/**
 * What the app needs from a server to share instances; one object per server. The channel service in server/ does NOT implement the other end yet;
 * until it does the app talks to [HttpSharing] and finds "not available", and tests and the demo use [FakeSharing]. No screen knows which one it has.
 */
interface SharingBackend {
    /** Owner: a one-time token for the instances in [grants], valid for [ttlSeconds] (at most one day). */
    suspend fun createInvite(grants: List<Grant>, ttlSeconds: Long): ShareResult<IssuedInvite>

    /** Guest, on the connection made with the token: asks to join. The answer is only "pending". */
    suspend fun redeem(token: String, device: DeviceInfo): ShareResult<RedeemInfo>

    /** Owner: who waits for a decision. */
    suspend fun pendingRequests(): ShareResult<List<JoinRequest>>

    /** Owner: allow ([approve]) or refuse; [grants] may only reduce what was asked for. */
    suspend fun resolve(requestId: String, approve: Boolean, grants: List<Grant>? = null): ShareResult<Unit>

    /** Owner: the guests of one instance. */
    suspend fun members(session: String): ShareResult<List<Member>>

    /** Owner: takes the access away, from one instance or (session null) from all. */
    suspend fun revoke(deviceId: String, session: String?): ShareResult<Unit>

    suspend fun setInstanceProfile(session: String, profile: Profile): ShareResult<Unit>

    suspend fun setMyProfile(deviceId: String, profile: Profile): ShareResult<Unit>
}
