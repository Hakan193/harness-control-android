package io.harnesscontrol.app.share

import java.security.MessageDigest
import java.util.Base64

/** What a guest may do in one instance. [WRITE], [APPROVE] and [PREVIEW] only make sense together with [READ]. */
enum class Right(val wire: String) {
    READ("read"), WRITE("write"), APPROVE("approve"), PREVIEW("preview");

    companion object {
        fun fromWire(s: String) = entries.firstOrNull { it.wire == s }
    }
}

/** Rights as they are stored and sent: anything beyond reading includes reading, and an empty set stays empty. */
fun normalized(rights: Set<Right>): Set<Right> = if (rights.isEmpty()) emptySet() else rights + Right.READ

/** [session] is the instance's name on its server. */
data class Grant(val session: String, val rights: Set<Right>)

/** One instance in an invitation; [title] is the display name the owner gave it, if any. */
data class InvitedInstance(val session: String, val title: String?, val rights: Set<Right>)

/**
 * One server in an invitation: only what the guest needs to find the server, to know it is the right one and to prove the invitation is theirs.
 * [fingerprint] is the short form of the host key's SHA-256 (see [FingerprintShort]; the guest refuses any other key), [token] the one-time token,
 * [inviteId] names the invitation on the server. Names, instances and rights are not here: the guest gets them from the server after redeeming.
 */
data class ServerInvite(val host: String, val port: Int, val fingerprint: String, val token: String, val inviteId: String)

/** [expires] is in Unix seconds. */
data class Invite(val expires: Long, val servers: List<ServerInvite>) {
    fun expired(nowSeconds: Long) = nowSeconds >= expires
}

/** The first 16 bytes (128 bit) of a host key's SHA-256 as base64url, 22 characters: short enough for a QR code, still impossible to forge. */
object FingerprintShort {
    private val unb64 = Base64.getDecoder()
    private val urlb64 = Base64.getUrlEncoder().withoutPadding()

    /** [full] as the SSH library prints it: "SHA256:" and the standard base64 of the 32 bytes. Null if it is not that. */
    fun of(full: String): String? = try {
        val b = unb64.decode(full.removePrefix("SHA256:"))
        if (b.size != 32) null else urlb64.encodeToString(b.copyOf(16))
    } catch (_: Exception) {
        null
    }

    fun matches(full: String, short: String) = short.length == 22 && of(full) == short
}

/** What the server tells the guest after the invitation was redeemed: how it calls itself and what is shared. */
class RedeemInfo(val requestId: String, val serverName: String?, val instances: List<InvitedInstance>)

/**
 * The link and the QR code carry the same short text: `hcshare://join/<expiry>/<host>/<port>/<fp>/<token>/<id>` and, for a second server, the same five
 * fields again. Base36 expiry, no JSON, no names: a code for two servers stays within QR version 10 and can be read from a photographed screen.
 */
object InviteLink {
    const val PREFIX = "hcshare://join/"
    private val ID = Regex("[A-Za-z0-9_-]{1,32}")
    private val B64URL = Regex("[A-Za-z0-9_-]+")

    fun encode(i: Invite): String = PREFIX + i.expires.toString(36) + i.servers.joinToString("") { "/${it.host}/${it.port}/${it.fingerprint}/${it.token}/${it.inviteId}" }

    /** Null for anything that is not a well-formed invitation. Surrounding blanks and a trailing newline are fine. */
    fun decode(text: String): Invite? = try {
        val t = text.trim()
        if (!t.startsWith(PREFIX)) null else {
            val parts = t.removePrefix(PREFIX).split('/')
            if (parts.size < 6 || (parts.size - 1) % 5 != 0) null else {
                val exp = parts[0].toLong(36)
                val servers = (1 until parts.size step 5).map { k -> ServerInvite(parts[k], parts[k + 1].toInt(), parts[k + 2], parts[k + 3], parts[k + 4]) }
                if (servers.any { it.host.isBlank() || it.port !in 1..65535 || it.fingerprint.length != 22 || !B64URL.matches(it.fingerprint) || it.token.length < 16 || !B64URL.matches(it.token) || !ID.matches(it.inviteId) }) null else Invite(exp, servers)
            }
        }
    } catch (_: Exception) {
        null
    }
}

/** The short name of this installation, from its public key: HC-XXXX-XXXX. It is not secret; it only has to tell devices apart. */
fun deviceIdOf(publicKey: ByteArray): String {
    val hex = MessageDigest.getInstance("SHA-256").digest(publicKey).take(4).joinToString("") { "%02X".format(it) }
    return "HC-${hex.substring(0, 4)}-${hex.substring(4, 8)}"
}

val DEVICE_ID_FORMAT = Regex("HC-[0-9A-F]{4}-[0-9A-F]{4}")
