package io.harnesscontrol.app

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.view.WindowManager
import java.io.File
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import io.harnesscontrol.app.core.FunktionSchalterB
import io.harnesscontrol.app.ui.NavStack
import io.harnesscontrol.app.core.motionReduced
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import android.graphics.Color as AndroidColor
import io.harnesscontrol.app.core.isDark
import io.harnesscontrol.app.core.secureWanted
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.fragment.app.FragmentActivity
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatNotifier
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.keys.BiometricGate
import io.harnesscontrol.app.ui.AppTheme
import io.harnesscontrol.app.ui.AppViewModel
import io.harnesscontrol.app.ui.ConnectingDialog
import io.harnesscontrol.app.ui.ErrorDialog
import io.harnesscontrol.app.ui.BackupScreen
import io.harnesscontrol.app.ui.ChatPanes
import io.harnesscontrol.app.ui.ChatScreen
import io.harnesscontrol.app.ui.LastChat
import io.harnesscontrol.app.ui.wideWindow
import io.harnesscontrol.app.ui.InviteCreateScreen
import io.harnesscontrol.app.ui.PreviewScreen
import io.harnesscontrol.app.ui.ShareScreen
import io.harnesscontrol.app.ui.LockCover
import io.harnesscontrol.app.ui.LockAskDialog
import io.harnesscontrol.app.ui.coverWayNow
import io.harnesscontrol.app.core.CoverWay
import io.harnesscontrol.app.ui.VaultScreen
import io.harnesscontrol.app.vault.VaultHub
import io.harnesscontrol.app.vault.VaultNav
import io.harnesscontrol.app.ui.ChatsScreen
import io.harnesscontrol.app.ui.HelpDialog
import io.harnesscontrol.app.ui.ImportDialogs
import io.harnesscontrol.app.ui.KeyOfferDialog
import io.harnesscontrol.app.ui.HostKeyDialog
import io.harnesscontrol.app.ui.KeysScreen
import io.harnesscontrol.app.ui.Screen
import io.harnesscontrol.app.ui.AutoBackupHub
import io.harnesscontrol.app.ui.SecretDialog
import io.harnesscontrol.app.ui.ServerEditScreen
import io.harnesscontrol.app.ui.ServerListScreen
import io.harnesscontrol.app.ui.TerminalScreen
import io.harnesscontrol.app.ui.Viewport
import org.conscrypt.Conscrypt
import java.security.Security

open class MainActivity : FragmentActivity() {
    private val vm: AppViewModel by viewModels()

    /** Debug builds only (extra hc_demo_pictures): the vault pages may be photographed by the emulator for the test log. Never set in a release build. */
    private var demoPictures by mutableStateOf(false)

