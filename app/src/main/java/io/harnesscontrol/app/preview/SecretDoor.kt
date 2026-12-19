package io.harnesscontrol.app.preview

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/** One open connection to a port of the server, through the SSH connection. */
interface RemoteStream {
    /** Null at the end. */
    suspend fun read(): ByteArray?
    suspend fun write(data: ByteArray)
    suspend fun close()
}

fun interface RemoteOpener {
    /** Null if the port does not answer. */
    suspend fun open(port: Int): RemoteStream?
}

/**
 * The door between the browser in the app and a port on the server. It listens on 127.0.0.1 at a random port, and lives only as long as the preview is open.
 * Any other app on the phone can reach a loopback port, so the door lets nobody in who does not know the secret: the browser is sent to
 * `<secret>.localhost:<port>`, and every request must carry exactly that host name. A request without it is dropped before anything is sent to the server.
 * Allowed requests go through the SSH connection to [remotePort] on the server, with the host name the server expects.
 */
class SecretDoor(private val remotePort: Int, private val opener: RemoteOpener) : AutoCloseable {
    val token: String = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    private val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    val port: Int get() = server.localPort

    /** What the browser opens. */
    val origin: String get() = "http://" + previewHost(token, port)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val open = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())

    /** Requests refused because they did not know the secret. */
    @Volatile var refused = 0
        private set

    /** The last failure on the way to the server (class and message), for the screen's details and for tests. */
    @Volatile var lastError: String? = null
        private set

    init {
        scope.launch {
            while (true) {
                val s = try { server.accept() } catch (_: IOException) { return@launch }
                open += s
                launch { try { serve(s) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { lastError = e.javaClass.simpleName + ": " + e.message } finally { runCatching { s.close() }; open -= s } }
            }
        }
    }

    private suspend fun serve(client: Socket) {
        val buf = ByteArray(16 * 1024 + 4096)
        var len = 0
        var end = -1
        client.soTimeout = HEAD_TIMEOUT_MS
        val input = client.getInputStream()
        try {
            while (end < 0) {
                if (tooLongHead(len) || len == buf.size) return
                val n = input.read(buf, len, buf.size - len)
                if (n < 0) return
                len += n
                end = headEnd(buf, len)
            }
        } catch (_: IOException) {
            return
        }
        client.soTimeout = 0
        val head = String(buf, 0, end, Charsets.ISO_8859_1)
        if (hostHeader(head)?.lowercase() != previewHost(token, port)) { refused++; return }
        val remote = try { opener.open(remotePort) } catch (_: Exception) { null }
        if (remote == null) {
            runCatching { client.getOutputStream().write(BAD_GATEWAY); client.getOutputStream().flush() }
            return
        }
        try {
            remote.write(forwardHead(head, "localhost:$remotePort").toByteArray(Charsets.ISO_8859_1) + buf.copyOfRange(end, len))
            val out = client.getOutputStream()
            val up = scope.launch { // browser -> server
                try {
                    val b = ByteArray(16 * 1024)
                    while (true) { val n = input.read(b); if (n < 0) break; remote.write(b.copyOf(n)) }
                } catch (_: Exception) { }
            }
            try { // server -> browser
                while (true) { val d = remote.read() ?: break; out.write(d); out.flush() }
            } catch (_: Exception) { }
            up.cancel()
        } finally {
            runCatching { remote.close() }
        }
    }

    override fun close() {
        runCatching { server.close() }
        synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        scope.cancel()
    }

    private companion object {
        const val HEAD_TIMEOUT_MS = 10_000
        val BAD_GATEWAY = "HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
    }
}
