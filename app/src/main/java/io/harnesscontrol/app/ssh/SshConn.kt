package io.harnesscontrol.app.ssh

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.PingResult
import org.connectbot.sshlib.SftpClient
import org.connectbot.sshlib.SftpResult
import org.connectbot.sshlib.SshClient
import io.harnesscontrol.app.preview.RemoteStream
import io.ktor.utils.io.ByteChannel
import io.ktor.utils.io.readAvailable
import io.ktor.utils.io.writeFully

/** A logged-in connection without a terminal: commands, the tunnel to the channel service, file transfer. */
class SshConn internal constructor(private val client: SshClient) {
    suspend fun exec(command: String, timeoutMs: Long = SshLink.EXEC_TIMEOUT_MS): ExecResult? = client.exec(command, timeoutMs)

    suspend fun alive(timeoutMs: Long = SshLink.PING_TIMEOUT_MS): Boolean = try {
        when (withTimeoutOrNull(timeoutMs) { client.ping() }) {
            null, is PingResult.Failure -> false
            else -> true
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** One connection to [port] on the server itself, through this SSH connection (no port is opened on the phone). Null if the server refuses it. */
    suspend fun openStream(port: Int): RemoteStream? {
        val toRemote = ByteChannel()
        val fromRemote = ByteChannel()
        val fwd = try { client.forwardStream(toRemote, fromRemote, "127.0.0.1", port, "127.0.0.1", 0) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } ?: return null
        return object : RemoteStream {
            override suspend fun read(): ByteArray? = try {
                val b = ByteArray(32 * 1024)
                val n = fromRemote.readAvailable(b)
                if (n < 0) null else b.copyOf(n)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }

            override suspend fun write(data: ByteArray) { toRemote.writeFully(data); toRemote.flush() }
            override suspend fun close() { runCatching { toRemote.close() }; runCatching { fwd.stop() } }
        }
    }

    /** The file transfer channel, or null if the server has none. */
    suspend fun sftp(): SftpClient? = (client.openSftp() as? SftpResult.Success)?.value

    suspend fun close() {
        runCatching { client.disconnect() }
    }

    companion object {
        /** [Opened.conn] is set on success, otherwise [Opened.failure] says why (same cases as for the terminal). */
        suspend fun open(host: String, port: Int, user: String, auth: Auth, verifier: HostKeyVerifier, connectTimeoutMs: Long = SshLink.CONNECT_TIMEOUT_MS): Opened =
            withContext(Dispatchers.IO) {
                when (val a = SshLink.connectAuthed(host, port, user, auth, verifier, connectTimeoutMs)) {
                    is Authed.Ok -> Opened(SshConn(a.client), null)
                    is Authed.Failed -> Opened(null, a.result)
                }
            }
    }

    class Opened(val conn: SshConn?, val failure: OpenResult?)
}
