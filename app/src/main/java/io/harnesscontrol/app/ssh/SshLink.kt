package io.harnesscontrol.app.ssh

import io.harnesscontrol.app.core.Tmux
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.connectbot.sshlib.AuthHandler
import org.connectbot.sshlib.AuthPublicKey
import org.connectbot.sshlib.AuthResult
import org.connectbot.sshlib.ConnectResult
import org.connectbot.sshlib.HostKeyVerifier
import org.connectbot.sshlib.KeyboardInteractiveCallback
import org.connectbot.sshlib.PingResult
import org.connectbot.sshlib.PublicKey
import org.connectbot.sshlib.SshClient
import org.connectbot.sshlib.SshClientConfig
import org.connectbot.sshlib.SshKeys
import org.connectbot.sshlib.SessionExit
import org.connectbot.sshlib.SshSession
import org.connectbot.sshlib.SshSigning
import java.security.KeyPair
import java.util.concurrent.atomic.AtomicBoolean

/** Result of the shared first part of opening a connection. */
internal sealed interface Authed {
    class Ok(val client: SshClient) : Authed
    class Failed(val result: OpenResult) : Authed
}

/** How to log in. Secrets live only in these objects, never in logs or messages. */
sealed interface Auth {
    class Password(val password: String) : Auth
    class KeyText(val text: String, val passphrase: String?) : Auth

    /** Own handler, e.g. a key that never leaves the Android Keystore. */
    class Handler(val handler: AuthHandler) : Auth
}

sealed interface OpenResult {
    /** [tmuxMissing]: tmux was asked for but is not installed on the server, so this is a plain shell. */
    class Ok(val link: SshLink, val tmuxMissing: Boolean = false) : OpenResult
    class HostKeyRejected(val key: PublicKey) : OpenResult
    class AuthFailed(val methods: Set<String>) : OpenResult

    /** Key file unreadable or wrong passphrase; detected before any network traffic. */
    class BadKey(val detail: String) : OpenResult

    /** [detail] is an exception class and message; it never contains credentials. */
    class Failed(val detail: String) : OpenResult
}

/** One logged-in shell with a PTY. Thin wrapper so the UI does not touch library types. */
class SshLink private constructor(private val client: SshClient, private val session: SshSession) {
    val output: ReceiveChannel<ByteArray> get() = session.stdout
    val isOpen: Boolean get() = session.isOpen

