package io.harnesscontrol.app.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.harnesscontrol.app.HoldService
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.AesGcmBox
import io.harnesscontrol.app.chat.CardDraft
import io.harnesscontrol.app.chat.CardProblem
import io.harnesscontrol.app.chat.ChatAction
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatReconnect
import io.harnesscontrol.app.chat.ChatNotifier
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ChatStatus
import io.harnesscontrol.app.chat.NoticeKind
import io.harnesscontrol.app.chat.SendOutcome
import io.harnesscontrol.app.chat.TransferFailed
import io.harnesscontrol.app.chat.UriSource
import io.harnesscontrol.app.chat.ServerChat
import io.harnesscontrol.app.core.AuthorizedKeys
import io.harnesscontrol.app.core.Backup
import io.harnesscontrol.app.core.BackupData
import io.harnesscontrol.app.core.BackupError
import io.harnesscontrol.app.core.BackupException
import io.harnesscontrol.app.core.BackupHost
import io.harnesscontrol.app.core.BackupKey
import io.harnesscontrol.app.core.applyExtras
import io.harnesscontrol.app.core.DuplicateMode
import io.harnesscontrol.app.core.Endpoint
import io.harnesscontrol.app.core.endpoints
import io.harnesscontrol.app.core.ImportPlan
import io.harnesscontrol.app.core.KeyKind
import io.harnesscontrol.app.core.KnownKey
import io.harnesscontrol.app.core.applyImport
import io.harnesscontrol.app.core.keyCore
import io.harnesscontrol.app.core.pickReachable
import io.harnesscontrol.app.core.planImport
import io.harnesscontrol.app.core.HostKeyPolicy
import io.harnesscontrol.app.core.HostKeyQuestion
import io.harnesscontrol.app.core.classifyConnectError
import io.harnesscontrol.app.core.KeyIndex
import io.harnesscontrol.app.core.KnownHosts
import io.harnesscontrol.app.core.PtySize
import io.harnesscontrol.app.core.serverIdentity
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.ServerStore
import io.harnesscontrol.app.core.StoredKey
import io.harnesscontrol.app.core.Tmux
import io.harnesscontrol.app.keys.BiometricGate
import io.harnesscontrol.app.keys.DeviceIdentity
import io.harnesscontrol.app.keys.DeviceKey
import io.harnesscontrol.app.changes.ChangeKind
import io.harnesscontrol.app.changes.DiffText
import io.harnesscontrol.app.changes.FileChange
import io.harnesscontrol.app.changes.GitStatus
import io.harnesscontrol.app.changes.parseDiff
import io.harnesscontrol.app.changes.parseRoot
import io.harnesscontrol.app.changes.parseStatus
import io.harnesscontrol.app.overview.FiveHour
import io.harnesscontrol.app.overview.LIMITS_COMMAND
import io.harnesscontrol.app.overview.HEALTH_COMMAND
import io.harnesscontrol.app.overview.Health
import io.harnesscontrol.app.overview.parseHealth
import io.harnesscontrol.app.overview.RESOURCES_COMMAND
import io.harnesscontrol.app.overview.Resources
import io.harnesscontrol.app.overview.SessionState
import io.harnesscontrol.app.overview.captureCommand
import io.harnesscontrol.app.overview.parseCaptures
import io.harnesscontrol.app.overview.parseFiveHour
import io.harnesscontrol.app.overview.parseResources
import io.harnesscontrol.app.quick.QuickCommand
import io.harnesscontrol.app.quick.QuickStore
import io.harnesscontrol.app.quick.sendCommand
import io.harnesscontrol.app.quick.sent
import io.harnesscontrol.app.sessions.Remembered
import io.harnesscontrol.app.sessions.SessionUsage
import io.harnesscontrol.app.sessions.StartOptions
import io.harnesscontrol.app.sessions.StartPrefs
import io.harnesscontrol.app.sessions.parseUsage
import io.harnesscontrol.app.sessions.statusLineMissing
import io.harnesscontrol.app.sessions.usageReadCommand
import io.harnesscontrol.app.sessions.TmuxRef
import io.harnesscontrol.app.sessions.DetectedSession
import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.HarnessProfile
import io.harnesscontrol.app.sessions.StartOutcome
import io.harnesscontrol.app.sessions.defaultSessionName
import io.harnesscontrol.app.share.DeviceInfo
import io.harnesscontrol.app.share.FakeSharing
import io.harnesscontrol.app.share.GuestConnection
import io.harnesscontrol.app.share.GuestConnector
import io.harnesscontrol.app.share.GuestGrants
import io.harnesscontrol.app.share.JoinOutcome
import io.harnesscontrol.app.share.JoinRequest
import io.harnesscontrol.app.share.Member
import io.harnesscontrol.app.share.PinnedVerifier
import io.harnesscontrol.app.share.Profile
import io.harnesscontrol.app.share.ProfileStore
import io.harnesscontrol.app.share.HttpSharing
import io.harnesscontrol.app.share.joinServer
import io.harnesscontrol.app.chat.ChannelClient
import io.harnesscontrol.app.preview.SecretDoor
import io.harnesscontrol.app.preview.previewHost
import io.harnesscontrol.app.share.Grant
import io.harnesscontrol.app.share.Invite
import io.harnesscontrol.app.share.InviteLink
import io.harnesscontrol.app.share.FingerprintShort
import io.harnesscontrol.app.share.ServerInvite
import io.harnesscontrol.app.share.ShareResult
import io.harnesscontrol.app.keys.HistoryKey
import io.harnesscontrol.app.keys.KeyCancelled
import io.harnesscontrol.app.keys.KeyInvalidated
import io.harnesscontrol.app.keys.KeyVault
import io.harnesscontrol.app.keys.PromptTexts
import io.harnesscontrol.app.ssh.Auth
import io.harnesscontrol.app.ssh.EcSignerHandler
import io.harnesscontrol.app.ssh.OpenResult
import io.harnesscontrol.app.ssh.SshConn
import io.harnesscontrol.app.ssh.SshLink
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.util.UUID

sealed interface Screen {
    data object List : Screen
    class Edit(val server: Server?) : Screen
    data object Keys : Screen
    data object Backup : Screen
    data object Settings : Screen
    data object Terminal : Screen
    data object Chats : Screen
    data object Share : Screen
    data object InviteCreate : Screen
    data object Scan : Screen
    class Sessions(val serverId: String) : Screen
    class NewSession(val serverId: String) : Screen
    class Changes(val serverId: String, val folder: String) : Screen
    class Preview(val ref: ChatRef, val port: Int) : Screen
    class Chat(val ref: ChatRef) : Screen
}

/** The user is asked to type a secret that is never stored (password or key passphrase). */
class SecretPrompt(val forPassphrase: Boolean, val serverName: String) {
    val answer = CompletableDeferred<String?>()
}

class PendingHostKey(val question: HostKeyQuestion) {
    val answer = CompletableDeferred<Boolean>()
}

/** [code] is one of: rejected, auth, badkey, cancelled, invalidated, nokey, timeout, refused, or raw connection details; [detail] is the raw text behind timeout/refused. */
/** A file on its way: [up] = to the server. */
class TransferUi(val name: String, val up: Boolean, val done: Long, val total: Long)

class ConnectError(val server: Server, val code: String, val detail: String? = null)

/** After a password login: offer to put the phone's key on the server. */
class KeyOffer(val server: Server) {
    var busy by mutableStateOf(false)
    var result by mutableStateOf<Boolean?>(null) // null = not asked yet, true = done, false = failed
}

enum class Reach { UP, UP_SECOND, DOWN }

sealed interface ImportState {
    class NeedPassword(val bytes: ByteArray, val wrong: Boolean, val file: File?) : ImportState
    class Preview(val data: BackupData, val plan: ImportPlan, val file: File?) : ImportState
    class Failed(val message: Int) : ImportState
    class Done(val servers: Int, val keys: Int, val chats: Int = 0, val vault: Int = -1, val vaultLeftOut: Boolean = false) : ImportState
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val dir: File = app.filesDir
    private val serverStore = ServerStore(File(dir, "servers.json"))
    private val knownHosts = KnownHosts(File(dir, "known_hosts.json"))
    init { // the ways of each server are one group for the host key check; the last good way is remembered over a restart
        knownHosts.routeGroups = { servers.map { it.endpoints() } }
        io.harnesscontrol.app.ssh.Routes.memory = io.harnesscontrol.app.ssh.RouteMemory(File(dir, "last_route.json"))
    }
    private val guestGrants = GuestGrants(File(dir, "guests.json"))
    private val profiles = ProfileStore(File(dir, "profiles.json"))
    private val quickStore = QuickStore(File(dir, "quick.json"))
    private val bgStore = io.harnesscontrol.app.core.ChatBgStore(File(dir, "chatbg.json"))
    val imageDir: File get() = dir
    val vault = KeyVault(KeyIndex(File(dir, "keys.json"))) {
        PromptTexts(app.getString(R.string.biometric_title), app.getString(R.string.cancel))
    }

    /** Set by the activity; it is needed to show the fingerprint prompt. */
    var gate: BiometricGate? = null

    var servers by mutableStateOf(serverStore.load())
        private set
    var keys by mutableStateOf<List<StoredKey>>(vault.keys)
        private set
    var screen by mutableStateOf<Screen>(if (Sessions.live != null) Screen.Terminal else if (servers.isNotEmpty()) Screen.Chats else Screen.List) // the session outlives the activity
    val live get() = Sessions.live
    var connecting by mutableStateOf(false)
        private set
    var error by mutableStateOf<ConnectError?>(null)
    var secretPrompt by mutableStateOf<SecretPrompt?>(null)
        private set
    var hostKey by mutableStateOf<PendingHostKey?>(null)
        private set
    var deleted by mutableStateOf<Server?>(null)
        private set

