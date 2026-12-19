package io.harnesscontrol.app.chat

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.harnesscontrol.app.core.ReconnectPolicy
import io.harnesscontrol.app.preview.SecretDoor
import io.harnesscontrol.app.preview.parseListening
import io.harnesscontrol.app.preview.previewHost
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.connectbot.sshlib.SftpClient
import java.io.IOException
import java.net.Socket

sealed interface ChatStatus {
    data object Connecting : ChatStatus
    data object Online : ChatStatus

    /** The connection dropped; attempt [attempt] is waiting or running. */
    data class Reconnecting(val attempt: Int) : ChatStatus

    /** Logged in, but there is no channel service on this server (or it did not accept the token). */
    data object NoService : ChatStatus

    /** Could not log in again and trying more will not help; [code]: auth, rejected, other. */
    data class Closed(val code: String) : ChatStatus
}

/**
 * The chat of one server: a connection of its own (login kept in memory by [open], as for the terminal), the tunnel to the channel service, the event stream,
 * the conversations and their saving. It reconnects on its own and asks the service for what was missed meanwhile.
 * The token of the service is read from the server each time and held in memory only.
 */
class ServerChat(
    /** Key of this server in the history (see [io.harnesscontrol.app.core.serverIdentity]). */
    private val identity: String,
    val serverName: String,
    private val scope: CoroutineScope,
    private val history: HistoryStore,
    private val open: suspend () -> SshConn.Opened,
    /** Called for each reply or new card, see [noticeFor]; never for anything else. */
    private val notify: (Notice) -> Unit = {},
    private val policy: ReconnectPolicy = ReconnectPolicy(maxAttempts = Int.MAX_VALUE, capMs = 60_000),
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val heartbeatMs: Long = 20_000,
    private val tokenCommand: String = TOKEN_COMMAND,
    /** The connection loop ended (stopped by the user, or for good: no service, login refused). */
    private val onStopped: () -> Unit = {},
    /** Decides whether an update the service offers is shown now (newer than this app, at most once in 6 hours); null = never look for one. */
    private val updatePolicy: UpdatePolicy? = null,
    /** called with the session when its last open card was answered (here, in the terminal, or on another phone): its question notification is obsolete. */
    private val onResolved: (String) -> Unit = {},
    /** 0.9.2 package C: every event of the stream, after it was applied (the live display of the status bar, the widget). */
    private val onEvent: (ChannelEvent) -> Unit = {},
    /** 0.9.5: [link] changed (the live display of the status bar and the widget follow it). */
    private val onLink: (Link) -> Unit = {},
    /** The clock of the link bookkeeping in ms; the tests give their own. */
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    var status by mutableStateOf<ChatStatus>(ChatStatus.Connecting)
        private set
    var state by mutableStateOf(ChatState.fromItems(loadHistory()))
        private set

    /** What went wrong with the last answer to a card, by card id (cleared by the next try). */
    val problems = mutableStateMapOf<String, CardProblem>()

    /** The service's hint for a session (by session name), shown as a banner until the user closes it or the session reports a state (then the cause is gone). */
    val notices = mutableStateMapOf<String, ChannelEvent.Notice>()

    /** 0.9.2 W1: what each session does right now (tool and target), by session name; see [ToolActivityRules]. */
    val activity = mutableStateMapOf<String, ToolActivity>()

    /** 0.9.5: when each ended session ended (ms), as far as the stream told it; see [EndedRules]. */
    val endedAt = mutableStateMapOf<String, Long>()

    private val tracker = LinkTracker()

    /** 0.9.5: an attempt to open the connection is running now (the button "Connect again" shows it). */
    var trying by mutableStateOf(false)
        private set

    /** 0.9.5: when the last attempt to open the connection failed (ms, [clock]); 0 = none yet. */
    var lastFailedAt by mutableStateOf(0L)
        private set

    /**
     * 0.9.5: what the screens may say about the connection: [Link.Live], [Link.Unchecked] or [Link.Lost] (see [LinkTracker]). "Connected" and "working" are shown from this, not from [status]:
     * [status] stays [ChatStatus.Online] while the app is frozen in the background and the service has long closed the stream. Renewed every [LINK_TICK_MS] and after every event.
     */
    var link by mutableStateOf<Link>(Link.Lost(null))
        private set

    fun refreshLink() {
        val s = status
        val next = tracker.view(s == ChatStatus.Online, s is ChatStatus.NoService || s is ChatStatus.Closed, clock())
        if (next == link) return
        link = next
        try { onLink(next) } catch (_: Exception) { /* a display of its own must never stop the connection */ }
    }

    /** A newer app version the service offers and the user has not said "later" to; shown as a banner in the chat list. */
    var update by mutableStateOf<UpdateOffer?>(null)
        private set

    internal fun offerSeen(o: UpdateOffer?) { if (updatePolicy?.accept(o) == true) update = o }
    fun dismissUpdate() { update = null }

    /** Right after the connection is up: ask the service once; a failure is silence. */
    private fun checkUpdate(ch: ChannelClient) {
        scope.launch(Dispatchers.IO) { val o = ch.updateOffer(); if (updatePolicy != null) offerSeen(o) } // hello is asked in any case: it also says whether the service can tell a repeat (0.9.5)
    }

    /** Downloads the offered file into [dir]; the checksum of the offer is checked again. The signature check and the install dialog come after, on the screen. */
    suspend fun fetchUpdate(dir: java.io.File, offer: UpdateOffer, onProgress: (Long, Long) -> Unit): UpdateOutcome {
        val ch = client ?: return UpdateOutcome.Failed("offline")
        return kotlinx.coroutines.withContext(Dispatchers.IO) { UpdateCheck.fetched(java.io.File(dir, "harness-control-${offer.version}.apk"), offer) { ch.downloadUpdate(offer.version, it, onProgress) } }
    }

    @Volatile private var conn: SshConn? = null

    @Volatile private var client: ChannelClient? = null

    @Volatile private var socket: Socket? = null
    private var job: Job? = null
    private val lock = Any()

    private fun key(session: String) = "$identity|$session"

    private fun loadHistory(): Map<String, List<Item>> =
        history.loadAll().filterKeys { it.startsWith("$identity|") }.mapKeys { it.key.removePrefix("$identity|") }

    fun start() {
        if (running) return
        running = true
        status = ChatStatus.Connecting
        job = scope.launch(Dispatchers.IO) {
            val tick = launch { while (isActive) { refreshLink(); delay(LINK_TICK_MS) } }
            try { run() } finally { tick.cancel(); running = false; refreshLink(); onStopped() }
        }
    }

    /** Ends the connection for good (until [start]). */
    fun stop() {
        job?.cancel()
        runCatching { socket?.close() }
        val c = conn
        conn = null
        client = null
        if (c != null) scope.launch(Dispatchers.IO) { c.close() }
    }

    @Volatile private var running = false
    val active get() = running

    /**
     * The app came back to the front: the link may have died quietly while it was away (the tunnel gives no sign, the service still holds the stream). Asks the service through the tunnel;
     * no answer = cut the connection, the loop reconnects and the replay brings what was missed (messages, cards) into the open chat.
     */
    fun checkAlive() {
        val ch = client ?: return
        scope.launch(Dispatchers.IO) { if (ch.alive()) { tracker.heard(clock()); refreshLink() } else dropConnection() } // an answer proves the link; none: cut it
    }

    /**
     * The phone is on another network now. While the loop waits to try again, the wait ends at once and the pauses start from the beginning
     * (instead of up to 60 s); a connection that claims to be open must prove it ([checkAlive]).
     */
    fun onNetworkChanged() = reconnectNow()

    /**
     * 0.9.4: "connect now" (the app came back to the front, the network changed, the user tapped "disconnected"): a loop that waits to try again tries at once, an open connection must prove itself.
     * False if the loop has ended (stopped, or given up): the caller starts a new one.
     */
    fun reconnectNow(): Boolean {
        if (!running) return false
        if (status is ChatStatus.Reconnecting || status is ChatStatus.NoService) nudge.trySend(Unit) else checkAlive()
        return true
    }

    private val nudge = Channel<Unit>(Channel.CONFLATED)

    /** Waits [ms]; true if a network change ended the wait early. */
    private suspend fun pauseOrNudge(ms: Long): Boolean = coroutineScope {
        val timer = launch { wait(ms) }
        val bell = async { nudge.receive(); timer.cancel(); true }
        timer.join()
        (bell.isCompleted && !bell.isCancelled).also { bell.cancel() }
    }

    /** Cuts the stream as a broken network would; the loop then reconnects. For tests and for "reconnect now". */
    fun dropConnection() {
        runCatching { socket?.close() }
    }

    private suspend fun run() {
        var attempt = 0
        var noService = 0
        while (scope.isActive) {
            attempt++
            if (attempt > 1) {
                if (status !is ChatStatus.NoService) status = ChatStatus.Reconnecting(attempt - 1) // "no service" stays on the screen while the next try waits
                val pause = policy.delayBeforeMs(attempt - 1)
                if (pause > 0 && pauseOrNudge(pause)) attempt = 1 // a new network: try now and start the pauses again
            }
            trying = true
            val opened = try { open() } catch (e: CancellationException) { trying = false; throw e } catch (e: Exception) { SshConn.Opened(null, OpenResult.Failed(e.javaClass.simpleName)) }
            trying = false
            val c = opened.conn
            if (c == null) {
                lastFailedAt = clock() // 0.9.5: the button "Connect again" tells that this attempt did not work
                when (opened.failure) {
                    is OpenResult.AuthFailed, is OpenResult.BadKey -> { status = ChatStatus.Closed("auth"); return }
                    is OpenResult.HostKeyRejected -> { status = ChatStatus.Closed("rejected"); return }
                    else -> continue // network: try again after the pause
                }
            }
            conn = c
            nudge.tryReceive() // a network change from before this connection is no news
            try {
                val online = online(c)
                if (online == Outcome.NO_SERVICE && ++noService >= NO_SERVICE_TRIES) return // 0.9.4: a service that restarts has no token or refuses for a moment; only a few tries in a row end the loop
                if (online != Outcome.NO_SERVICE) noService = 0
                if (online == Outcome.WAS_ONLINE) attempt = 0
            } finally {
                runCatching { c.close() }
                conn = null
                client = null
            }
        }
    }

    private enum class Outcome { WAS_ONLINE, DROPPED, NO_SERVICE }

    private suspend fun online(c: SshConn): Outcome {
        val t = c.exec(tokenCommand)
        val token = t?.takeIf { it.exitCode == 0L }?.output?.trim()
        if (token == null || token.length < MIN_TOKEN) {
            if (t == null) return Outcome.DROPPED
            status = ChatStatus.NoService
            return Outcome.NO_SERVICE
        }
        // No open port of the SSH library: the door lets in only the app's own requests (secret host name), so no other app on the phone can reach the service.
        val door = SecretDoor(SERVICE_PORT) { c.openStream(it) }
        val ch = ChannelClient(door.port, token, hostHeader = previewHost(door.token, door.port), dev = ChatHub.device)
        client = ch
        ch.onBeat = { tracker.heard(clock()) }
        val beat = scope.launch(Dispatchers.IO) {
            while (isActive) {
                delay(heartbeatMs)
                if (!c.alive()) { runCatching { socket?.close() }; return@launch } // a dead connection does not end the read by itself
            }
        }
        var gotSomething = false
        try {
            ch.stream(state.lastSeq, { socket = it }) { e ->
                tracker.heard(clock())
                if (!gotSomething) { gotSomething = true; status = ChatStatus.Online; checkUpdate(ch) }
                handle(e)
                refreshLink()
            }
        } catch (e: ChannelRefused) {
            status = ChatStatus.NoService
            return Outcome.NO_SERVICE
        } catch (_: IOException) {
            // dropped: the loop reconnects
        } finally {
            beat.cancel()
            socket = null
            runCatching { door.close() }
            synchronized(applyOrder) { hold.drain().forEach(::applyEvent) } // what was seen is in the state before `lastSeq` asks for the replay
        }
        return if (gotSomething) Outcome.WAS_ONLINE else Outcome.DROPPED
    }

    // 0.9.5: what moves on the screen holds the list events back (see EventHold); the text of an arriving answer is parsed here, on the stream's thread, while it waits
    private val hold = EventHold<ChannelEvent>()
    private val applyOrder = Any()
    private val releasing = java.util.concurrent.atomic.AtomicBoolean(false)

    internal fun handle(e: ChannelEvent) { // internal: the tests feed events without a connection
        if (e is ChannelEvent.Message && e.sender == Sender.ASSISTANT) io.harnesscontrol.app.md.warmMarkdown(e.text)
        synchronized(applyOrder) { hold.offer(e, holdable(e), UiMotion.holdUntil(), UiMotion.now()).forEach(::applyEvent) }
        if (hold.waiting > 0) scheduleRelease()
    }

    /** What is due now (the movement is over or its cap came). Internal: the tests call it with their own clock. */
    internal fun releaseHeld() = synchronized(applyOrder) { hold.due(UiMotion.holdUntil(), UiMotion.now()).forEach(::applyEvent) }

    private fun scheduleRelease() {
        if (!releasing.compareAndSet(false, true)) return
        scope.launch(Dispatchers.Default) {
            try { while (hold.waiting > 0) { delay((UiMotion.holdUntil() - UiMotion.now()).coerceAtLeast(0L) + 16L); releaseHeld() } }
            finally { releasing.set(false) }
            if (hold.waiting > 0) scheduleRelease() // an event came while the loop was ending
        }
    }

    private fun applyEvent(e: ChannelEvent) {
        when (e) {
            is ChannelEvent.Notice -> if (e.code !in NOTE_CODES) notices[e.session] = e // a refused file is a hint in the conversation (ChatState), not a banner
            is ChannelEvent.StateChanged -> notices.remove(e.session)
            is ChannelEvent.Done -> notices.remove(e.session)
            else -> Unit
        }
        ToolActivityRules.apply(activity, e, System.currentTimeMillis())
        EndedRules.apply(endedAt, e)
        val notice: Notice?
        synchronized(lock) {
            val before = state
            val after = before.apply(e)
            notice = noticeFor(before, e) ?: before.doneNotice(e)
            after.changedSince(before).forEach { (session, item) -> history.append(key(session), item) }
            state = after
        }
        notice?.let(notify)
        try { onEvent(e) } catch (_: Exception) { /* a display of its own must never stop the stream */ }
        if (e is ChannelEvent.CardResolved && !NotifyRules.openCardLeft(state.items(e.session))) onResolved(e.session)
    }

    /** Debug demo only: puts a message of another person into a chat, as a shared chat would deliver it. */
    fun demoMessage(session: String, item: Item) = addLocal(session, item)

    private fun addLocal(session: String, item: Item) {
        synchronized(lock) {
            state = state.withLocal(session, item)
            history.append(key(session), item)
        }
    }

    private fun newId() = Cids.fresh()

    private fun sender(noteLong: (String, Int) -> String, noteFile: (String, String) -> String): ChatSend? =
        client?.let { ch -> ChatSend(ch, { sftp() }, noteLong, noteFile) }

    private var sftpClient: SftpClient? = null

    /** The file channel of this connection (opened once, reopened if it closed). Null if offline or the server has none. */
    suspend fun sftp(): SftpClient? {
        val c = conn ?: return null
        sftpClient?.takeIf { it.isOpen }?.let { return it }
        return c.sftp().also { sftpClient = it }
    }

    /** Runs on a background thread whatever thread calls it: the sockets of the transfer must not be used on Android's main thread. [cid]: the id of this send; a caller that may try the same thing again (the share) gives the same one every time, else a new one is made. */
    suspend fun sendText(session: String, text: String, cid: String? = null, noteLong: (String, Int) -> String): SendOutcome = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val s = sender(noteLong) { _, _ -> "" } ?: return@withContext SendOutcome.Failed("network")
        val out = try { s.text(session, text, cid ?: newId()) } catch (e: CancellationException) { throw e } catch (e: TransferFailed) { SendOutcome.Failed("file:" + e.what) } catch (e: java.io.IOException) { SendOutcome.Failed("network") } catch (e: Exception) { SendOutcome.Failed("error:" + e.javaClass.simpleName) }
        if (out is SendOutcome.Sent) addLocal(session, out.item)
        if (out is SendOutcome.Failed && out.reason == "refused:session_ended") handle(ChannelEvent.StateChanged(-1, session, RunState.ENDED)) // the answer says it even if the state event was missed
        if (out is SendOutcome.Failed && out.reason == "refused:no_hook_state") notices[session] = ChannelEvent.Notice(-1, session, "no_hook_state", "") // the same hint as the event
        out
    }

    suspend fun sendFile(session: String, src: ByteSource, name: String, noteFile: (String, String) -> String, mime: String = "application/octet-stream", caption: String = "", cid: String? = null, onProgress: (Long, Long) -> Unit): SendOutcome = kotlinx.coroutines.withContext(Dispatchers.IO) {
        val s = sender({ _, _ -> "" }, noteFile) ?: return@withContext SendOutcome.Failed("network")
        val out = try { s.file(session, src, name, cid ?: newId(), onProgress, mime, caption) } catch (e: CancellationException) { throw e } catch (e: TransferFailed) { SendOutcome.Failed("file:" + e.what) } catch (e: java.io.IOException) { SendOutcome.Failed("network") } catch (e: Exception) { SendOutcome.Failed("error:" + e.javaClass.simpleName) }
        if (out is SendOutcome.Sent) addLocal(session, out.item)
        out
    }

    /** Answers a card; the card changes when the service reports it (choice_resolved), not here. */
    suspend fun answer(card: Card, a: CardDraft.Answer): CardProblem? {
        problems.remove(card.id)
        if (!card.actionable) return CardProblem.TERMINAL_ONLY.also { problems[card.id] = it } // never sent: the service would refuse it (409 terminal_only)
        val ch = client ?: return CardProblem.OFFLINE.also { problems[card.id] = it }
        val r = kotlinx.coroutines.withContext(Dispatchers.IO) { ch.choose(card.id, a.selected, a.custom) }
        problemOf(r)?.let { problems[card.id] = it; return it }
        markAnswered(card, a)
        return null
    }

    /** what was sent stays visible on the card at once (ticks and own text); the report of the service (choice_resolved) replaces it. */
    private fun markAnswered(card: Card, a: CardDraft.Answer) {
        val cur = synchronized(lock) { state.items(card.session).firstOrNull { it.id == card.id } as? CardItem } ?: return
        if (cur.resolution == null) addLocal(card.session, CardItem(cur.id, cur.ts, cur.card, Resolution("app", a.selected, a.custom)))
    }

    /**
     * Tells the service what became of an approved `request_secret` card (the vault part of the app wrote the value to the server itself, or could not):
     * [status] is one of [SECRET_STATUSES]; the value is not part of it. Null = the service has it, else why not.
     */
    suspend fun reportSecret(card: Card, status: String): CardProblem? {
        val ch = client ?: return CardProblem.OFFLINE
        return kotlinx.coroutines.withContext(Dispatchers.IO) {
            val r = try { ch.call("POST", "/v1/send", KanalV1.secretResult(card.id, status)) } catch (e: IOException) { return@withContext CardProblem.OFFLINE }
            val j = r.json
            problemOf(SendResult(j?.optBoolean("ok") == true, j?.takeIf { it.has("error") }?.optString("error"), j?.takeIf { it.has("detail") }?.optString("detail"), null, r.status))
        }
    }

    /** Chats were removed for good: tells the service to forget those of them whose session it reported ended. Quiet: a refusal or no connection changes nothing here. */
    fun forgetEnded(sessions: Collection<String>) {
        val ch = client ?: return
        val targets = forgetTargets(sessions, state.instances).takeIf { it.isNotEmpty() } ?: return
        scope.launch(Dispatchers.IO) { forgetAll(targets, ch::forget) }
    }

    suspend fun stopInstance(session: String): Boolean = client?.let { ch -> kotlinx.coroutines.withContext(Dispatchers.IO) { ch.stop(session).ok } } ?: false

    /** A file of the chat (picture or file) on the phone: from [dir] if it is there, else fetched from the service. Null if offline or the service does not give it. */
    suspend fun fetchFile(dir: java.io.File, session: String, att: Attachment, onProgress: (Long, Long) -> Unit = { _, _ -> }): java.io.File? {
        val id = att.fileId ?: return null
        val f = chatFile(dir, id, att.name)
        if (f.isFile) return f
        val ch = client ?: return null
        f.parentFile?.mkdirs()
        return try { kotlinx.coroutines.withContext(Dispatchers.IO) { ch.download(session, id, f, onProgress) }; f } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
    }

    /** Like [fetchFile], but says WHY there is no file: [FileFetch.Gone] when the service answers 404 (it keeps files seven days), [FileFetch.Offline] for everything else (no connection, cut, checksum). */
    suspend fun fetchFileOutcome(dir: java.io.File, session: String, att: Attachment, onProgress: (Long, Long) -> Unit = { _, _ -> }): FileFetch {
        val id = att.fileId ?: return FileFetch.Gone
        val f = chatFile(dir, id, att.name)
        if (f.isFile) return FileFetch.Ok(f)
        val ch = client ?: return FileFetch.Offline
        f.parentFile?.mkdirs()
        return try { kotlinx.coroutines.withContext(Dispatchers.IO) { ch.download(session, id, f, onProgress) }; FileFetch.Ok(f) } catch (e: CancellationException) { throw e } catch (e: TransferFailed) { fetchFailure(e.what) } catch (_: Exception) { FileFetch.Offline }
    }

    /** Whether the service still has the file of [att]: true / false by its answer, null if it cannot be told now (no connection, no answer). Fetches one byte, stores nothing. */
    suspend fun fileStillThere(session: String, att: Attachment): Boolean? {
        val id = att.fileId ?: return false
        val ch = client ?: return null
        return kotlinx.coroutines.withContext(Dispatchers.IO) { ch.fileStillThere(session, id) }
    }

    /** Downloads [remotePath] to [target] (resumable); throws [TransferFailed] or an I/O error. */
    suspend fun download(remotePath: String, target: java.io.File, onProgress: (Long, Long) -> Unit): java.io.File {
        val s = sftp() ?: throw TransferFailed("nofiles")
        return Transfer.download(s, remotePath, target, onProgress)
    }

    /** Files in the fixed folder of an instance. */
    suspend fun files(session: String): List<RemoteFile> {
        val s = sftp() ?: return emptyList()
        return Transfer.list(s, Transfer.instanceFolder(Transfer.home(s), session))
    }

    /** Remote path of the instance folder (for showing and for downloads). */
    suspend fun folder(session: String): String? = sftp()?.let { Transfer.instanceFolder(Transfer.home(it), session) }

    /** Detecting and starting assistants on this server, over the open SSH connection. */
    fun sessionService() = io.harnesscontrol.app.sessions.SessionService(exec = { cmd -> conn?.exec(cmd, 30_000) })

    /** What this server offers for sharing; a demo stand-in replaces it while the channel service cannot share yet. */
    @Volatile var sharingOverride: io.harnesscontrol.app.share.SharingBackend? = null

    fun sharing(): io.harnesscontrol.app.share.SharingBackend = sharingOverride ?: client?.let { io.harnesscontrol.app.share.HttpSharing(it) } ?: OfflineSharing

    /** Ports the user's own programs listen on, on the server (for the preview). Empty if offline. */
    suspend fun listeningPorts(): List<io.harnesscontrol.app.preview.Listening> =
        conn?.exec(io.harnesscontrol.app.preview.LISTEN_COMMAND)?.output?.let { parseListening(it) }.orEmpty()

    /** The door to [port] on the server; it lives until [io.harnesscontrol.app.preview.SecretDoor.close]. Null if offline. */
    suspend fun openPreview(port: Int): io.harnesscontrol.app.preview.SecretDoor? {
        val c = conn ?: return null
        return kotlinx.coroutines.withContext(Dispatchers.IO) { io.harnesscontrol.app.preview.SecretDoor(port) { c.openStream(it) } }
    }

    /** The history changed on disk (a backup was restored): show it. */
    fun reloadHistory() {
        synchronized(lock) { state = ChatState(state.lastSeq, state.instances, loadHistory()) }
    }

    /** Everything in the history for [session] is removed (the server keeps nothing). */
    fun clearHistory(session: String) {
        synchronized(lock) {
            history.delete(key(session))
            state = ChatState(state.lastSeq, state.instances, state.timeline - session)
        }
    }

    companion object {
        const val SERVICE_PORT = 7437
        const val MIN_TOKEN = 32
        const val NO_SERVICE_TRIES = 6
        const val LINK_TICK_MS = 1_000L

        /** The service is installed for the user (~/.local/bin) and a command from an exec channel does not see that folder in its PATH. */
        const val TOKEN_COMMAND = "PATH=\"\$HOME/.local/bin:\$PATH\" hc-channeld token"
    }
}

private object OfflineSharing : io.harnesscontrol.app.share.SharingBackend {
    private val no = io.harnesscontrol.app.share.ShareResult.Failed("network")
    override suspend fun createInvite(grants: List<io.harnesscontrol.app.share.Grant>, ttlSeconds: Long) = no
    override suspend fun redeem(token: String, device: io.harnesscontrol.app.share.DeviceInfo) = no
    override suspend fun pendingRequests() = no
    override suspend fun resolve(requestId: String, approve: Boolean, grants: List<io.harnesscontrol.app.share.Grant>?) = no
    override suspend fun members(session: String) = no
    override suspend fun revoke(deviceId: String, session: String?) = no
    override suspend fun setInstanceProfile(session: String, profile: io.harnesscontrol.app.share.Profile) = no
    override suspend fun setMyProfile(deviceId: String, profile: io.harnesscontrol.app.share.Profile) = no
}
