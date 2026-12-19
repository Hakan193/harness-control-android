package io.harnesscontrol.app.share

import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyFingerprint
import org.connectbot.sshlib.PublicKey

/** Accepts exactly the host key whose fingerprint the invitation named; anything else is refused before a single secret is sent. */
class PinnedVerifier(private val expectedShort: String) : HostKeyVerifier {
    override suspend fun verify(key: PublicKey) = FingerprintShort.matches(KeyFingerprint.sha256(key.encoded), expectedShort)
}

sealed interface GuestConnection {
    /** Logged in with the token and talking to the channel service; [close] ends it. */
    class Open(val sharing: SharingBackend, val close: suspend () -> Unit) : GuestConnection
    data object FingerprintMismatch : GuestConnection
    data object TokenRefused : GuestConnection
    data object Unreachable : GuestConnection
}

fun interface GuestConnector {
    suspend fun open(server: ServerInvite): GuestConnection
}

sealed interface JoinOutcome {
    /** The request is with the owner; [info] is what the server told about itself and the shared instances. */
    class Pending(val info: RedeemInfo) : JoinOutcome
    data object FingerprintMismatch : JoinOutcome

    /** The server refused the invitation; [code] as in the draft (invite_unknown, invite_expired ...). */
    class Refused(val code: String) : JoinOutcome
    data object Unreachable : JoinOutcome
    data object NotAvailable : JoinOutcome
}

/** The guest side of one server of an invitation: log in with the token (checking the fingerprint), ask to join, hang up. */
suspend fun joinServer(server: ServerInvite, device: DeviceInfo, connector: GuestConnector): JoinOutcome {
    val c = when (val o = connector.open(server)) {
        is GuestConnection.Open -> o
        GuestConnection.FingerprintMismatch -> return JoinOutcome.FingerprintMismatch
        GuestConnection.TokenRefused -> return JoinOutcome.Refused("invite_unknown")
        GuestConnection.Unreachable -> return JoinOutcome.Unreachable
    }
    try {
        return when (val r = c.sharing.redeem(server.token, device)) {
            is ShareResult.Ok -> JoinOutcome.Pending(r.value)
            ShareResult.NotAvailable -> JoinOutcome.NotAvailable
            is ShareResult.Failed -> if (r.code == "network") JoinOutcome.Unreachable else JoinOutcome.Refused(r.code)
        }
    } finally {
        runCatching { c.close() }
    }
}