    /** True if the server ended the shell itself (exit, logout, detach): it reported an exit status or signal. A dropped connection reports none. */
    suspend fun endedByServer(): Boolean = try {
        withTimeoutOrNull(1_500) { session.exitInfo.await() } != null
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /**
     * One round trip to the server. False if there is no answer in time or the connection is broken (flight mode and
     * tunnels leave the socket open without telling anyone; the library's own keepalive setting did not notice that within two minutes).
     * A server that refuses the ping request still answered, so it counts as alive.
     */
    suspend fun alive(timeoutMs: Long = PING_TIMEOUT_MS): Boolean = try {
        when (withTimeoutOrNull(timeoutMs) { client.ping() }) {
            null, is PingResult.Failure -> false
            else -> true
        }
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    /** Runs one command on the server over this connection (a separate channel; the terminal is not touched). Null if it could not be started or took too long. */
    suspend fun exec(command: String, timeoutMs: Long = EXEC_TIMEOUT_MS): ExecResult? = client.exec(command, timeoutMs)

    suspend fun write(data: ByteArray) = session.write(data)

    suspend fun resize(cols: Int, rows: Int) {
        session.resizeTerminal(cols, rows, 0, 0)
    }

    suspend fun close() {
        runCatching { session.close() }
        runCatching { client.disconnect() }
    }

    companion object {
        const val CONNECT_TIMEOUT_MS = 20_000L

        /** Runs off the main thread: Android refuses sockets there (NetworkOnMainThreadException), and the ViewModel launches on Main. */
        suspend fun open(
            host: String,
            port: Int,
            user: String,
            auth: Auth,
            verifier: HostKeyVerifier,
            cols: Int = 80,
            rows: Int = 24,
            connectTimeoutMs: Long = CONNECT_TIMEOUT_MS,
            /** Attach to (or create) this tmux session instead of starting a plain shell; null = plain shell. */
            tmuxSession: String? = null,
            tmuxBinary: String = "tmux",
            /** Run exactly this command in the terminal (an instance's own tmux session) instead of the shell or the default session. */
            command: String? = null,
        ): OpenResult = withContext(Dispatchers.IO) { openOnIo(host, port, user, auth, verifier, cols, rows, connectTimeoutMs, tmuxSession, tmuxBinary, command) }

        private suspend fun openOnIo(
            host: String,
            port: Int,
            user: String,
            auth: Auth,
            verifier: HostKeyVerifier,
            cols: Int,
            rows: Int,
            connectTimeoutMs: Long,
            tmuxSession: String?,
            tmuxBinary: String,
            command: String?,
        ): OpenResult {
            val client = when (val a = connectAuthed(host, port, user, auth, verifier, connectTimeoutMs)) {
                is Authed.Ok -> a.client
                is Authed.Failed -> return a.result
            }
            try {
                // Ask first whether tmux is there: the exec of a missing program would end the session with "command not found" instead of a shell.
                val useTmux = tmuxSession != null && client.exec(Tmux.probeCommand(tmuxBinary), PROBE_TIMEOUT_MS)?.exitCode == 0L
                val session = client.openSession() ?: return OpenResult.Failed("SessionError: no session").also { client.disconnect() }
                val started = session.requestPty("xterm-256color", cols, rows) &&
                    if (command != null) session.requestExec(command) else if (useTmux) session.requestExec(Tmux.attachCommand(tmuxSession!!, tmuxBinary)) else session.requestShell()
                if (!started) {
                    session.close()
                    client.disconnect()
                    return OpenResult.Failed("SessionError: shell refused")
                }
                return OpenResult.Ok(SshLink(client, session), tmuxMissing = tmuxSession != null && !useTmux)
            } catch (e: kotlinx.coroutines.CancellationException) {
                runCatching { client.disconnect() }
                throw e
            } catch (e: Exception) {
                runCatching { client.disconnect() }
                return OpenResult.Failed(describe(e))
            }
        }

        /** Connect, check the host key, log in. Shared by the terminal ([SshLink]) and the chat connection ([SshConn]). */
        internal suspend fun connectAuthed(
            host: String,
            port: Int,
            user: String,
            auth: Auth,
            verifier: HostKeyVerifier,
            connectTimeoutMs: Long,
        ): Authed {
            val handler = try {
                when (auth) {
                    is Auth.Password -> PasswordHandler(auth.password)
                    is Auth.KeyText -> KeyTextHandler(auth.text, auth.passphrase)
                    is Auth.Handler -> auth.handler
                }
            } catch (e: Exception) {
                return Authed.Failed(OpenResult.BadKey(describe(e)))
            }
            // The user may take minutes to compare the fingerprint: that time does not count against the timeout.
            val asking = AtomicBoolean(false)
            val timedVerifier = object : HostKeyVerifier {
                override suspend fun verify(key: PublicKey): Boolean {
                    asking.set(true)
                    try {
                        return verifier.verify(key)
                    } finally {
                        asking.set(false)
                    }
                }
            }
            // Plain password first: servers that offer both would otherwise be tried via keyboard-interactive only.
            val client = SshClient(
                SshClientConfig {
                    this.host = host
                    this.port = port
                    this.hostKeyVerifier = timedVerifier
                    preferPasswordAuth = true
                    autoDisconnectOnLastChannelClose = false // exec channels (tmux probe, key setup) come and go next to the shell; closing one must not end the connection
                    handshakeTimeoutMs = HANDSHAKE_CEILING_MS // the library's own limit also ticks while the user reads the fingerprint
                },
            )
            try {
                val connected = connectWithin(connectTimeoutMs, asking) { client.connect() }
                    ?: return Authed.Failed(OpenResult.Failed("TimeoutException: connect timed out")).also { client.disconnect() }
                when (connected) {
                    is ConnectResult.Success -> Unit
                    is ConnectResult.HostKeyRejected -> return Authed.Failed(OpenResult.HostKeyRejected(connected.key))
                    is ConnectResult.TransportError -> return Authed.Failed(OpenResult.Failed(describe(connected.cause)))
                    is ConnectResult.AlgorithmMismatch -> return Authed.Failed(OpenResult.Failed("AlgorithmMismatch: ${connected.message}"))
                    is ConnectResult.ProtocolError -> return Authed.Failed(OpenResult.Failed("ProtocolError: ${connected.message}"))
                }
                when (val r = client.authenticate(user, handler)) {
                    is AuthResult.Success -> Unit
                    is AuthResult.Failure -> return Authed.Failed(OpenResult.AuthFailed(r.allowedMethods)).also { client.disconnect() }
                    is AuthResult.Error -> return Authed.Failed(OpenResult.Failed("AuthError: ${r.message}")).also { client.disconnect() }
                }
                return Authed.Ok(client)
            } catch (e: kotlinx.coroutines.CancellationException) {
                runCatching { client.disconnect() }
                throw e
            } catch (e: Exception) {
                runCatching { client.disconnect() }
                return Authed.Failed(OpenResult.Failed(describe(e)))
            }
        }

        /** [block] with a time limit that stands still while [paused] is true; null on timeout. */
        private suspend fun <T> connectWithin(ms: Long, paused: AtomicBoolean, block: suspend () -> T): T? = coroutineScope {
            val job = async { block() }
            var left = ms
            while (job.isActive && left > 0) {
                delay(TICK_MS)
                if (!paused.get()) left -= TICK_MS
            }
            if (job.isActive) { job.cancelAndJoin(); null } else job.await()
        }

        private const val TICK_MS = 50L
        const val PING_TIMEOUT_MS = 6_000L
        const val EXEC_TIMEOUT_MS = 10_000L
        private const val PROBE_TIMEOUT_MS = 5_000L
        private const val HANDSHAKE_CEILING_MS = 600_000L

        internal fun describe(e: Throwable) = "${e.javaClass.simpleName}: ${e.message.orEmpty().take(200)}"
    }
}

/** Password login. Also answers a single keyboard-interactive prompt (PAM) with the same password. */
internal class PasswordHandler(private val password: String) : AuthHandler {
    override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = emptyList()
    override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray? = null
    override suspend fun onKeyboardInteractivePrompt(
        name: String,
        instruction: String,
        prompts: List<KeyboardInteractiveCallback.Prompt>,
    ): List<String>? = if (prompts.size == 1) listOf(password) else null

    override suspend fun onPasswordNeeded(): String = password
}

/** Login with a private key file (OpenSSH or PEM text), optionally passphrase-protected. */
internal class KeyTextHandler(text: String, passphrase: String?) : AuthHandler {
    private val pair: KeyPair = SshKeys.decodePemPrivateKey(text, passphrase)

    override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = listOf(SshSigning.encodePublicKey(pair))
    override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray =
        SshSigning.signWithKeyPair(key.algorithmName, pair, dataToSign)

    override suspend fun onKeyboardInteractivePrompt(
        name: String,
        instruction: String,
        prompts: List<KeyboardInteractiveCallback.Prompt>,
    ): List<String>? = null

    override suspend fun onPasswordNeeded(): String? = null
}

/**
 * Public-key login with ECDSA P-256 where an outside signer (the Android Keystore) makes the signature.
 * [sign] gets the data and returns a DER signature, or null if the user declined ([cancelled] is then true).
 */
class EcSignerHandler(private val publicBlob: ByteArray, private val sign: suspend (ByteArray) -> ByteArray?) : AuthHandler {
    @Volatile var cancelled = false
        private set

    override suspend fun onPublicKeysNeeded(): List<AuthPublicKey> = listOf(AuthPublicKey(ALGORITHM, publicBlob))

    override suspend fun onSignatureRequest(key: AuthPublicKey, dataToSign: ByteArray): ByteArray? {
        val der = sign(dataToSign) ?: run { cancelled = true; return null }
        return SshSigning.encodeEcdsaSignature(ALGORITHM, der)
    }

    override suspend fun onKeyboardInteractivePrompt(
        name: String,
        instruction: String,
        prompts: List<KeyboardInteractiveCallback.Prompt>,
    ): List<String>? = null

    override suspend fun onPasswordNeeded(): String? = null

    companion object {
        const val ALGORITHM = "ecdsa-sha2-nistp256"
    }
}

/** Result of a command run with [SshLink.exec]; [exitCode] is null if the server reported none (killed by a signal). */
class ExecResult(val exitCode: Long?, val output: String, val truncated: Boolean = false)

/** One command on its own channel, no terminal. Output is limited to [LimitedOutput.DEFAULT_LIMIT] and [ExecResult.truncated] says so when it was cut: this is for status commands, not for data. */
internal suspend fun SshClient.exec(command: String, timeoutMs: Long): ExecResult? {
    val s = openSession() ?: return null
    try {
        if (!s.requestExec(command)) return null
        val out = LimitedOutput(LimitedOutput.DEFAULT_LIMIT)
        val done = withTimeoutOrNull(timeoutMs) {
            for (chunk in s.stdout) out.add(chunk)
            s.exitInfo.await()
        } ?: return null // timeout
        return ExecResult((done as? SessionExit.Status)?.code, out.text(), out.truncated)
    } finally {
        runCatching { s.close() }
    }
}


/** The output of one command up to [limit] bytes: what comes after is dropped and [truncated] says so (it used to be dropped without a word, and by whole chunks). */
class LimitedOutput(private val limit: Int) {
    private val out = java.io.ByteArrayOutputStream()
    var truncated = false
        private set

    fun add(chunk: ByteArray) {
        val room = limit - out.size()
        if (chunk.size > room) truncated = true
        if (room > 0) out.write(chunk, 0, minOf(room, chunk.size))
    }

    fun text(): String = out.toString(Charsets.UTF_8)

    companion object {
        const val DEFAULT_LIMIT = 1024 * 1024
    }
}