    private val prefs = app.getSharedPreferences("hc", Context.MODE_PRIVATE)

    /** Look and preview choices of the settings page. */
    val display = DisplaySettings(io.harnesscontrol.app.keys.PrefsText(prefs, "display_"))

    /** Dictation and reading aloud of the chat. */
    val voice = io.harnesscontrol.app.voice.VoiceHub(app, prefs)

    override fun onCleared() { voice.shutdown(); super.onCleared() }

    init {
        ChatHub.init(File(dir, "history"), AesGcmBox { HistoryKey.get() })
        io.harnesscontrol.app.chat.NetWatch.start(app) { ChatHub.onNetworkChanged(); viewModelScope.launch { reconnectChats() } } // 0.9.4: a connection that ended starts again
        io.harnesscontrol.app.chat.LiveStatus.init(app) // 0.9.2 C
        if (ChatHub.notifier == null) {
            val n = ChatNotifier(app)
            ChatHub.notifier = { serverId, serverName, notice -> if (ChatHub.shouldShow(ChatRef(serverId, notice.session))) n.show(serverId, serverName, notice) }
            ChatHub.dismisser = { ref, kind -> n.dismiss(ref.serverId, ref.session, kind) }
        }
    }

    /** The battery assistant card: shown while the app is not exempt from battery saving and the user did not wave it away. */
    var batteryHint by mutableStateOf(false)
        private set

    fun refreshBattery() {
        batteryHint = !prefs.getBoolean("battery_dismissed", false) && !isBatteryExempt(getApplication())
    }

    fun dismissBatteryHint() {
        prefs.edit().putBoolean("battery_dismissed", true).apply()
        batteryHint = false
    }

    /** Set by the activity: the window area for the terminal screen, so the shell can be given its real size before it starts. */
    var viewport: Viewport? = null

    private var job: Job? = null

    // --- reachability dot of the server list (absent = still checking)
    var reach by mutableStateOf<Map<String, Reach>>(emptyMap())
        private set

    fun refreshReach() {
        servers.forEach { s ->
            viewModelScope.launch {
                val ep = pickReachable(s)
                val state = when (ep) { null -> Reach.DOWN; Endpoint(s.host, s.port) -> Reach.UP; else -> Reach.UP_SECOND }
                reach = reach + (s.id to state)
            }
        }
    }

    // --- key by one tap
    var keyOffer by mutableStateOf<KeyOffer?>(null)
        private set

    fun dismissKeyOffer(never: Boolean) {
        val o = keyOffer ?: return
        if (never) saveServer(o.server.copy(offerKey = false))
        keyOffer = null
    }

