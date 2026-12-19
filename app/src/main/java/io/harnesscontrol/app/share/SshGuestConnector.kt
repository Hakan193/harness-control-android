package io.harnesscontrol.app.share

import io.harnesscontrol.app.chat.ChannelClient
import io.harnesscontrol.app.chat.ServerChat
import io.harnesscontrol.app.preview.SecretDoor
import io.harnesscontrol.app.preview.previewHost
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PublicKey

/**
 * Reaches the server of an invitation as the guest account with the one-time token as password, and only if the host key is the one named in the
 * invitation. Then it talks to the channel service through a secret door (see [SecretDoor]); the token also serves as the service's login for the redeem request.
 * [onTrusted] gets the type of the accepted key, so the app can trust it for later logins.
 */
const val GUEST_USER = "hc-guest"

class SshGuestConnector(private val onTrusted: (ServerInvite, String) -> Unit = { _, _ -> }) : GuestConnector {
    override suspend fun open(server: ServerInvite): GuestConnection {
        val pinned = PinnedVerifier(server.fingerprint)
        val seen = object : HostKeyVerifier {
            var type = ""
            override suspend fun verify(key: PublicKey) = pinned.verify(key).also { if (it) type = key.type }
        }
        val o = SshConn.open(server.host, server.port, GUEST_USER, Auth.Password(server.token), seen)
        val conn = o.conn
        return when {
            conn != null -> {
                onTrusted(server, seen.type)
                val door = SecretDoor(ServerChat.SERVICE_PORT) { conn.openStream(it) }
                GuestConnection.Open(HttpSharing(ChannelClient(door.port, server.token, hostHeader = previewHost(door.token, door.port)))) { door.close(); conn.close() }
            }
            o.failure is OpenResult.HostKeyRejected -> GuestConnection.FingerprintMismatch
            o.failure is OpenResult.AuthFailed -> GuestConnection.TokenRefused
            else -> GuestConnection.Unreachable
        }
    }
}
