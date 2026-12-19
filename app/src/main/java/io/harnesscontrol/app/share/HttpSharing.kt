package io.harnesscontrol.app.share

import io.harnesscontrol.app.chat.ApiReply
import io.harnesscontrol.app.chat.ChannelClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Base64

/** [SharingBackend] over the channel service's API as drafted in server/PROTOKOLL.md. An older service answers 404 or unknown_type: "not available". */
class HttpSharing(private val client: ChannelClient) : SharingBackend {
    private val b64 = Base64.getEncoder()
    private val unb64 = Base64.getDecoder()

    private fun rightsJson(r: Set<Right>) = JSONArray(r.map { it.wire })
    private fun grantsJson(g: List<Grant>) = JSONArray(g.map { JSONObject().put("session", it.session).put("rights", rightsJson(it.rights)) })
    private fun rightsOf(a: JSONArray?) = normalized((0 until (a?.length() ?: 0)).mapNotNull { Right.fromWire(a!!.getString(it)) }.toSet())
    private fun grantsOf(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it).let { o -> Grant(o.getString("session"), rightsOf(o.optJSONArray("rights"))) } }
    private fun pic(o: JSONObject) = if (o.has("picture") && !o.isNull("picture")) o.getString("picture").takeIf { it.isNotEmpty() }?.let { unb64.decode(it) } else null

    private suspend fun <T> call(method: String, path: String, body: JSONObject?, parse: (JSONObject) -> T): ShareResult<T> = withContext(Dispatchers.IO) {
        val r: ApiReply = try { client.call(method, path, body?.put("v", 1)?.toString()) } catch (_: IOException) { return@withContext ShareResult.Failed("network") }
        val j = r.json
        when {
            r.status == 404 || j?.optString("error") == "unknown_type" || j?.optString("error") == "not_found" -> ShareResult.NotAvailable
            j == null || !j.optBoolean("ok") -> ShareResult.Failed(j?.optString("error")?.ifEmpty { null } ?: "error")
            else -> try { ShareResult.Ok(parse(j)) } catch (_: Exception) { ShareResult.Failed("bad_answer") }
        }
    }

    override suspend fun createInvite(grants: List<Grant>, ttlSeconds: Long) =
        call("POST", "/v1/invite/create", JSONObject().put("type", "invite_create").put("instances", grantsJson(grants)).put("ttl", ttlSeconds)) { IssuedInvite(it.getString("token"), it.getLong("expires"), it.optString("invite_id").ifEmpty { it.getString("token").take(8) }) }

    /** A service that does not know guests yet answers the token with 401 ("unauthorized"): that is "not available", not a refusal of the invitation. */
    override suspend fun redeem(token: String, device: DeviceInfo): ShareResult<RedeemInfo> = redeemCall(token, device).let { if (it is ShareResult.Failed && it.code == "unauthorized") ShareResult.NotAvailable else it }

    private suspend fun redeemCall(token: String, device: DeviceInfo): ShareResult<RedeemInfo> = call(
        "POST", "/v1/invite/redeem",
        JSONObject().put("type", "invite_redeem").put("token", token)
            .put("device", JSONObject().put("id", device.id).put("public_key", device.publicKeyLine).put("name", device.name).apply { device.picture?.let { put("picture", b64.encodeToString(it)) } }),
    ) { j ->
        val a = j.optJSONArray("instances")
        RedeemInfo(j.optString("request_id"), if (j.has("server_name")) j.getString("server_name") else null, (0 until (a?.length() ?: 0)).map { i -> a!!.getJSONObject(i).let { o -> InvitedInstance(o.getString("session"), if (o.has("title")) o.getString("title") else null, rightsOf(o.optJSONArray("rights"))) } })
    }

    override suspend fun pendingRequests() = call("GET", "/v1/join/pending", null) { j ->
        val a = j.getJSONArray("requests")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> JoinRequest(o.getString("request"), o.getString("device"), o.optString("name"), pic(o), grantsOf(o.optJSONArray("instances"))) } }
    }

    override suspend fun resolve(requestId: String, approve: Boolean, grants: List<Grant>?) =
        call("POST", "/v1/join/approve", JSONObject().put("type", "join_approve").put("request", requestId).put("approve", approve).apply { grants?.let { put("instances", grantsJson(it)) } }) { }

    override suspend fun members(session: String) = call("GET", "/v1/members?session=" + java.net.URLEncoder.encode(session, "UTF-8"), null) { j ->
        val a = j.getJSONArray("members")
        (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Member(o.getString("device"), o.optString("name"), pic(o), rightsOf(o.optJSONArray("rights"))) } }
    }

    override suspend fun revoke(deviceId: String, session: String?) =
        call("POST", "/v1/member/revoke", JSONObject().put("type", "member_revoke").put("device", deviceId).apply { session?.let { put("session", it) } }) { }

    override suspend fun setInstanceProfile(session: String, profile: Profile) = call(
        "POST", "/v1/profile",
        JSONObject().put("type", "profile_instance").put("session", session).put("name", profile.name).apply {
            profile.description?.let { put("description", it) }; profile.picture?.let { put("picture", b64.encodeToString(it)) }
        },
    ) { }

    override suspend fun setMyProfile(deviceId: String, profile: Profile) = call(
        "POST", "/v1/profile",
        JSONObject().put("type", "profile_me").put("device", deviceId).put("name", profile.name).apply { profile.picture?.let { put("picture", b64.encodeToString(it)) } },
    ) { }
}