    /** Counts up whenever the app comes back to the front: the screen lock of the phone may have been set up meanwhile. */
    private var resumeTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge() // status bar icons follow light/dark; the default is always white, unreadable on the light theme
        vm.gate = BiometricGate(this)
        VaultHub.init(this)
        VaultHub.gate = vm.gate
        Security.insertProviderAt(Conscrypt.newProvider(), 1) // Ed25519 on Android: see build.gradle.kts
        val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
        setContent {
            val dark = isDark(vm.display.theme, isSystemInDarkTheme()) // the user's choice, the phone's setting as the standard
            DisposableEffect(dark) { // the icons of the status bar and the navigation bar follow the look of the app, not the phone's setting
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(AndroidColor.argb(0xe6, 0xFF, 0xFF, 0xFF), AndroidColor.argb(0x80, 0x1b, 0x1b, 0x1b)) { dark },
                )
                onDispose { }
            }
            AppTheme(dark = dark) {
                var window by remember { mutableStateOf(IntSize.Zero) }
                val density = LocalDensity.current
                val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout) // the on-screen keyboard is deliberately not included
                val ld = LayoutDirection.Ltr
                val usable = IntSize(
                    window.width - bars.getLeft(density, ld) - bars.getRight(density, ld),
                    window.height - bars.getTop(density) - bars.getBottom(density),
                ) // read here, not inside SideEffect: only reads during composition make it run again when the size changes
                SideEffect { vm.viewport = if (usable.width > 0 && usable.height > 0) Viewport(usable.width, usable.height, density) else null }
                Surface(Modifier.onSizeChanged { window = it }) {
                    var help by remember { mutableStateOf<Int?>(null) }
                    io.harnesscontrol.app.ui.TaktHost() // 0.9.5: the one beat of the dots and the breathing; it runs only while one of them is on the screen
                    // Android 13+: the "connection stays open" notification needs this; the connection works without it, only the notice is hidden.
                    LaunchedEffect(vm.live != null || ChatHub.chats.isNotEmpty()) {
                        if ((vm.live != null || ChatHub.chats.isNotEmpty()) && Build.VERSION.SDK_INT >= 33 &&
                            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    val twoPane = wideWindow() && (vm.screen is Screen.Chats || vm.screen is Screen.Chat) // list left, chat right; Back leaves the app as it does from the list
                    LaunchedEffect(vm.screen) { (vm.screen as? Screen.Chat)?.let { LastChat.save(this@MainActivity, it.ref) } } // the quick settings tile opens it
                    if (twoPane) ChatPanes(vm, (vm.screen as? Screen.Chat)?.ref, onHelp = { help = it })
                    else NavStack(vm.screen, animated = FunktionSchalterB.an(this@MainActivity, FunktionSchalterB.UEBERGAENGE) && !motionReduced(this@MainActivity), haptic = FunktionSchalterB.an(this@MainActivity, FunktionSchalterB.HAPTIK), onBack = { vm.screen = it }) { s -> ScreenContent(vm, s) { help = it } }
                    if (vm.connecting && vm.hostKey == null && vm.secretPrompt == null) ConnectingDialog { vm.cancelConnect() }
                    vm.hostKey?.let { HostKeyDialog(it) }
                    ImportDialogs(vm)
                    io.harnesscontrol.app.ui.TourHost() // the three introduction screens, once, at the first start (Tour.kt)
                    io.harnesscontrol.app.ui.ShareInboxHost(vm) // what other apps shared into the app: which chat gets it (ShareTarget.kt)
                    KeyOfferDialog(vm)
                    vm.secretPrompt?.let { SecretDialog(it) }
                    vm.error?.let { e ->
                        ErrorDialog(
                            e,
                            onRetry = { vm.error = null; vm.connect(e.server) },
                            onEdit = { vm.error = null; vm.screen = Screen.Edit(e.server) },
                            onClose = { vm.error = null },
                        )
                    }
                    help?.let { HelpDialog(it) { help = null } }
                    if (VaultNav.open) {
                        BackHandler { VaultNav.open = false }
                        VaultScreen(vm.servers, { id -> ChatHub.chats[id]?.sftp() }, onBack = { VaultNav.open = false }, onHelp = { help = R.string.help_vault })
                    }
                    // a cover that cannot be opened on this phone (no screen lock at all) is not closed: no lock-out
                    val cover = VaultHub.lock.appLocked && remember(resumeTick) { coverWayNow() } != CoverWay.NO_METHOD
                    if (cover) LockCover()
                    if (!cover) LockAskDialog()
                    // no screenshots and no preview in the app switcher while the vault or the lock cover is shown
                    val secure = secureWanted(VaultNav.open, cover, vm.display.hidePreview, demoPictures) // the user's switch holds all the time
                    DisposableEffect(secure) {
                        if (secure) this@MainActivity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                        onDispose { if (secure) this@MainActivity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
                    }
                }
            }
        }
    }

    /**
     * A backup file can arrive as "open with" / "share to" (a content or file address), and, in a debug build only, as the extra
     * hc_import_path: a file inside the app's own import folder, read and then deleted. Anything else is ignored.
     */
    private fun handleImportIntent(i: Intent?) {
        i ?: return
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_sharing")) { vm.demoSharing = i.getStringExtra("hc_demo_sharing") == "1"; i.removeExtra("hc_demo_sharing") } // debug builds only
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_request")) { vm.demoSeedRequest(); i.removeExtra("hc_demo_request") } // debug builds only
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_voice")) { if (i.getStringExtra("hc_demo_voice") == "1") vm.voice.useDemo(); i.removeExtra("hc_demo_voice") } // debug builds only: scripted recognizer and voice, the emulator has no microphone
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_pictures")) { demoPictures = i.getStringExtra("hc_demo_pictures") == "1"; i.removeExtra("hc_demo_pictures") } // debug builds only
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_vault")) { VaultNav.open = true; i.removeExtra("hc_demo_vault") } // debug builds only: open the vault page
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0 && i.hasExtra("hc_demo_say")) { vm.voice.demoSay(i.getStringExtra("hc_demo_say").orEmpty()); i.removeExtra("hc_demo_say") } // debug builds only
        io.harnesscontrol.app.core.Shortcut.of(i.getStringExtra(io.harnesscontrol.app.core.Shortcut.EXTRA))?.let { i.removeExtra(io.harnesscontrol.app.core.Shortcut.EXTRA); vm.openShortcut(it); return } // a shortcut of the app icon
        val chatServer = i.getStringExtra(ChatNotifier.EXTRA_SERVER)
        val chatSession = i.getStringExtra(ChatNotifier.EXTRA_SESSION)
        if (chatServer != null && chatSession != null) { // tapped on a notification
            if (ChatHub.chats.containsKey(chatServer)) vm.screen = io.harnesscontrol.app.ui.Screen.Chat(ChatRef(chatServer, chatSession))
            i.removeExtra(ChatNotifier.EXTRA_SERVER)
            i.removeExtra(ChatNotifier.EXTRA_SESSION)
            return
        }
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val path = if (debuggable) i.getStringExtra("hc_import_path") else null
        if (path != null) {
            val f = File(path).canonicalFile
            val root = File(filesDir, "import").canonicalFile
            if (f.path.startsWith(root.path + File.separator) && f.isFile && f.length() < 10_000_000) vm.startImport(f.readBytes(), f)
            i.removeExtra("hc_import_path")
            return
        }
        if (i.action == Intent.ACTION_VIEW && i.data?.scheme == "hcshare") { // an invitation link: show what it holds and ask
            vm.offerInvite(i.data.toString()); i.action = null; return
        }
        val uri = if (i.action == Intent.ACTION_VIEW) i.data else if (i.action == Intent.ACTION_SEND) @Suppress("DEPRECATION") i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM) else null
        if (uri != null) {
            val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes().takeIf { b -> b.size < 10_000_000 } }
            if (bytes != null) vm.startImport(bytes)
            i.action = null
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleImportIntent(intent) // the app was already open and in front: onResume does not run
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        ChatHub.foreground = true
        ChatHub.noteNotifications(Build.VERSION.SDK_INT, androidx.core.app.NotificationManagerCompat.from(this).areNotificationsEnabled()) // the right may have been given or taken in the settings meanwhile
        ChatHub.onForeground() // a link that died while the app was away is cut now, the replay fills the open chat
        vm.reconnectChats() // 0.9.4: a chat that ended while the app was away (or with the process) starts again; it never stays on "disconnected"
        handleImportIntent(intent)
        vm.refreshBattery() // the user may just have come back from the battery setting
    }

    override fun onStart() {
        super.onStart()
        VaultHub.lock.started() // back from the background: close the lock if it was away long enough
        AutoBackupHub.runIfDue(vm) // the daily backup, if it is switched on and due
    }

    override fun onStop() {
        VaultHub.lock.stopped()
        super.onStop()
    }

    override fun onPause() {
        ChatHub.foreground = false
        super.onPause()
    }

    override fun onDestroy() {
        vm.gate = null
        VaultHub.gate = null
        super.onDestroy()
    }
}

