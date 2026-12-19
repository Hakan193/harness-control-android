package io.harnesscontrol.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.core.BarKey
import io.harnesscontrol.app.core.BarMods
import io.harnesscontrol.app.core.BarSend
import io.harnesscontrol.app.core.ImeTranslator
import io.harnesscontrol.app.core.LinkState
import io.harnesscontrol.app.core.PtySize
import io.harnesscontrol.app.core.PumpResult
import io.harnesscontrol.app.core.pumpOutput
import io.harnesscontrol.app.core.Reconnector
import io.harnesscontrol.app.core.Try
import io.harnesscontrol.app.core.TermOut
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.launch
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory

/**
 * A shell that is open: terminal emulator state + the pump between it and the connection.
 * If the connection drops, [reopen] makes a new one with the same login (kept in memory only) and the
 * emulator, with everything on screen and in scrollback, stays; [state] tells the screen what is going on.
 */
class LiveTerminal(
    val title: String,
    initial: SshLink,
    private val scope: CoroutineScope,
    size: PtySize = PtySize.FALLBACK,
    private val reopen: (suspend (PtySize) -> OpenResult)? = null,
    private val reconnector: Reconnector = Reconnector(),
    /** Called once when the shell ended by itself, so the foreground service can stop. */
    private val onEnded: () -> Unit = {},
) {
    var state by mutableStateOf<LinkState>(LinkState.Connected)
        private set

    val ended get() = state == LinkState.Ended

    /** A line to show above the terminal until dismissed, e.g. "tmux is not installed on this server". Set by the opener. */
    var notice by mutableStateOf<Int?>(null)

    /** Ctrl/Alt of the extra key row; [modTick] changes whenever they do, so the row redraws. */
    var modTick by mutableStateOf(0)
        private set
    val mods = BarMods { modTick++ }
    val translator = ImeTranslator(mods)

    @Volatile private var link: SshLink = initial

    @Volatile private var closing = false
    private val retryRequests = Channel<Unit>(Channel.CONFLATED)

    // One writer coroutine keeps keystrokes in order.
    private val input = Channel<ByteArray>(Channel.UNLIMITED)

    val emulator: TerminalEmulator = TerminalEmulatorFactory.create(
        initialRows = size.rows,
        initialCols = size.cols,
        onKeyboardInput = { input.trySend(it) },
        onResize = { d -> scope.launch { runCatching { link.resize(d.columns, d.rows) } } },
    )

    private val writer = scope.launch { for (b in input) runCatching { link.write(b) } }
    private val reader = scope.launch(Dispatchers.IO) { supervise() }

    /** What the last connection's end looked like, for the "Details" line (class names and counts only). */
    var detail by mutableStateOf<String?>(null)
        private set

    /** Copies the server's output to the screen until the connection ends. A silent heartbeat ends it if the server stops answering. */
    private suspend fun pump(l: SshLink) = coroutineScope {
        var result: PumpResult? = null
        val reading = launch { result = pumpOutput(l.output) { emulator.writeInput(it) } }
        // ponytail: fixed 10 s heartbeat; a phone on mobile data pays some battery for it. Make it adaptive if that shows up in practice.
        val watchdog = launch {
            while (true) {
                delay(HEARTBEAT_MS)
                if (!l.alive()) {
                    withTimeoutOrNull(3_000) { l.close() }
                    reading.cancel()
                    return@launch
                }
            }
        }
        reading.join()
        watchdog.cancel()
        val r = result
        detail = buildString {
            append(if (r == null) "heartbeat: no answer" else "output ended after ${r.chunks} chunks: ${r.endCause ?: "closed normally"}")
            if (r != null && r.renderErrors > 0) append("; screen refused ${r.renderErrors} chunks, first: ${r.firstRenderError}")
        }
    }

    private suspend fun supervise() {
        while (true) {
            pump(link)
            if (closing) return
            if (link.endedByServer() || reopen == null) {
                state = LinkState.Ended
                onEnded()
                return
            }
            runCatching { link.close() }
            var next = tryReconnect()
            while (next == null) {
                state = LinkState.Lost
                retryRequests.receive()
                next = tryReconnect()
            }
            // the old shell may have left the screen in a special mode (full-screen program, hidden cursor)
            emulator.writeInput(RESET_MODES.toByteArray())
            link = next
            state = LinkState.Connected
        }
    }

    private suspend fun tryReconnect(): SshLink? = reconnector.run({ state = it }) {
        val d = emulator.dimensions
        when (val r = reopen!!(PtySize(d.columns, d.rows))) {
            is OpenResult.Ok -> Try.Success(r.link)
            is OpenResult.Failed -> Try.Retry
            else -> Try.GiveUp // wrong login, changed server key, unreadable key: trying again cannot help
        }
    }

    /** The user asks for another round of attempts after [LinkState.Lost]. */
    fun retry() {
        retryRequests.trySend(Unit)
    }

    /** A key of the extra row: Ctrl/Alt/Shift/Fn arm themselves (tap) or are held (long press); every other key is sent with them. */
    fun press(key: BarKey) {
        if (key.isModifier) return mods.tap(key)
        apply(BarSend.send(key, mods.snapshot()))
        mods.clearTransients()
    }

    fun hold(key: BarKey) = mods.hold(key)

    /** One command on the server over the open connection (not the terminal). Null if it failed or timed out. */
    suspend fun exec(command: String) = link.exec(command)

    /** Input from the on-screen or a hardware keyboard, already translated by [io.harnesscontrol.app.core.ImeTranslator]. */
    fun apply(outs: List<TermOut>) {
        for (o in outs) when (o) {
            is TermOut.Bytes -> input.trySend(o.data)
            is TermOut.Key -> emulator.dispatchKey(o.mask, o.vterm)
        }
    }

    fun send(text: String) {
        input.trySend(text.toByteArray(Charsets.UTF_8))
    }

    /** [text] as a paste (the program in the terminal gets it in one piece when it asked for bracketed paste). */
    fun paste(text: String) = emulator.pasteText(text)

    fun close() {
        closing = true
        scope.launch {
            reader.cancelAndJoin()
            writer.cancel()
            link.close()
            emulator.close()
        }
    }

    private companion object {
        const val HEARTBEAT_MS = 10_000L

        /**
         * Reset colours, show the cursor, normal cursor keys, bracketed paste and mouse reporting off, then a new line.
         * Not "leave the alternate screen" (?1049l): the emulator then jumps the cursor to a saved position, and the new shell wrote over the old text.
         */
        const val RESET_MODES = "\u001b[0m\u001b[?25h\u001b[?1l\u001b[?2004l\u001b[?1000l\u001b[?1006l\r\n"
    }
}