    /** Puts the phone's key into the server's key file over the open connection, then makes the server use the key. */
    fun enrollKey() {
        val o = keyOffer ?: return
        o.busy = true
        viewModelScope.launch {
            try {
                val key = vault.keys.firstOrNull { it.kind == KeyKind.KEYSTORE_EC } ?: vault.keys.firstOrNull()
                    ?: vault.generateEc(Build.MODEL.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "phone" }, gate).also { refreshKeys() }
                val r = Sessions.live?.exec(AuthorizedKeys.command(key.publicLine))
                if (r?.exitCode == 0L) {
                    saveServer(o.server.copy(keyId = key.id))
                    o.result = true
                } else {
                    o.result = false
                }
            } catch (e: Exception) {
                o.result = false
            } finally {
                o.busy = false
            }
        }
    }

    fun closeKeyOffer() {
        keyOffer = null
    }

    // --- backup
    var backupMessage by mutableStateOf<Int?>(null)
    var importState by mutableStateOf<ImportState?>(null)
    var backupBusy by mutableStateOf(false)
        private set

    private fun host(serverId: String): Pair<String, Int>? = serverId.lastIndexOf(':').takeIf { it > 0 }?.let { serverId.substring(0, it) to (serverId.substring(it + 1).toIntOrNull() ?: return null) }

    /** Pins, bots, backgrounds, providers, settings and (with its own password) the vault: see PhoneExtras. */
    private val phoneExtras by lazy { PhoneExtras(getApplication(), dir, prefs, profiles, bgStore, voice, display, { io.harnesscontrol.app.core.BackupProfile("", myName, null, myPicture) }, ::saveMyProfile) { listTick++; bgTick++; profileTick++ } }

    /** True after an import was tried with a wrong password for the vault block: nothing was changed. */
    var importVaultWrong by mutableStateOf(false)

    /** The file content for a backup. Keys that live only in the Keystore cannot be taken; imported ones only with [password]. [vaultPassword] (its own, not [password]): without one the vault stays out of the file. */
    suspend fun buildBackup(withSecrets: Boolean, password: CharArray?, withKeyText: Boolean = true, vaultPassword: CharArray? = null): ByteArray {
        backupBusy = true
        try {
            val bkeys = vault.keys.map { k ->
                val text = if (withSecrets && withKeyText && k.kind == KeyKind.IMPORTED) (vault.authFor(k, null, gate) as? Auth.KeyText)?.text else null
                BackupKey(k.id, k.label, k.publicLine, k.needsPassphrase, text)
            }
            val hosts = knownHosts.all().map { (id, ks) -> BackupHost(id, ks) }
            val history = if (withSecrets) ChatHub.history?.loadAll().orEmpty() else emptyMap() // chats are private: only into the encrypted file
            val quick = if (withSecrets) quickStore.all() else emptyMap() // buttons may hold anything: only into the encrypted file
            val start = startPrefs.export({ id -> servers.firstOrNull { it.id == id && !it.guest }?.let(::serverIdentity) }, withText = withSecrets) // free text of the start dialog only into the encrypted file
            val data = BackupData(Instant.now().toString(), servers.filter { !it.guest }, bkeys, hosts, history, quick, start, phoneExtras.collect(vaultPassword))
            return withContext(Dispatchers.Default) { Backup.encode(data, if (withSecrets) password else null) }
        } finally {
            backupBusy = false
        }
    }

    /** A file was picked or handed to the app: look inside (asks for the password if it is encrypted). [file] is deleted when the import ends. */
    fun startImport(bytes: ByteArray, file: File? = null) {
        viewModelScope.launch {
            val encrypted = try { Backup.isEncrypted(bytes) } catch (e: BackupException) { fail(e, file); return@launch }
            if (encrypted) importState = ImportState.NeedPassword(bytes, false, file) else open(bytes, null, file)
        }
    }

    fun importPassword(state: ImportState.NeedPassword, password: CharArray) {
        viewModelScope.launch { open(state.bytes, password, state.file, state) }
    }

    private fun fail(e: BackupException, file: File?) {
        file?.delete()
        importState = ImportState.Failed(if (e.error == BackupError.UNSUPPORTED_VERSION) R.string.import_err_version else R.string.import_err_notabackup)
    }

    private suspend fun open(bytes: ByteArray, password: CharArray?, file: File?, previous: ImportState.NeedPassword? = null) {
        backupBusy = true
        try {
            val data = withContext(Dispatchers.Default) { Backup.decode(bytes, password) }
            val plan = planImport(data, servers, vault.keys.associate { keyCore(it.publicLine) to it.id })
            importState = ImportState.Preview(data, plan, file)
        } catch (e: BackupException) {
            if (e.error == BackupError.WRONG_PASSWORD_OR_DAMAGED && previous != null) importState = ImportState.NeedPassword(bytes, true, file) else fail(e, file)
        } finally {
            backupBusy = false
        }
    }

    fun cancelImport() {
        importVaultWrong = false
        (importState as? ImportState.Preview)?.file?.delete()
        (importState as? ImportState.NeedPassword)?.file?.delete()
        importState = null
    }

    fun applyImport(state: ImportState.Preview, mode: DuplicateMode, vaultPassword: CharArray? = null) {
        viewModelScope.launch {
            backupBusy = true
            try {
                val extras = try { applyExtras(state.data.extras, vaultPassword, phoneExtras) } catch (_: BackupException) { importVaultWrong = true; return@launch } // before anything else: a wrong vault password changes nothing
                importVaultWrong = false
                val keyMap = mutableMapOf<String, String>()
                var added = 0
                for (k in state.plan.newKeys) {
                    try {
                        keyMap[k.id] = vault.restoreImported(k.label, k.privateText!!, k.needsPassphrase, k.publicLine, gate).id
                        added++
                    } catch (_: KeyCancelled) {
                        // the user declined the fingerprint for this key: it is left out, its servers ask for a password
                    }
                }
                refreshKeys()
                servers = applyImport(state.plan, mode, servers, keyMap) { UUID.randomUUID().toString() }
                serverStore.save(servers)
                state.data.hosts.forEach { h ->
                    val (hostName, port) = host(h.server) ?: return@forEach
                    h.keys.forEach { knownHosts.trust(hostName, port, KnownKey(it.type, it.fingerprint), replace = false) }
                }
                val chats = ChatHub.history?.merge(state.data.history) ?: 0
                quickStore.merge(state.data.quick); quickTick++
                startPrefs.importFrom(state.data.start) { identity -> servers.firstOrNull { serverIdentity(it) == identity }?.id }
                if (chats > 0) ChatHub.chats.values.forEach { it.reloadHistory() }
                state.file?.delete()
                importState = ImportState.Done(state.plan.newServers.size + if (mode == DuplicateMode.MERGE) state.plan.duplicates.size else 0, added, chats, extras.vaultRestored, extras.vaultLeftOut)
            } finally {
                backupBusy = false
            }
        }
    }

    // --- servers ---
    fun saveServer(s: Server) {
        servers = if (servers.any { it.id == s.id }) servers.map { if (it.id == s.id) s else it } else servers + s
        serverStore.save(servers)
    }

    fun deleteServer(s: Server) {
        servers = servers.filter { it.id != s.id }
        serverStore.save(servers)
        deleted = s
    }

    fun undoDelete() {
        deleted?.let { saveServer(it) }
        deleted = null
    }

    fun deleteShown() {
        deleted = null
    }

    // --- keys ---
    fun refreshKeys() {
        keys = vault.keys
    }

    fun deleteKey(k: StoredKey) {
        vault.delete(k)
        servers = servers.map { if (it.keyId == k.id) it.copy(keyId = null) else it }
        serverStore.save(servers)
        refreshKeys()
    }

    // --- connecting ---
    private suspend fun ask(forPassphrase: Boolean, name: String): String? {
        val p = SecretPrompt(forPassphrase, name)
        secretPrompt = p
        return p.answer.await().also { secretPrompt = null }
    }

    /** What a login needs, asked for here: password, passphrase, fingerprint. Null if the user declined or the key is gone ([error] says which). */
    private class Login(val auth: Auth, val handler: EcSignerHandler?, val usesKey: Boolean)

    private suspend fun login(server: Server): Login? {
        if (server.keyId == DeviceKey.KEY_ID) { // a guest: the key of this phone, in the Keystore
            val h = withContext(Dispatchers.IO) { DeviceKey.handler() }
            return Login(Auth.Handler(h), h, true)
        }
        val key = server.keyId?.let { id -> vault.keys.firstOrNull { it.id == id } }
        if (server.keyId != null && key == null) {
            error = ConnectError(server, "nokey")
            return null
        }
        if (key == null) return Login(Auth.Password(ask(false, server.name) ?: return null), null, false)
        val pass = if (key.needsPassphrase) ask(true, server.name) ?: return null else null
        val auth = vault.authFor(key, pass, gate)
        return Login(auth, (auth as? Auth.Handler)?.handler as? EcSignerHandler, true)
    }

    private val askHostKey: suspend (HostKeyQuestion) -> Boolean = { q ->
        val p = PendingHostKey(q)
        hostKey = p
        p.answer.await().also { hostKey = null }
    }

    fun connect(server: Server) {
        if (connecting) return
        connecting = true
        error = null
        job = viewModelScope.launch {
            var handler: EcSignerHandler? = null
            try {
                val login = login(server) ?: return@launch
                handler = login.handler
                val auth = login.auth
                val ep = pickReachable(server) ?: Endpoint(server.host, server.port) // the first of the two addresses that answers
                val verifier = HostKeyPolicy(knownHosts, ep.host, ep.port, askHostKey)
                val size = viewport?.let { terminalSizeFor(it, display.terminalFont) } ?: PtySize.FALLBACK
                val tmuxName = if (server.tmux) Tmux.SESSION else null
                when (val r = SshLink.open(ep.host, ep.port, server.user, auth, verifier, size.cols, size.rows, tmuxSession = tmuxName)) {
                    is OpenResult.Ok -> {
                        val app = getApplication<Application>()
                        // The login is kept in memory for the life of this session so a dropped connection can be reopened; it is never written to disk.
                        val reopen: suspend (PtySize) -> OpenResult = { sz ->
                            val e2 = pickReachable(server) ?: ep // the network may have changed: home or on the road
                            SshLink.open(e2.host, e2.port, server.user, auth, HostKeyPolicy(knownHosts, e2.host, e2.port) { false }, sz.cols, sz.rows, RECONNECT_TIMEOUT_MS, tmuxName)
                        }
                        Sessions.live?.close()
                        Sessions.live = LiveTerminal("${server.name} (${server.user})", r.link, Sessions.scope, size, reopen, onEnded = { if (!ChatHub.anyActive) HoldService.stop(app) })
                            .also { if (r.tmuxMissing) it.notice = R.string.notice_no_tmux }
                        terminalOf = null
                        terminalBack = null
                        HoldService.start(app)
                        screen = Screen.Terminal
                        if (!login.usesKey && server.offerKey) keyOffer = KeyOffer(server)
                    }
                    is OpenResult.HostKeyRejected -> error = ConnectError(server, "rejected")
                    is OpenResult.AuthFailed -> error = ConnectError(server, if (handler?.cancelled == true) "cancelled" else "auth")
                    is OpenResult.BadKey -> error = ConnectError(server, "badkey")
                    is OpenResult.Failed -> error = classifyConnectError(r.detail)?.let { ConnectError(server, it, r.detail) } ?: ConnectError(server, r.detail)
                }
            } catch (e: KeyCancelled) {
                error = ConnectError(server, "cancelled")
            } catch (e: KeyInvalidated) {
                error = ConnectError(server, "invalidated")
            } finally {
                connecting = false
            }
        }
    }

    // --- chats
    private val chatLogins = mutableMapOf<String, Login>()

    /** The terminal on screen belongs to this instance (the Chat/Terminal toggle); null = an ordinary server terminal. */
    var terminalOf by mutableStateOf<ChatRef?>(null)
        private set

    /** Where the back button of an instance's or a session's terminal leads; null = an ordinary server terminal. */
    var terminalBack by mutableStateOf<Screen?>(null)
        private set

    fun refreshHold() {
        val app = getApplication<Application>()
        if (Sessions.live != null || ChatHub.anyActive) HoldService.start(app) else HoldService.stop(app)
    }

    /** Logs in to [server] for chats (a connection of its own, kept open and reopened by itself) and shows its instances. */
    fun startChat(server: Server) {
        if (ChatHub.chats[server.id]?.active == true || server.id in chatStarting) return
        chatStarting += server.id
        viewModelScope.launch {
            try {
                val login = login(server) ?: return@launch
                chatLogins[server.id] = login
                var first = true // only the first login may ask about an unknown server fingerprint; later ones run in the background
                val open: suspend () -> SshConn.Opened = {
                    val ep = pickReachable(server) ?: Endpoint(server.host, server.port) // home or on the road
                    val ask: suspend (HostKeyQuestion) -> Boolean = if (first) askHostKey else { _ -> false }
                    SshConn.open(ep.host, ep.port, server.user, login.auth, HostKeyPolicy(knownHosts, ep.host, ep.port, ask)).also { if (it.conn != null) first = false }
                }
                val chat = ServerChat(
                    serverIdentity(server), server.name, Sessions.scope, ChatHub.history!!, open,
                    notify = { n -> ChatHub.notifier?.invoke(server.id, server.name, n) },
                    onResolved = { session -> ChatHub.dismisser?.invoke(ChatRef(server.id, session), NoticeKind.CHOICE) },
                    onStopped = { refreshHold() },
                    onEvent = { io.harnesscontrol.app.chat.LiveStatus.onEvent(server.id, it) }, // 0.9.2 C: W2 live display, W4 widget and conversation shortcuts
                    onLink = { io.harnesscontrol.app.chat.LiveStatus.onLink(server.id, it) }, // 0.9.5: no "working" in the status bar or the widget while the link is not proven
                    updatePolicy = updatePolicyFor(getApplication(), prefs),
                )
                if (demoSharing) chat.sharingOverride = demoFakes.getOrPut(server.id) { FakeSharing() }
                ChatHub.put(server.id, chat)
                setChatOn(server.id, true)
                chat.start()
                refreshHold()
            } catch (e: KeyCancelled) {
                error = ConnectError(server, "cancelled")
            } catch (e: KeyInvalidated) {
                error = ConnectError(server, "invalidated")
            } finally {
                chatStarting -= server.id
            }
        }
    }

    private val chatStarting = mutableSetOf<String>()

    /** The servers whose chat the user had on; kept over a restart of the process, so that the chat connects by itself again (0.9.4). */
    private fun chatOn(): Set<String> = prefs.getStringSet("chat_on", emptySet()).orEmpty()
    private fun setChatOn(id: String, on: Boolean) { prefs.edit().putStringSet("chat_on", if (on) chatOn() + id else chatOn() - id).apply() }

    /**
     * 0.9.4: the app is in front again, the network changed, or the user tapped "disconnected" ([only] = that server): every chat that is not up is brought up again, with a wait that ends at once;
     * after the system ended the process the chats that were on connect again, if their login needs no typing. A login that was refused only tries again on a tap ([only] given).
     */
    fun reconnectChats(only: Server? = null) {
        for (s in servers.filter { only == null || it.id == only.id }) {
            val chat = ChatHub.chats[s.id]
            val silent = s.keyId == DeviceKey.KEY_ID || vault.keys.firstOrNull { it.id == s.keyId }?.needsPassphrase == false
            val closed = (chat?.status as? ChatStatus.Closed) != null
            when (ChatReconnect.decide(chat != null, chat?.active == true, closed, s.id in chatOn(), silent, only != null)) {
                ChatAction.NOTHING -> Unit
                ChatAction.NUDGE -> chat?.reconnectNow()
                ChatAction.START -> startChat(s)
                ChatAction.RESTART -> { stopChat(s.id); startChat(s) }
            }
        }
    }

    fun stopChat(serverId: String) {
        setChatOn(serverId, false)
        ChatHub.stop(serverId)
        chatLogins.remove(serverId)
        refreshHold()
    }

    fun server(id: String) = servers.firstOrNull { it.id == id }

    /** Chat/Terminal toggle: the instance's own tmux session as a terminal, with the login the chat already has. */
    fun openInstanceTerminal(ref: ChatRef) {
        val server = server(ref.serverId) ?: return
        val command = Tmux.attachInstance(ref.session) ?: return
        if (connecting) return
        connecting = true
        error = null
        job = viewModelScope.launch {
            var handler: EcSignerHandler? = null
            try {
                val login = chatLogins[server.id] ?: login(server) ?: return@launch
                handler = login.handler
                val ep = pickReachable(server) ?: Endpoint(server.host, server.port)
                val size = viewport?.let { terminalSizeFor(it, display.terminalFont) } ?: PtySize.FALLBACK
                when (val r = SshLink.open(ep.host, ep.port, server.user, login.auth, HostKeyPolicy(knownHosts, ep.host, ep.port, askHostKey), size.cols, size.rows, command = command)) {
                    is OpenResult.Ok -> {
                        val app = getApplication<Application>()
                        val reopen: suspend (PtySize) -> OpenResult = { sz ->
                            val e2 = pickReachable(server) ?: ep
                            SshLink.open(e2.host, e2.port, server.user, login.auth, HostKeyPolicy(knownHosts, e2.host, e2.port) { false }, sz.cols, sz.rows, RECONNECT_TIMEOUT_MS, command = command)
                        }
                        Sessions.live?.close()
                        Sessions.live = LiveTerminal("${ref.session} · ${server.name}", r.link, Sessions.scope, size, reopen, onEnded = { if (!ChatHub.anyActive) HoldService.stop(app) })
                        terminalOf = ref
                        terminalBack = Screen.Chat(ref)
                        refreshHold()
                        screen = Screen.Terminal
                    }
                    is OpenResult.HostKeyRejected -> error = ConnectError(server, "rejected")
                    is OpenResult.AuthFailed -> error = ConnectError(server, if (handler?.cancelled == true) "cancelled" else "auth")
                    is OpenResult.BadKey -> error = ConnectError(server, "badkey")
                    is OpenResult.Failed -> error = classifyConnectError(r.detail)?.let { ConnectError(server, it, r.detail) } ?: ConnectError(server, r.detail)
                }
            } catch (e: KeyCancelled) {
                error = ConnectError(server, "cancelled")
            } catch (e: KeyInvalidated) {
                error = ConnectError(server, "invalidated")
            } finally {
                connecting = false
            }
        }
    }

    /** Back from an instance's terminal to its chat; the tmux session on the server goes on. */
    fun leaveInstanceTerminal() {
        val back = terminalBack ?: return
        Sessions.live?.close()
        Sessions.live = null
        terminalOf = null
        terminalBack = null
        refreshHold()
        screen = back
    }

    // --- sending and answering in a chat (the result is shown by the screen)
    suspend fun sendText(ref: ChatRef, text: String, cid: String? = null): SendOutcome {
        val chat = ChatHub.chats[ref.serverId] ?: return SendOutcome.Failed("network")
        val app = getApplication<Application>()
        return chat.sendText(ref.session, text, cid) { path, n -> app.getString(R.string.chat_note_long, n, path) }
    }

    suspend fun sendFile(ref: ChatRef, src: io.harnesscontrol.app.chat.ByteSource, name: String, mime: String = "application/octet-stream", caption: String = "", cid: String? = null, onProgress: (Long, Long) -> Unit): SendOutcome {
        val chat = ChatHub.chats[ref.serverId] ?: return SendOutcome.Failed("network")
        val app = getApplication<Application>()
        return chat.sendFile(ref.session, src, name, { path, shown -> app.getString(R.string.chat_note_file, shown, path) }, mime, caption, cid, onProgress)
    }

    /** Where the files of the chat live on the phone (cache: the service keeps them, they can be fetched again). */
    val chatFilesDir: File get() = File(getApplication<Application>().cacheDir, "chatfiles")

    /** The file of a picture or file entry on the phone, fetched from the service if needed; null if that did not work. */
    suspend fun fileOf(ref: ChatRef, att: io.harnesscontrol.app.chat.Attachment, onProgress: (Long, Long) -> Unit = { _, _ -> }): File? = ChatHub.chats[ref.serverId]?.fetchFile(chatFilesDir, ref.session, att, onProgress)
    /** The media page (0.9.5): a file of the chat with the reason when there is none ("not on the server any more" or "cannot tell"). */
    suspend fun fetchOf(ref: ChatRef, att: io.harnesscontrol.app.chat.Attachment): io.harnesscontrol.app.chat.FileFetch = ChatHub.chats[ref.serverId]?.fetchFileOutcome(chatFilesDir, ref.session, att) ?: io.harnesscontrol.app.chat.FileFetch.Offline
    suspend fun fileStillThere(ref: ChatRef, att: io.harnesscontrol.app.chat.Attachment): Boolean? = ChatHub.chats[ref.serverId]?.fileStillThere(ref.session, att)
    /** The file of an entry if it is on the phone already (a stat of the disk: call it off the main thread), else null; previews use only these. */
    fun fileLocal(ref: ChatRef, att: io.harnesscontrol.app.chat.Attachment): File? = att.fileId?.let { io.harnesscontrol.app.chat.chatFile(chatFilesDir, it, att.name) }?.takeIf { it.isFile }

    /** An empty file for the camera to write a photo into, as an address only the camera app is let into. */
    fun newCameraUri(): Uri {
        val app = getApplication<Application>()
        val f = File(File(app.cacheDir, "camera").also { it.mkdirs() }, "foto-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".jpg")
        return androidx.core.content.FileProvider.getUriForFile(app, app.packageName + ".files", f)
    }

    fun answerCard(ref: ChatRef, card: io.harnesscontrol.app.chat.Card, a: CardDraft.Answer) {
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch { if (chat.answer(card, a) == io.harnesscontrol.app.chat.CardProblem.TERMINAL_ONLY) openInstanceTerminal(ref) } // a display-only card is never answered from the chat: the terminal opens instead
    }

    // --- files
    var transfer by mutableStateOf<TransferUi?>(null)
        private set
    var transferMessage by mutableStateOf<String?>(null)

    /** 0.9.5: how the last upload ended, as a code for the share flow: "ok", or the reason of the refusal ("network" = the answer did not come: the file may have arrived). Null while it runs or when it never ran. */
    var transferReason by mutableStateOf<String?>(null)
    private var transferJob: Job? = null

    private fun failMessage(reason: String): String {
        val app = getApplication<Application>()
        return when {
            reason == "nofiles" -> app.getString(R.string.chat_not_sent_files)
            reason == "network" -> app.getString(R.string.chat_not_sent_network)
            io.harnesscontrol.app.chat.fileRefusal(reason).let { it != null && it != io.harnesscontrol.app.chat.FileRefusal.OTHER } -> app.getString(
                when (io.harnesscontrol.app.chat.fileRefusal(reason)!!) {
                    io.harnesscontrol.app.chat.FileRefusal.NO_CHANNEL -> R.string.chat_not_sent_no_channel
                    io.harnesscontrol.app.chat.FileRefusal.TOO_LARGE -> R.string.chat_not_sent_too_large
                    io.harnesscontrol.app.chat.FileRefusal.QUOTA -> R.string.chat_not_sent_quota
                    io.harnesscontrol.app.chat.FileRefusal.UNSAFE -> R.string.chat_not_sent_unsafe
                    io.harnesscontrol.app.chat.FileRefusal.SESSION_GONE -> R.string.chat_not_sent_session_gone
                    io.harnesscontrol.app.chat.FileRefusal.EMPTY -> R.string.chat_not_sent_empty
                    io.harnesscontrol.app.chat.FileRefusal.FILE -> R.string.chat_not_sent_file_refused
                    io.harnesscontrol.app.chat.FileRefusal.WORKDIR -> R.string.chat_not_sent_workdir
                    io.harnesscontrol.app.chat.FileRefusal.OTHER -> R.string.card_problem_other
                },
            )
            reason.startsWith("refused:") -> app.getString(R.string.chat_not_sent_refused, reason.removePrefix("refused:"))
            reason.startsWith("error:") -> app.getString(R.string.card_problem_other) + " (" + reason.removePrefix("error:") + ")"
            else -> app.getString(R.string.chat_not_sent_file, reason.removePrefix("file:"))
        }
    }

    /**
     * Sends the picked document into the instance's folder; runs on after the screen is left, and can be picked again to continue after an interruption.
     * 0.9.5: a picture goes out only through the preview ([previewed] true: the caller is the sending of the preview, [sendDrafts] or the share flow); every other way to here is refused with a hint.
     */
    fun uploadFile(ref: ChatRef, uri: Uri, caption: String = "", previewed: Boolean = false, cid: String? = null) {
        if (transfer != null) return
        val app = getApplication<Application>()
        transferMessage = null; transferReason = null
        transferJob = viewModelScope.launch {
            val opened = withContext(Dispatchers.IO) { UriSource.open(app.contentResolver, uri) }
            if (opened == null) { transferMessage = failMessage("file:read"); transferReason = "file:read"; return@launch }
            val (name, src) = opened
            transfer = TransferUi(name, true, 0, src.size)
            try {
                val mime = PictureGate.mimeOf(app.contentResolver.getType(uri), name) ?: android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"
                if (!previewed && PictureGate.isPicture(mime)) { transferMessage = app.getString(R.string.sf_picture_needs_preview); transferReason = "needs_preview"; return@launch }
                val out = withContext(Dispatchers.IO) { sendFile(ref, src, name, mime, caption, cid) { d, t -> transfer = TransferUi(name, true, d, t) } }
                if (out is SendOutcome.Failed) { transferMessage = failMessage(out.reason); transferReason = if (out.reason == "network" && out.safeToRepeat) "network_safe" else out.reason } else transferReason = "ok"
            } finally {
                src.close()
                transfer = null
            }
        }
    }

    /** Fetches a file of the instance's folder (continuing a half-fetched one) and puts it where the user chose. */
    fun downloadFile(ref: ChatRef, remotePath: String, name: String, to: Uri) {
        if (transfer != null) return
        val chat = ChatHub.chats[ref.serverId] ?: return
        val app = getApplication<Application>()
        transferMessage = null
        transferJob = viewModelScope.launch {
            transfer = TransferUi(name, false, 0, 0)
            try {
                withContext(Dispatchers.IO) {
                    val tmp = File(File(app.cacheDir, "dl"), name.filter { it.isLetterOrDigit() || it in "._- " }.ifEmpty { "datei" })
                    chat.download(remotePath, tmp) { d, t -> transfer = TransferUi(name, false, d, t) }
                    app.contentResolver.openOutputStream(to)!!.use { out -> tmp.inputStream().use { it.copyTo(out) } }
                    tmp.delete()
                }
                transferMessage = app.getString(R.string.chat_file_saved, name)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: TransferFailed) {
                transferMessage = failMessage("file:" + e.what)
            } catch (e: Exception) {
                transferMessage = failMessage("file:" + e.javaClass.simpleName)
            } finally {
                transfer = null
            }
        }
    }

    fun cancelTransfer() {
        transferJob?.cancel()
    }

    // --- overview of a server: resources, the guess of what each session does, the limit
    var resources by mutableStateOf<Map<String, Resources?>>(emptyMap())
        private set
    var states by mutableStateOf<Map<String, Map<TmuxRef, SessionState>>>(emptyMap())
        private set
    var fiveHour by mutableStateOf<Map<String, FiveHour?>>(emptyMap())
        private set
    var health by mutableStateOf<Map<String, Health?>>(emptyMap())
        private set

    private suspend fun refreshOverview(serverId: String, chat: ServerChat, list: List<DetectedSession>) {
        val svc = chat.sessionService()
        val res = svc.run(RESOURCES_COMMAND)?.let(::parseResources)
        val refs = list.mapNotNull { it.tmux }
        val st = if (refs.isEmpty()) emptyMap() else parseCaptures(svc.run(captureCommand(refs)).orEmpty(), System.currentTimeMillis() / 1000)
        val now = svc.run("date +%s")?.trim()?.toLongOrNull() ?: (System.currentTimeMillis() / 1000)
        val limit = svc.run(LIMITS_COMMAND)?.let { parseFiveHour(it, now) }
        health = health + (serverId to svc.run(HEALTH_COMMAND)?.let(::parseHealth))
        resources = resources + (serverId to res); states = states + (serverId to st); fiveHour = fiveHour + (serverId to limit)
    }

    // --- changes (git) in the folder of a session
    class ChangesState {
        var loading by mutableStateOf(true)
        var root by mutableStateOf<String?>(null)
        var status by mutableStateOf<GitStatus?>(null)
        var diffs by mutableStateOf<Map<String, DiffText>>(emptyMap())
        var selected by mutableStateOf<Set<String>>(emptySet())
        var busy by mutableStateOf(false)
        /** A string resource, or a text from git itself (gitText). */
        var note by mutableStateOf<Int?>(null)
        var gitText by mutableStateOf<String?>(null)
    }

    var changes by mutableStateOf<ChangesState?>(null)

    fun loadChanges(serverId: String, folder: String) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = (changes ?: ChangesState()).also { changes = it; it.loading = true }
        viewModelScope.launch(Dispatchers.IO) {
            val svc = chat.sessionService()
            val root = svc.run(io.harnesscontrol.app.changes.repoRootCommand(folder))?.let(::parseRoot)
            st.root = root
            st.status = if (root == null) null else svc.run(io.harnesscontrol.app.changes.statusCommand(root))?.let(::parseStatus)?.let { GitStatus(it.branch, io.harnesscontrol.app.changes.withoutServiceFiles(it.files)) }
            st.selected = st.status?.files?.map { it.path }?.toSet().orEmpty()
            st.diffs = emptyMap(); st.loading = false
        }
    }

    fun showDiff(serverId: String, c: FileChange) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = changes ?: return
        val root = st.root ?: return
        if (st.diffs.containsKey(c.path)) { st.diffs = st.diffs - c.path; return }
        viewModelScope.launch(Dispatchers.IO) {
            val d = chat.sessionService().run(io.harnesscontrol.app.changes.diffCommand(root, c))?.let(::parseDiff) ?: DiffText("", false)
            st.diffs = st.diffs + (c.path to d)
        }
    }

    fun commitChanges(serverId: String, folder: String, message: String) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = changes ?: return
        val root = st.root ?: return
        val files = st.status?.files?.filter { it.path in st.selected }.orEmpty()
        if (files.isEmpty() || io.harnesscontrol.app.changes.cleanMessage(message) == null) return
        st.busy = true; st.note = null; st.gitText = null
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) { chat.sessionService().run(io.harnesscontrol.app.changes.commitCommand(root, files, message)).orEmpty() }
            if (io.harnesscontrol.app.changes.committed(out)) st.note = R.string.changes_committed else st.gitText = io.harnesscontrol.app.changes.gitMessage(out).ifEmpty { null }
            st.busy = false
            loadChanges(serverId, folder)
        }
    }

    fun discardChange(serverId: String, folder: String, c: FileChange) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = changes ?: return
        val root = st.root ?: return
        val cmd = io.harnesscontrol.app.changes.discardCommand(root, c) ?: run { st.note = R.string.changes_no_discard; return }
        st.busy = true; st.note = null; st.gitText = null
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) { chat.sessionService().run(cmd).orEmpty() }
            if (io.harnesscontrol.app.changes.discarded(out)) st.note = R.string.changes_discarded else st.gitText = io.harnesscontrol.app.changes.gitMessage(out).ifEmpty { null }
            st.busy = false
            loadChanges(serverId, folder)
        }
    }

    // --- quick commands: buttons per instance that type a text into its session
    var quickTick by mutableStateOf(0)
        private set
    var quickNote by mutableStateOf<Int?>(null)

    // --- chat list: pins and what has been read
    var listTick by mutableStateOf(0)
        private set

    fun pinned(): Set<String> { listTick; return prefs.getStringSet("chat_pinned", emptySet()).orEmpty().toSet() }
    /** Pins or releases all of [selection] (see [io.harnesscontrol.app.chat.pinnedAfter]). */
    fun pinSelection(selection: Set<String>) { prefs.edit().putStringSet("chat_pinned", io.harnesscontrol.app.chat.pinnedAfter(pinned(), selection)).apply(); listTick++ }

    // Removing chats from the list: app data only, never a session on the server. The entry is hidden at once; the history is deleted when the undo window is over.
    /** Chat keys removed from the list (per server and session name); one stays hidden while the service keeps reporting its session as ended. */
    fun removedChats(): Set<String> { listTick; return prefs.getStringSet("chat_removed", emptySet()).orEmpty().toSet() }
    private fun saveRemoved(keys: Set<String>) { prefs.edit().putStringSet("chat_removed", keys).apply(); listTick++ }
    /** The chats removed last, while the snackbar with "Undo" is on the screen. */
    var removing by mutableStateOf<List<ChatRef>?>(null)
        private set

    fun removeChats(refs: List<ChatRef>) {
        commitRemoveChats() // an earlier removal is final now
        saveRemoved(io.harnesscontrol.app.chat.afterRemove(removedChats(), refs.mapNotNull { quickKey(it) }))
        removing = refs
    }

    fun undoRemoveChats() {
        saveRemoved(io.harnesscontrol.app.chat.afterUndo(removedChats(), removing.orEmpty().mapNotNull { quickKey(it) }))
        removing = null
    }

    /** The undo window is over: the history of the removed chats goes (in memory and on the phone's disk). */
    fun commitRemoveChats() {
        removing?.groupBy { it.serverId }?.forEach { (id, refs) -> ChatHub.chats[id]?.forgetEnded(refs.map { it.session }) } // the service forgets what is over
        removing?.forEach { r -> ChatHub.chats[r.serverId]?.clearHistory(r.session) ?: quickKey(r)?.let { ChatHub.history?.delete(it) } }
        removing = null
    }

    /** Marks of sessions that run again are forgotten: when they end they are a new chat. */
    fun forgetRemoved(keys: Set<String>) { saveRemoved(removedChats() - keys) }

    /** Seconds (like the time of a message) up to which a chat has been looked at; 0 = never. */
    fun lastRead(key: String): Double { listTick; return prefs.getLong("read:$key", 0L) / 1000.0 }
    fun markRead(key: String, ts: Double) { if (ts * 1000 > prefs.getLong("read:$key", 0L)) { prefs.edit().putLong("read:$key", (ts * 1000).toLong()).apply(); listTick++ } }

    // ---- shortcuts of the app icon
    /** Set by the shortcut "New chat": the chat list takes it and starts the new-chat way (opens the sessions of the server, or asks which one). */
    var newChatRequest by mutableStateOf(false)

    fun noteLastChat(ref: ChatRef) { quickKey(ref)?.let { io.harnesscontrol.app.chat.ListMarks.of(getApplication()).setUnread(it, false) } /* 0.9.2 C: W3, opening takes the "unread" mark away */; prefs.edit().putString("last_chat_server", ref.serverId).putString("last_chat_session", ref.session).apply() }

    /** The chat opened last, if it is still there (its server is known and connected). */
    fun lastChat(): ChatRef? = prefs.getString("last_chat_server", null)?.let { s -> prefs.getString("last_chat_session", null)?.let { ChatRef(s, it) } }?.takeIf { ChatHub.chats.containsKey(it.serverId) }

    fun openShortcut(s: io.harnesscontrol.app.core.Shortcut) {
        val last = lastChat()
        when (io.harnesscontrol.app.core.shortcutGo(s, last != null, live != null)) {
            io.harnesscontrol.app.core.ShortcutGo.NEW_CHAT -> { screen = Screen.Chats; newChatRequest = true }
            io.harnesscontrol.app.core.ShortcutGo.LAST_CHAT -> screen = Screen.Chat(last!!)
            io.harnesscontrol.app.core.ShortcutGo.CHAT_LIST -> screen = Screen.Chats
            io.harnesscontrol.app.core.ShortcutGo.TERMINAL -> screen = Screen.Terminal
            io.harnesscontrol.app.core.ShortcutGo.SERVER_LIST -> screen = Screen.List
        }
    }

    // --- chat background
    var bgTick by mutableStateOf(0)
        private set

    fun chatKeyOf(ref: ChatRef): String? = quickKey(ref)
    fun chatBg(key: String?): io.harnesscontrol.app.core.ChatBg { bgTick; return if (key == null) bgStore.general() else bgStore.of(key) }
    fun hasOwnBg(key: String?): Boolean { bgTick; return key != null && bgStore.hasOwn(key) }

    /** [key] null: the background of all chats; else of that chat only; [bg] null removes the own choice of the chat. */
    fun setChatBg(key: String?, bg: io.harnesscontrol.app.core.ChatBg?) {
        if (key == null) bgStore.setGeneral(bg ?: io.harnesscontrol.app.core.ChatBg()) else bgStore.setOwn(key, bg)
        bgTick++
    }

    /** A picture from the gallery becomes the background: scaled down to at most 1600 px and kept as a file of the app. */
    fun saveBackgroundImage(key: String?, uri: android.net.Uri, bg: io.harnesscontrol.app.core.ChatBg) {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1; while (maxOf(opts.outWidth, opts.outHeight) / sample > 1600) sample *= 2
            val bmp = app.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) } ?: return@launch
            File(dir, io.harnesscontrol.app.core.ChatBgStore.imageName(key)).outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, it) }
            withContext(Dispatchers.Main) { setChatBg(key, bg) }
        }
    }

    private fun quickKey(ref: ChatRef): String? = server(ref.serverId)?.let { io.harnesscontrol.app.core.chatKey(it, ref.session) }

    fun quickFor(ref: ChatRef): List<QuickCommand> { quickTick; return quickKey(ref)?.let(quickStore::of).orEmpty() }

    fun saveQuick(ref: ChatRef, c: QuickCommand) { quickKey(ref)?.let { quickStore.put(it, c); quickTick++ } }

    fun removeQuick(ref: ChatRef, id: String) { quickKey(ref)?.let { quickStore.remove(it, id); quickTick++ } }

    /** Types the button's text into the tmux session `hc-<instance>` of the server (bracketed paste, then Enter if the button says so). */
    fun sendQuick(ref: ChatRef, c: QuickCommand) {
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) { chat.sessionService().run(sendCommand(io.harnesscontrol.app.sessions.HC_SOCKET, "hc-${ref.session}", c.text, c.enter, "q" + System.currentTimeMillis())).orEmpty() }
            quickNote = if (sent(out)) R.string.quick_sent else R.string.quick_failed
        }
    }

    // --- running assistants on a server, and new sessions
    // begin: start dialog, taking over, limits (logic in sessions/*, screens in ui/StartDialog.kt, ui/UsageBar.kt)
    /** What the start dialog remembers per server and agent, and what each session was started with. */
    val startPrefs = StartPrefs(File(dir, "start_prefs.json"))

    fun rememberedSession(ref: ChatRef): Remembered? = startPrefs.session(ref.serverId, ref.session)

    /** The agent of a session: what it was started as, else what the service says it is (the tool of the instance), else Claude. */
    fun profileOfSession(ref: ChatRef, was: Remembered? = rememberedSession(ref)): HarnessProfile {
        val tool = ChatHub.chats[ref.serverId]?.state?.instances?.get(ref.session)?.tool.orEmpty().lowercase()
        return HARNESSES.firstOrNull { it.id == was?.harness } ?: HARNESSES.firstOrNull { tool.startsWith(it.id) } ?: HARNESSES.first { it.id == "claude" }
    }

    /** "Chat" of the session list: always the chat, never the terminal. */
    fun openSessionChat(serverId: String, s: DetectedSession) { s.tmux?.session?.removePrefix("hc-")?.let { screen = Screen.Chat(ChatRef(serverId, it)) } }

    /** Does the chat service see the channel of this Claude session (without it only text goes through). */
    fun hasChannel(serverId: String, s: DetectedSession): Boolean = s.tmux?.session?.removePrefix("hc-")?.let { ChatHub.chats[serverId]?.state?.instances?.get(it)?.channel } == true

    private var usage by mutableStateOf<Map<String, SessionUsage?>>(emptyMap())

    fun usageOf(ref: ChatRef): SessionUsage? = usage["${ref.serverId}/${ref.session}"]

    private var noStatusLine by mutableStateOf<Set<String>>(emptySet()) // sessions whose usage file shows that their status line does not write it

    fun statusLineMissingOf(ref: ChatRef): Boolean = "${ref.serverId}/${ref.session}" in noStatusLine

    fun refreshUsage(ref: ChatRef) {
        val cmd = usageReadCommand(ref.session) ?: return
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch {
            val out = withContext(Dispatchers.IO) { chat.sessionService().run(cmd) }
            if (out != null) usage = usage + ("${ref.serverId}/${ref.session}" to parseUsage(out, System.currentTimeMillis() / 1000))
            if (out != null) "${ref.serverId}/${ref.session}".let { k -> noStatusLine = if (statusLineMissing(out)) noStatusLine + k else noStatusLine - k }
            if (out != null) context = context + ("${ref.serverId}/${ref.session}" to parseContext(out))
            if (out != null) io.harnesscontrol.app.chat.CostStore.put("${ref.serverId}/${ref.session}", io.harnesscontrol.app.chat.parseCost(out)) // 0.9.2 C: W8
        }
    }
    // end

    // begin: context fill of a session (ui/ContextBar.kt), read with the limits above
    private var context by mutableStateOf<Map<String, ContextUsage?>>(emptyMap())

    fun contextOf(ref: ChatRef): ContextUsage? = context["${ref.serverId}/${ref.session}"]
    // end

    var detected by mutableStateOf<Map<String, List<DetectedSession>>>(emptyMap())
        private set
    var detecting by mutableStateOf(false)
        private set
    var sessionNote by mutableStateOf<Int?>(null)

    /** The folder of a session: where its changes are looked at. */
    fun openChanges(serverId: String, folder: String) { changes = null; screen = Screen.Changes(serverId, folder); loadChanges(serverId, folder) }

    fun refreshSessions(serverId: String) {
        val chat = ChatHub.chats[serverId] ?: return
        detecting = true
        viewModelScope.launch {
            try {
                val svc = chat.sessionService()
                val list = withContext(Dispatchers.IO) { svc.detect() }
                if (svc.detectCut) sessionNote = R.string.f_sessions_cut // the list of the server was cut off, some sessions may be missing
                detected = detected + (serverId to list)
                withContext(Dispatchers.IO) { refreshOverview(serverId, chat, list) }
            } finally { detecting = false }
        }
    }

    /** Is [s] visible in the chat of [serverId]: one of ours whose name the channel service lists as an instance. */
    fun isAttached(serverId: String, s: DetectedSession): Boolean = s.isOurs && ChatHub.chats[serverId]?.state?.instances?.get(s.tmux!!.session.removePrefix("hc-"))?.hasTerminal == true

    /** A session that is not under the chat service: it is ended and started again under it, in its folder, with --continue and the switches it had (a running process cannot be given a chat). */
    fun attachToChat(serverId: String, s: DetectedSession) {
        val chat = ChatHub.chats[serverId] ?: return
        viewModelScope.launch {
            val r = withContext(Dispatchers.IO) {
                val svc = chat.sessionService()
                val name = if (s.isOurs) s.tmux!!.session.removePrefix("hc-") else defaultSessionName(s.harness, s.folder.orEmpty(), svc.ourNames())
                svc.takeOver(s, svc.installed(), name, startPrefs.session(serverId, name)) { startPrefs.saveSession(serverId, name, it) }
            }
            when (r) {
                is StartOutcome.Started -> { sessionNote = R.string.sessions_taken_over; refreshSessions(serverId); screen = Screen.Chat(ChatRef(serverId, r.name)) }
                is StartOutcome.Failed -> sessionNote = if (r.why == "NOT_TMUX") R.string.sessions_err_not_tmux else R.string.chat_restart_failed
            }
        }
    }

    /** The terminal of a tmux session (any socket) on the server; back leads to the session list. */
    fun openSessionTerminal(serverId: String, socket: String, session: String) {
        val server = server(serverId) ?: return
        val command = io.harnesscontrol.app.core.Tmux.attach(socket, session) ?: return
        openTerminal(server, "$session · ${server.name}", command, Screen.Sessions(serverId))
    }

    private fun openTerminal(server: Server, title: String, command: String, back: Screen) {
        if (connecting) return
        connecting = true
        error = null
        job = viewModelScope.launch {
            var handler: EcSignerHandler? = null
            try {
                val login = chatLogins[server.id] ?: login(server) ?: return@launch
                handler = login.handler
                val ep = pickReachable(server) ?: Endpoint(server.host, server.port)
                val size = viewport?.let { terminalSizeFor(it, display.terminalFont) } ?: PtySize.FALLBACK
                when (val r = SshLink.open(ep.host, ep.port, server.user, login.auth, HostKeyPolicy(knownHosts, ep.host, ep.port, askHostKey), size.cols, size.rows, command = command)) {
                    is OpenResult.Ok -> {
                        val app = getApplication<Application>()
                        val reopen: suspend (PtySize) -> OpenResult = { sz ->
                            val e2 = pickReachable(server) ?: ep
                            SshLink.open(e2.host, e2.port, server.user, login.auth, HostKeyPolicy(knownHosts, e2.host, e2.port) { false }, sz.cols, sz.rows, RECONNECT_TIMEOUT_MS, command = command)
                        }
                        Sessions.live?.close()
                        Sessions.live = LiveTerminal(title, r.link, Sessions.scope, size, reopen, onEnded = { if (!ChatHub.anyActive) HoldService.stop(app) })
                        terminalOf = null
                        terminalBack = back
                        refreshHold()
                        screen = Screen.Terminal
                    }
                    is OpenResult.HostKeyRejected -> error = ConnectError(server, "rejected")
                    is OpenResult.AuthFailed -> error = ConnectError(server, if (handler?.cancelled == true) "cancelled" else "auth")
                    is OpenResult.BadKey -> error = ConnectError(server, "badkey")
                    is OpenResult.Failed -> error = classifyConnectError(r.detail)?.let { ConnectError(server, it, r.detail) } ?: ConnectError(server, r.detail)
                }
            } catch (e: KeyCancelled) {
                error = ConnectError(server, "cancelled")
            } catch (e: KeyInvalidated) {
                error = ConnectError(server, "invalidated")
            } finally {
                connecting = false
            }
        }
    }

    /** State of the "new session" screen. */
    class NewSessionState {
        var installed by mutableStateOf<Map<String, String>?>(null)
        var home by mutableStateOf<String?>(null)
        var taken by mutableStateOf<Set<String>>(emptySet())
        var starting by mutableStateOf(false)
        /** A string resource for what went wrong. */
        var problem by mutableStateOf<Int?>(null)
    }

    var newSession by mutableStateOf<NewSessionState?>(null)

    fun loadNewSession(serverId: String) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = NewSessionState().also { newSession = it }
        viewModelScope.launch(Dispatchers.IO) {
            val svc = chat.sessionService()
            st.taken = svc.ourNames()
            st.home = chat.sftp()?.let { io.harnesscontrol.app.chat.Transfer.home(it) }
            st.installed = svc.installed()
        }
    }

    /** Subfolders of [path] on the server for the folder browser (SFTP); null if the server has no file transfer. */
    suspend fun listFolders(serverId: String, path: String): List<String>? = withContext(Dispatchers.IO) {
        val sftp = ChatHub.chats[serverId]?.sftp() ?: return@withContext null
        io.harnesscontrol.app.chat.Transfer.list(sftp, path).filter { it.isDir && !it.name.startsWith(".") }.map { it.name }
    }

    fun suggestName(h: HarnessProfile, folder: String) = defaultSessionName(h, folder, newSession?.taken.orEmpty())

    /** The folder new sessions of this server open in, if the user set one ("bot folder"). */
    fun botFolder(serverId: String): String? = prefs.getString("bot_folder_$serverId", null)

    var botFolderTick by mutableStateOf(0)
        private set

    fun setBotFolder(serverId: String, folder: String?) {
        prefs.edit().apply { if (folder.isNullOrBlank()) remove("bot_folder_$serverId") else putString("bot_folder_$serverId", folder) }.apply()
        botFolderTick++
    }

    fun startSession(serverId: String, h: HarnessProfile, folder: String, options: StartOptions, name: String) {
        val chat = ChatHub.chats[serverId] ?: return
        val st = newSession ?: return
        st.starting = true; st.problem = null
        viewModelScope.launch {
            try {
                // T1a: own working copy if the switch is on; the switch itself is neither passed on nor remembered
                val wt = if (options.on(io.harnesscontrol.app.changes.WORKTREE_OPT)) withContext(Dispatchers.IO) { io.harnesscontrol.app.changes.createWorktree({ chat.sessionService().run(it) }, folder, name) } else null
                if (wt is io.harnesscontrol.app.changes.WorktreeResult.Failed) { st.problem = worktreeProblem(wt.why); return@launch }
                val dir = (wt as? io.harnesscontrol.app.changes.WorktreeResult.Created)?.folder ?: folder
                val opts = options.toggled(io.harnesscontrol.app.changes.WORKTREE_OPT, false)
                val r = withContext(Dispatchers.IO) { chat.sessionService().start(io.harnesscontrol.app.sessions.resumeProfile(h, options) /* */, st.installed.orEmpty(), dir, opts, name) { startPrefs.saveSession(serverId, name, it) } }
                when (r) {
                    // every agent is talked to in the chat (the terminal is one tap away in the menu of the chat)
                    is StartOutcome.Started -> { startPrefs.saveLast(serverId, h.id, opts); refreshSessions(serverId); screen = Screen.Chat(ChatRef(serverId, r.name)) }
                    is StartOutcome.Failed -> st.problem = when (r.why) {
                        "BAD_ARGS" -> R.string.newsession_err_args
                        "BAD_NAME" -> R.string.newsession_err_name
                        "TAKEN" -> R.string.newsession_err_taken
                        "NO_TMUX" -> R.string.newsession_err_tmux
                        "NO_FOLDER" -> R.string.newsession_err_folder
                        "ENDED_AT_ONCE" -> R.string.newsession_err_ended
                        "NOT_INSTALLED" -> R.string.newsession_err_installed
                        else -> R.string.card_problem_other
                    }
                }
            } finally { st.starting = false }
        }
    }

    /** Connects the chat of [s]: from nothing, or again after it stopped or failed; one that is already trying is left alone. */
    fun connectChat(s: Server) {
        val chat = ChatHub.chats[s.id]
        if (chat == null) startChat(s) else if (!chat.active) { stopChat(s.id); startChat(s) }
    }

    /** A session that ended or runs without its channel: end it and start it again, in its folder, with the chat and --continue (the history stays). [options] come from the start dialog; without them: what the session was started with. */
    fun restartWithChannel(ref: ChatRef, harnessId: String? = null, options: StartOptions? = null) {
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch {
            val svc = chat.sessionService()
            val was = rememberedSession(ref)?.let { w -> if (options != null) w.copy(harness = harnessId ?: w.harness, options = options) else w }
                ?: options?.let { Remembered(harnessId ?: profileOfSession(ref).id, "", it) }
            val r = withContext(Dispatchers.IO) { svc.restartWithChannel(ref.session, svc.installed(), chat.state.instances[ref.session]?.cwd, was) { startPrefs.saveSession(ref.serverId, ref.session, it) } }
            if (r is StartOutcome.Failed) transferMessage = getApplication<Application>().getString(R.string.chat_restart_failed)
        }
    }

    // --- sharing: who this phone is, and invitations
    var device by mutableStateOf<DeviceIdentity?>(null)
        private set
    var myName by mutableStateOf(prefs.getString("my_name", null) ?: Build.MODEL.take(io.harnesscontrol.app.share.Profile.MAX_NAME))
        private set
    var myPicture by mutableStateOf<ByteArray?>(File(dir, "me.jpg").takeIf { it.isFile }?.readBytes())
        private set

    /** Makes the device key on first use (hardware: takes a moment, so not on the main thread). */
    fun loadDevice() {
        if (device != null) return
        viewModelScope.launch { device = withContext(Dispatchers.IO) { DeviceKey.identity() } }
    }

    fun saveMyProfile(name: String, picture: ByteArray?) {
        myName = name.trim().take(io.harnesscontrol.app.share.Profile.MAX_NAME).ifEmpty { Build.MODEL }
        myPicture = picture
        prefs.edit().putString("my_name", myName).apply()
        File(dir, "me.jpg").let { f -> if (picture != null) f.writeBytes(picture) else f.delete() }
        val id = device?.id ?: return
        ChatHub.chats.values.forEach { c -> viewModelScope.launch { c.sharing().setMyProfile(id, io.harnesscontrol.app.share.Profile(myName, null, picture)) } }
    }

    /** Demo mode of a debug build: sharing runs against an in-memory stand-in until the channel service can share (set by the adb extra hc_demo_sharing). */
    var demoSharing: Boolean
        get() = prefs.getBoolean("demo_sharing", false)
        set(v) { prefs.edit().putBoolean("demo_sharing", v).apply() }
    private val demoFakes = mutableMapOf<String, FakeSharing>()

    /** Debug builds only (adb extra hc_demo_request): a pretend guest asks to join the first instance of each connected server, to show the cards. */
    fun demoSeedRequest() {
        viewModelScope.launch {
            for ((sid, chat) in ChatHub.chats) {
                val f = demoFakes[sid] ?: continue
                val session = chat.state.instances.keys.sorted().firstOrNull() ?: continue
                val t = (f.createInvite(listOf(Grant(session, setOf(io.harnesscontrol.app.share.Right.READ, io.harnesscontrol.app.share.Right.WRITE))), 3600) as? ShareResult.Ok)?.value ?: continue
                f.redeem(t.token, DeviceInfo("HC-7F3A-91C2", "ecdsa-sha2-nistp256 AAAA demo", "Anna Beispiel", null))
                chat.demoMessage(session, io.harnesscontrol.app.chat.TextItem("demo-anna-1", System.currentTimeMillis() / 1000.0, io.harnesscontrol.app.chat.Sender.USER, "Hallo, ich bin Anna und schaue mit.", null, "HC-7F3A-91C2"))
            }
            refreshSharing()
        }
    }

    sealed interface InviteState {
        data object Working : InviteState
        /** [summary]: per server its name and the instances in the invitation, for the owner to see (the code itself carries none of it). */
        class Ready(val invite: Invite, val link: String, val summary: List<Pair<String, List<String>>>) : InviteState
        /** [code]: na (the server cannot share yet), nofp (no trusted fingerprint), or the server's error code. */
        class Failed(val code: String) : InviteState
    }

    var inviteState by mutableStateOf<InviteState?>(null)

    private fun fingerprintOf(s: Server): String? = knownHosts.entries(s.host, s.port).let { ks -> (ks.firstOrNull { it.type == "ssh-ed25519" } ?: ks.firstOrNull())?.fingerprint }

    /** One invitation for the chosen instances, over any number of servers; each server issues its own one-time token (valid one day). */
    fun createInvite(selection: Map<String, List<Grant>>) {
        inviteState = InviteState.Working
        viewModelScope.launch {
            val out = mutableListOf<ServerInvite>()
            val summary = mutableListOf<Pair<String, List<String>>>()
            var expires = Long.MAX_VALUE
            for ((sid, grants) in selection) {
                val server = server(sid) ?: continue
                val chat = ChatHub.chats[sid] ?: continue
                val fp = fingerprintOf(server) ?: run { inviteState = InviteState.Failed("nofp"); return@launch }
                when (val r = chat.sharing().createInvite(grants, 86_400)) {
                    is ShareResult.Ok -> {
                        expires = minOf(expires, r.value.expires)
                        out += ServerInvite(server.host, server.port, FingerprintShort.of(fp) ?: run { inviteState = InviteState.Failed("nofp"); return@launch }, r.value.token, r.value.inviteId)
                        summary += server.name to grants.map { it.session }
                    }
                    ShareResult.NotAvailable -> { inviteState = InviteState.Failed("na"); return@launch }
                    is ShareResult.Failed -> { inviteState = InviteState.Failed(r.code); return@launch }
                }
            }
            if (out.isEmpty()) { inviteState = null; return@launch }
            val inv = Invite(expires, out)
            inviteState = InviteState.Ready(inv, InviteLink.encode(inv), summary)
        }
    }

    // --- joining with an invitation (guest)
    /** An invitation that was scanned, picked or opened and waits for the user's yes. */
    var offered by mutableStateOf<Invite?>(null)
    /** Something went wrong with the text/picture/link: a string resource. */
    var offerError by mutableStateOf<Int?>(null)

    sealed interface JoinState {
        data object Working : JoinState
        /** One line per server: its name and what happened ([JoinOutcome]). */
        class Done(val results: List<Pair<String, JoinOutcome>>) : JoinState
    }
    var joinState by mutableStateOf<JoinState?>(null)

    fun offerInvite(text: String) {
        val inv = InviteLink.decode(text)
        when {
            inv == null -> offerError = R.string.join_err_notinvite
            inv.expired(System.currentTimeMillis() / 1000) -> offerError = R.string.join_err_expired
            else -> { offerError = null; offered = inv; screen = Screen.Share }
        }
    }

    private fun connectorFor(): GuestConnector = io.harnesscontrol.app.share.SshGuestConnector { s, type -> knownHosts.trust(s.host, s.port, KnownKey(type, s.fingerprint), replace = false) }

    /** Asks every server of the invitation to let this phone in. A server that has the request is added to the list as a guest server. */
    fun acceptInvite(inv: Invite) {
        offered = null
        joinState = JoinState.Working
        viewModelScope.launch {
            val id = withContext(Dispatchers.IO) { DeviceKey.identity() }
            device = id
            val me = DeviceInfo(id.id, id.publicLine, myName, myPicture)
            val results = mutableListOf<Pair<String, JoinOutcome>>()
            for (s in inv.servers) {
                val o = withContext(Dispatchers.IO) { joinServer(s, me, connectorFor()) }
                results += (if (o is JoinOutcome.Pending) o.info.serverName ?: s.host else s.host) to o
                if (o is JoinOutcome.Pending) {
                    val existing = servers.firstOrNull { it.guest && it.host.equals(s.host, true) && it.port == s.port }
                    val server = existing ?: Server(UUID.randomUUID().toString(), o.info.serverName ?: s.host, s.host, s.port, io.harnesscontrol.app.share.GUEST_USER, DeviceKey.KEY_ID, tmux = false, offerKey = false, guest = true).also { saveServer(it) }
                    guestGrants.put(server.id, o.info.instances) // what is shared comes from the server, after redeeming
                    o.info.instances.forEach { n -> n.title?.let { t -> profiles.setInstance("${serverIdentity(server)}|${n.session}", Profile(t)) } }
                }
            }
            joinState = JoinState.Done(results)
        }
    }

    /** What this phone may do in an instance of a guest server; owners may do everything. */
    fun rightsIn(serverId: String, session: String): Set<io.harnesscontrol.app.share.Right> =
        if (server(serverId)?.guest == true) guestGrants.rights(serverId, session) else io.harnesscontrol.app.share.Right.entries.toSet()

    // --- owner: requests to join, guests, profiles
    var requests by mutableStateOf<List<Pair<String, JoinRequest>>>(emptyList())
        private set
    var guests by mutableStateOf<Map<Pair<String, String>, List<Member>>>(emptyMap())
        private set
    var profileTick by mutableStateOf(0)
        private set
    var sharingNote by mutableStateOf<Int?>(null) // the server cannot share yet

    /** Looks at every connected server of the owner: who asks to join, who is a guest where. */
    suspend fun refreshSharing() {
        val reqs = mutableListOf<Pair<String, JoinRequest>>()
        val g = mutableMapOf<Pair<String, String>, List<Member>>()
        var na = false
        for (s in servers) {
            if (s.guest) continue
            val chat = ChatHub.chats[s.id]?.takeIf { it.status == ChatStatus.Online } ?: continue
            when (val r = chat.sharing().pendingRequests()) {
                is ShareResult.Ok -> r.value.forEach { reqs += s.id to it; profiles.setPerson(it.deviceId, Profile(it.name, null, it.picture)) }
                ShareResult.NotAvailable -> na = true
                is ShareResult.Failed -> {}
            }
            for (name in chat.state.instances.keys) {
                val m = (chat.sharing().members(name) as? ShareResult.Ok)?.value.orEmpty()
                if (m.isNotEmpty()) { g[s.id to name] = m; m.forEach { profiles.setPerson(it.deviceId, Profile(it.name, null, it.picture)) } }
            }
        }
        requests = reqs; guests = g; sharingNote = if (na) R.string.share_err_na else null; profileTick++
    }

    fun resolveRequest(serverId: String, r: JoinRequest, approve: Boolean) {
        val chat = ChatHub.chats[serverId] ?: return
        viewModelScope.launch { chat.sharing().resolve(r.id, approve); refreshSharing() }
    }

    fun revokeGuest(serverId: String, session: String, deviceId: String) {
        val chat = ChatHub.chats[serverId] ?: return
        viewModelScope.launch { chat.sharing().revoke(deviceId, session); refreshSharing() }
    }

    fun personProfile(deviceId: String?): Profile? = deviceId?.let { if (it == device?.id) Profile(myName, null, myPicture) else profiles.person(it) }

    /** The owner's profile of an instance (name, text, picture) if there is one. */
    fun instanceProfile(ref: ChatRef): Profile? {
        val server = server(ref.serverId) ?: return null
        val live = ChatHub.chats[ref.serverId]?.state?.instances?.get(ref.session)
        return if (live?.title != null) Profile(live.title, live.description, live.picture) else profiles.instance("${serverIdentity(server)}|${ref.session}")
    }

    fun saveInstanceProfile(ref: ChatRef, p: Profile) {
        val server = server(ref.serverId) ?: return
        profiles.setInstance("${serverIdentity(server)}|${ref.session}", p); profileTick++
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch { chat.sharing().setInstanceProfile(ref.session, p) }
    }

    // --- live preview: a page of the server in the built-in browser; the door to it lives only while the preview is open
    var previewProxy by mutableStateOf<io.harnesscontrol.app.preview.SecretDoor?>(null)
        private set
    var previewFailed by mutableStateOf<Int?>(null)

    fun openPreview(ref: ChatRef, port: Int) {
        val chat = ChatHub.chats[ref.serverId] ?: return
        previewFailed = null
        viewModelScope.launch {
            val proxy = chat.openPreview(port)
            if (proxy == null) { previewFailed = port; return@launch }
            previewProxy?.close()
            previewProxy = proxy
            screen = Screen.Preview(ref, port)
        }
    }

    fun closePreview(back: ChatRef) {
        previewProxy?.close()
        previewProxy = null
        screen = Screen.Chat(back)
    }

    fun stopInstance(ref: ChatRef) {
        val chat = ChatHub.chats[ref.serverId] ?: return
        viewModelScope.launch { chat.stopInstance(ref.session) }
    }

    fun cancelConnect() {
        hostKey?.answer?.complete(false)
        secretPrompt?.answer?.complete(null)
        job?.cancel()
        connecting = false
    }

    fun disconnect() {
        Sessions.live?.close()
        Sessions.live = null
        terminalOf = null
        terminalBack = null
        refreshHold()
        screen = Screen.List
    }

    private companion object {
        const val RECONNECT_TIMEOUT_MS = 8_000L
    }
}