/** The page of [s] (moved out of onCreate in 0.9.2 so that [NavStack] can show two pages while one slides over the other). Back of the pages in [backTarget] is handled by NavStack (predictive back), the others keep their own handler. */
@Composable
private fun ScreenContent(vm: AppViewModel, s: Screen, onHelp: (Int) -> Unit) {
    when (s) {
        Screen.List -> {
            ServerListScreen(vm, onHelp = { onHelp(R.string.help_list) })
        }
        is Screen.Edit -> {
            ServerEditScreen(vm, s.server, onHelp = { onHelp(R.string.help_edit) })
        }
        Screen.Backup -> {
            BackupScreen(vm, onHelp = { onHelp(R.string.help_backup) })
        }
        Screen.Settings -> {
            io.harnesscontrol.app.ui.SettingsScreen(vm)
        }
        Screen.Keys -> {
            KeysScreen(vm, onHelp = { onHelp(R.string.help_keys) })
        }
        Screen.Terminal -> vm.live?.let {
            val fromChat = vm.terminalBack != null
            BackHandler { when (io.harnesscontrol.app.ui.terminalBack(fromChat)) { io.harnesscontrol.app.ui.TerminalBack.TO_CHAT -> vm.leaveInstanceTerminal(); io.harnesscontrol.app.ui.TerminalBack.TO_LIST -> vm.disconnect() } } // Back never throws the user out of the app from here
            TerminalScreen(it, vm.display, onBack = { if (fromChat) vm.leaveInstanceTerminal() else vm.disconnect() }, onHelp = { onHelp(R.string.help_terminal) }, backLabel = if (vm.terminalBack is Screen.Chat) R.string.chat_to_chat else if (fromChat) R.string.back else R.string.terminal_disconnect, showTmuxList = !fromChat)
        }
        Screen.Share -> {
            ShareScreen(vm, onHelp = { onHelp(R.string.help_share) })
        }
        Screen.InviteCreate -> InviteCreateScreen(vm)
        Screen.Scan -> io.harnesscontrol.app.ui.ScanScreen(vm)
        is Screen.Sessions -> io.harnesscontrol.app.ui.SessionsScreen(vm, s.serverId, onHelp = { onHelp(R.string.y_help_sessions) })
        is Screen.Changes -> io.harnesscontrol.app.ui.ChangesScreen(vm, s.serverId, s.folder, onHelp = { onHelp(R.string.help_changes) })
        is Screen.NewSession -> io.harnesscontrol.app.ui.NewSessionScreen(vm, s.serverId, onHelp = { onHelp(R.string.help_newsession) })
        Screen.Chats -> ChatsScreen(vm, onHelp = { onHelp(R.string.help_chats) })
        is Screen.Preview -> vm.previewProxy?.let { PreviewScreen(vm, s.ref, s.port, it, onHelp = { onHelp(R.string.help_preview) }) }
        is Screen.Chat -> {
            LaunchedEffect(s.ref) { vm.noteLastChat(s.ref) } // the shortcut "Last chat" opens this
            ChatScreen(vm, s.ref, onHelp = { onHelp(R.string.help_chat) })
        }
    }
}
