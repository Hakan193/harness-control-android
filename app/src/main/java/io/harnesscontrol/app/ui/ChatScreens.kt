package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Done
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.ui.graphics.asImageBitmap
import io.harnesscontrol.app.chat.Attachment
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import io.harnesscontrol.app.voice.DictState
import kotlinx.coroutines.delay
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.CardDraft
import io.harnesscontrol.app.chat.CardItem
import io.harnesscontrol.app.chat.CardLayout
import io.harnesscontrol.app.chat.CardProblem
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.ChatStatus
import io.harnesscontrol.app.chat.OptionRole
import io.harnesscontrol.app.chat.RemoteFile
import io.harnesscontrol.app.chat.RunState
import io.harnesscontrol.app.chat.Traffic
import io.harnesscontrol.app.chat.SendOutcome
import io.harnesscontrol.app.chat.Sender
import io.harnesscontrol.app.chat.ServerChat
import io.harnesscontrol.app.chat.TextItem
import io.harnesscontrol.app.chat.ChatRow
import io.harnesscontrol.app.chat.answeredLabels
import io.harnesscontrol.app.chat.matchesSearch
import io.harnesscontrol.app.chat.RemoveRow
import io.harnesscontrol.app.chat.isLive
import io.harnesscontrol.app.chat.listed
import io.harnesscontrol.app.chat.marksToDrop
import io.harnesscontrol.app.chat.orderChats
import io.harnesscontrol.app.chat.removable
import io.harnesscontrol.app.chat.removePlan
import io.harnesscontrol.app.chat.selectionAfterTap
import io.harnesscontrol.app.chat.selectionOf
import io.harnesscontrol.app.chat.noChannelBannerShown
import io.harnesscontrol.app.chat.stopAndSendOffered
import io.harnesscontrol.app.chat.unreadCount
import io.harnesscontrol.app.chat.unreadIdsOf
import io.harnesscontrol.app.chat.clockText
import io.harnesscontrol.app.chat.dayName
import io.harnesscontrol.app.chat.dayOf
import io.harnesscontrol.app.chat.daySeparators
import io.harnesscontrol.app.chat.SendNote
import io.harnesscontrol.app.chat.approvalsOf
import io.harnesscontrol.app.chat.awayTapConnects
import io.harnesscontrol.app.chat.displayOnly
import io.harnesscontrol.app.chat.sendNote
import io.harnesscontrol.app.chat.hasTime
import io.harnesscontrol.app.chat.splitQuote
import io.harnesscontrol.app.chat.ticks
import io.harnesscontrol.app.chat.withReply
import io.harnesscontrol.app.chat.layoutOf
import io.harnesscontrol.app.chat.letterOf
import io.harnesscontrol.app.core.FunktionSchalterA
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.chat.OutboxRule
import io.harnesscontrol.app.chat.OutboxRunner
import io.harnesscontrol.app.chat.Queued
import io.harnesscontrol.app.chat.Wait
import io.harnesscontrol.app.chat.ForwardPlan
import io.harnesscontrol.app.chat.forwardPlan
import io.harnesscontrol.app.quick.QuickCommand
import io.harnesscontrol.app.quick.Slash
import io.harnesscontrol.app.quick.SlashCommand
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.ui.semantics.selected
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** The bar at the top of a screen like in a messenger: the arrow back, the title, the actions on the right. */
@Composable
fun ScreenBar(title: String, onBack: () -> Unit, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        HcIconButton(BackIcon, stringResource(R.string.back), onBack)
        Text(title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** The contact picture until the owner sets one: the first letter in a calm round field (look "Ruhe": the field s2, the letter in the serif of the names). */
@Composable
fun Avatar(name: String, size: Int = 44) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Hc.field), contentAlignment = Alignment.Center) {
        Text(name.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "?", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.titleMedium)
    }
}

/** The status light of one instance: from the channel's report and the connection. */
@Composable
private fun trafficOf(chat: ServerChat, session: String): Traffic = io.harnesscontrol.app.chat.trafficOf(chat.status, chat.state.instances[session], chat.state.openCards(session).size, chat.link, chat.endedAt[session]) // 0.9.5: link and end time

@Composable
private fun stateText(chat: ServerChat, session: String): String = trafficText(trafficOf(chat, session))

@Composable
private fun statusText(s: ChatStatus, guest: Boolean = false): String = when (s) {
    ChatStatus.Connecting -> stringResource(R.string.chat_status_connecting)
    ChatStatus.Online -> stringResource(R.string.chat_status_online)
    is ChatStatus.Reconnecting -> stringResource(R.string.chat_status_reconnecting, s.attempt)
    ChatStatus.NoService -> stringResource(R.string.chat_status_noservice)
    is ChatStatus.Closed -> stringResource(if (s.code == "rejected") R.string.chat_status_rejected else if (guest) R.string.chat_guest_waiting else R.string.chat_status_auth)
}

/** 0.9.5: what the banner and the side menu say about a server: a lost or unchecked link first ("disconnected, last state 23:03"), never "Online" on the strength of a status that nobody has checked. */
@Composable
private fun linkText(chat: ServerChat, guest: Boolean = false): String {
    val l = chat.link
    val permanent = chat.status is ChatStatus.NoService || chat.status is ChatStatus.Closed // these say more than "disconnected"
    return when {
        permanent -> statusText(chat.status, guest)
        l is io.harnesscontrol.app.chat.Link.Lost && l.lastMs != null -> stringResource(R.string.status_disconnected_since, io.harnesscontrol.app.core.TimeFormat.hm(l.lastMs)) // never connected yet: the plain "Connecting ..." below
        l is io.harnesscontrol.app.chat.Link.Unchecked -> l.lastMs?.let { stringResource(R.string.status_unchecked_since, io.harnesscontrol.app.core.TimeFormat.hm(it)) } ?: stringResource(R.string.status_unchecked)
        else -> statusText(chat.status, guest)
    }
}

/**
 * The chat list: a bar with the menu button, the title and the search; dense rows (picture, bold name, last message in grey, time at the top right, counter at the bottom right,
 * a divider that starts at the text); a round button for a new chat; the side menu (Servers, Share, Keys, Backup, Help, About) opens from the menu button or from the left edge.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatsScreen(vm: AppViewModel, onHelp: () -> Unit, active: ChatRef? = null, pick: TargetPick? = null) { // active: the chat open on the right in the two-pane view; pick (0.9.5): the list as the choice of chats for a share, see ShareFlowUi.kt
    val drawer = androidx.compose.material3.rememberDrawerState(androidx.compose.material3.DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var about by remember { mutableStateOf(false) }
    var newMenu by remember { mutableStateOf(false) }
    var pushOpen by remember { mutableStateOf(false) }
    var selection by remember { mutableStateOf<Set<String>?>(null) } // long press starts it: the keys of the chosen chats
    var openKey by remember { mutableStateOf<String?>(null) } // the row that is pulled open to the left
    var askRemove by remember { mutableStateOf<Set<String>?>(null) }
    val snack = remember { SnackbarHostState() }
    val appCtx = LocalContext.current
    val w3 = io.harnesscontrol.app.core.FunktionSchalterC.an(appCtx, io.harnesscontrol.app.core.FunktionSchalterC.W3) // 0.9.2 C: waiting strip, chips, archive, unread mark, search over all chats
    val marks = remember { io.harnesscontrol.app.chat.ListMarks.of(appCtx) }
    var filter by rememberSaveable { mutableStateOf(io.harnesscontrol.app.chat.ListFilter.ALL) }
    LaunchedEffect(Unit) { OutboxRunner.ensure(appCtx, { vm.servers }) } // waiting messages go out after a reconnect even when no chat is open
    androidx.activity.compose.BackHandler(drawer.isOpen) { scope.launch { drawer.close() } }
    androidx.activity.compose.BackHandler(query.isNotEmpty()) { query = "" }
    androidx.activity.compose.BackHandler(selection != null) { selection = null }
    val go: (Screen) -> Unit = { target -> scope.launch { drawer.close() }; vm.screen = target }
    androidx.compose.material3.ModalNavigationDrawer(
        drawerState = drawer, gesturesEnabled = pick == null,
        drawerContent = {
            androidx.compose.material3.ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.app_name), Modifier.padding(start = 28.dp, top = 28.dp, bottom = 16.dp), style = MaterialTheme.typography.headlineSmall)
                    DrawerRow(Icons.Rounded.ChatBubbleOutline, R.string.tab_chats, true) { scope.launch { drawer.close() } }
                    DrawerRow(Icons.Rounded.Dns, R.string.tab_servers, false) { go(Screen.List) }
                    DrawerRow(Icons.Rounded.Share, R.string.tab_share, false) { go(Screen.Share) }
                    DrawerRow(Icons.Rounded.VpnKey, R.string.keys_title, false) { go(Screen.Keys) }
                    DrawerRow(Icons.Rounded.Backup, R.string.list_backup, false) { go(Screen.Backup) }
                    DrawerRow(Icons.Rounded.Settings, R.string.fs_s_settings_title, false) { go(Screen.Settings) }
                    DrawerRow(Icons.Rounded.Lock, R.string.vault_title, false) { scope.launch { drawer.close() }; io.harnesscontrol.app.vault.VaultNav.open = true }
                    DrawerRow(Icons.Rounded.Notifications, R.string.e_push_title, false) { scope.launch { drawer.close() }; pushOpen = true }
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 28.dp))
                    vm.servers.forEach { s ->
                        val chat = ChatHub.chats[s.id]
                        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 12.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(s.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(if (chat == null) stringResource(R.string.chats_not_connected) else linkText(chat, s.guest), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TextButton(
                                onClick = { if (chat == null) vm.startChat(s) else if (chat.active) vm.stopChat(s.id) else { vm.stopChat(s.id); vm.startChat(s) } },
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) { Text(stringResource(if (chat == null) R.string.connect else if (chat.active) R.string.chats_disconnect else R.string.try_again)) }
                        }
                    }
                    androidx.compose.material3.HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 28.dp))
                    DrawerRow(Icons.Rounded.HelpOutline, R.string.help_title, false) { scope.launch { drawer.close() }; onHelp() }
                    DrawerRow(Icons.Rounded.Info, R.string.about_title, false) { scope.launch { drawer.close() }; about = true }
                    Spacer(Modifier.height(12.dp))
                }
            }
        },
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                class Row2(val s: Server, val name: String, val key: String, val last: TextItem?, val lastTs: Double, val unread: Int, val label: String, val live: Boolean, val removable: Boolean, val draft: String, val waiting: List<io.harnesscontrol.app.chat.Card>)
                val all = vm.servers.flatMap { s ->
                    val chat = ChatHub.chats[s.id]
                    if (chat == null) emptyList() else (chat.state.instances.keys + chat.state.timeline.keys).sorted().map { name ->
                        val items = chat.state.items(name); val last = items.lastOrNull { it is TextItem } as? TextItem; val key = io.harnesscontrol.app.core.chatKey(s, name)
                        Row2(s, name, key, last, last?.ts ?: 0.0, io.harnesscontrol.app.chat.ListLogic.badge(badgeCount(unreadCount(items, vm.lastRead(key)), waitingCards(items).size), w3 && marks.unread(key)), vm.instanceProfile(ChatRef(s.id, name))?.name ?: name,
                            isLive(chat.state.instances[name]), removable(chat.state.instances[name], chat.status == ChatStatus.Online && chat.state.lastSeq >= 0),
                            ChatDrafts.of(appCtx).load(ChatDrafts.keyOf(ChatRef(s.id, name))), waitingCards(items))
                    }
                }
                val byKey = all.associateBy { it.key }
                // 0.9.2 C (W3): every chat for the list logic; the texts only when a search needs them
                val entries = if (!w3) emptyList() else all.map { r ->
                    val st = ChatHub.chats[r.s.id]?.state
                    io.harnesscontrol.app.chat.ListEntry(r.key, r.label, if (query.isBlank()) emptyList() else st?.items(r.name).orEmpty().filterIsInstance<TextItem>().map { it.text }, r.unread, r.waiting.size, st?.instances?.get(r.name)?.state == RunState.WORKING && ChatHub.chats[r.s.id]?.link is io.harnesscontrol.app.chat.Link.Live, marks.archived(r.key), marks.unread(r.key))
                }
                val shown = if (w3) io.harnesscontrol.app.chat.ListLogic.visible(filter, query, entries, active?.let { vm.chatKeyOf(it) }) else null
                val pinned = vm.pinned()
                val removed = vm.removedChats()
                val liveKeys = all.filter { it.live }.map { it.key }.toSet()
                LaunchedEffect(liveKeys, removed) { marksToDrop(removed, liveKeys).takeIf { it.isNotEmpty() }?.let(vm::forgetRemoved) } // a session that runs again is a new chat
                val rows = orderChats(all.filter { listed(it.live, it.key, removed) && (pick == null || !it.s.guest) && (shown?.containsKey(it.key) ?: matchesSearch(query, it.label, it.last?.text)) }.map { ChatRow(it.key, it.lastTs) }, pinned).map { byKey.getValue(it.key) }
                val chosen = if (pick != null) pick.chosen.toSet() else selection?.let { selectionOf(it, rows.map { r -> r.key }.toSet()) } // in the choice of chats the ticks are always shown
                LaunchedEffect(chosen) { if (selection != null && chosen == null) selection = null } // the last chosen chat vanished
                val rowInfo = rows.map { RemoveRow(it.key, it.removable) }
                if (chosen != null && pick == null) ChatSelectBar(chosen.size, removePlan(chosen, rowInfo).go.isNotEmpty(), { selection = null }, { vm.pinSelection(chosen); selection = null }, { askRemove = chosen }, extra = { if (w3) ListSelectExtras(marks, chosen) { selection = null } })
                askRemove?.let { ask ->
                    val plan = removePlan(ask, rowInfo)
                    RemoveChatsDialog(plan, { vm.removeChats(plan.go.map { k -> byKey.getValue(k).let { ChatRef(it.s.id, it.name) } }); askRemove = null; selection = null; openKey = null }, { askRemove = null })
                }
                if (selection == null) Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) { // look "Ruhe": a small capital line, the big serif title, one sentence of summary, the search field
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (pick != null) {
                            HcIconButton(BackIcon, stringResource(R.string.back), pick.onBack)
                            Text(pick.title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            pick.toApp?.let { HcIconButton(Icons.Rounded.Share, stringResource(R.string.sf_to_app), it) }
                        } else {
                            Text(stringResource(R.string.app_name).uppercase(), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = androidx.compose.ui.unit.TextUnit(ThemaWerte.KICKER_LAUFWEITE_EM, androidx.compose.ui.unit.TextUnitType.Em)), color = Hc.text3, maxLines = 1)
                            HcIconButton(Icons.Rounded.Settings, stringResource(R.string.chats_menu), { scope.launch { drawer.open() } }, tint = Hc.text2) // opens the menu: servers, share, keys, backup, settings ...
                        }
                    }
                    if (pick == null) {
                        Text(stringResource(R.string.tab_chats), style = MaterialTheme.typography.headlineLarge)
                        val nWait = all.count { it.waiting.isNotEmpty() }
                        val nWork = all.count { r -> val c = ChatHub.chats[r.s.id]; c != null && c.link is io.harnesscontrol.app.chat.Link.Live && c.state.instances[r.name]?.state == RunState.WORKING }
                        if (nWait + nWork > 0) {
                            val res = appCtx.resources
                            val gold = Hc.gold
                            Text(
                                buildAnnotatedString {
                                    if (nWait > 0) withStyle(SpanStyle(color = gold)) { append(res.getQuantityString(R.plurals.chats_summary_wait, nWait, nWait)) }
                                    if (nWait > 0 && nWork > 0) append(" \u00b7 ")
                                    if (nWork > 0) append(res.getQuantityString(R.plurals.chats_summary_work, nWork, nWork))
                                },
                                Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyLarge, color = Hc.text2,
                            )
                        }
                    }
                    Row(Modifier.padding(top = 12.dp, bottom = 4.dp).fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_KARTE.dp)).background(Hc.field).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        HcIcon(Icons.Rounded.Search, null, tint = Hc.text3); Spacer(Modifier.width(12.dp))
                        Box(Modifier.weight(1f)) { // no focus of its own: the keyboard comes only by a tap into the field
                            val hint = stringResource(R.string.chats_search_hint)
                            if (query.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp), color = Hc.text3)
                            androidx.compose.foundation.text.BasicTextField(
                                query, { query = it }, singleLine = true, textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface),
                                cursorBrush = androidx.compose.ui.graphics.SolidColor(Hc.gold), modifier = Modifier.fillMaxWidth().semantics { contentDescription = hint },
                            )
                        }
                        if (query.isNotEmpty()) HcIconButton(Icons.Rounded.Close, stringResource(R.string.close), { query = "" }) else Spacer(Modifier.width(16.dp))
                    }
                }
                LazyColumn(Modifier.weight(1f)) {
                    if (ChatHub.notificationsOff && pick == null) item(key = "notif") { NotificationsOffBanner() }
                    if (pick == null) ChatHub.chats.values.firstOrNull { it.update != null }?.let { c -> item(key = "update") { c.update?.let { UpdateBanner(vm, c, it) } } }
                    val away = vm.servers.count { ChatHub.chats[it.id]?.status != ChatStatus.Online }
                    if (away > 0) item(key = "away") {
                        ServersAwayRow(away) {
                            // one server: connect it right here (the label says so); several: the menu, where each one has its own button
                            val one = vm.servers.filter { ChatHub.chats[it.id]?.status != ChatStatus.Online }.takeIf { awayTapConnects(it.size) }?.single()
                            if (one != null) vm.connectChat(one) else scope.launch { drawer.open() }
                        }
                    }
                    if (w3 && query.isBlank() && pick == null) {
                        item(key = "c092filters") { FilterChips(filter, io.harnesscontrol.app.chat.ListLogic.counts(entries)) { filter = it } }
                    }
                    if (rows.isEmpty()) item { Text(stringResource(R.string.chats_empty), Modifier.padding(24.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(rows, key = { it.s.id + "|" + it.name }) { r ->
                        val s = r.s; val name = r.name; val last = r.last
                        val chat = ChatHub.chats.getValue(s.id)
                        val prof = remember(vm.profileTick, chat.state.instances[name]) { vm.instanceProfile(ChatRef(s.id, name)) }
                        val tr = trafficOf(chat, name)
                        val mute = rememberMute(s.id, name)
                        LaunchedEffect(r.key, r.lastTs, ChatHub.frontTick) { if (ChatHub.foreground && pick == null) kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { ChatHub.dismisser?.invoke(ChatRef(s.id, name), null) } } // a row that is on the screen is seen; its notifications go (and the summary with them)
                        val picked = chosen != null && r.key in chosen
                        SwipeRemoveRow(openKey == r.key, chosen == null, r.removable, { open -> openKey = if (open) r.key else null }, { askRemove = setOf(r.key) }, rowMotion()) {
                            Column {
                                val rowSrc = remember(r.key) { androidx.compose.foundation.interaction.MutableInteractionSource() }
                                Row(
                                    Modifier.fillMaxWidth().drueckt(rowSrc).background(if (picked && pick != null) MaterialTheme.colorScheme.surfaceContainerLow else if (picked) MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.TOENUNG_12) else if (active == ChatRef(s.id, name)) MaterialTheme.colorScheme.onSurface.copy(alpha = ThemaWerte.TOENUNG_08) else Color.Transparent).combinedClickable(
                                        interactionSource = rowSrc, indication = androidx.compose.foundation.LocalIndication.current,
                                        onClick = { if (pick != null) pick.onTap(r.key, TargetRules.whyNot(!r.live, r.s.guest)) else if (chosen != null) selection = selectionAfterTap(chosen, r.key) else if (openKey != null) openKey = null else { marks.setUnread(r.key, false); vm.screen = Screen.Chat(ChatRef(s.id, name)) } },
                                        onLongClick = { if (pick != null) pick.onTap(r.key, TargetRules.whyNot(!r.live, r.s.guest)) else { openKey = null; selection = if (chosen == null) setOf(r.key) else selectionAfterTap(chosen, r.key) } },
                                    ).padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.Top,
                                ) {
                                    BotAvatar(prof?.name ?: name, prof?.picture, chat.state.instances[name]?.tool.orEmpty(), 52, ring = tr.why == io.harnesscontrol.app.chat.Why.WAITS_FOR_YOU)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(prof?.name ?: name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            if (r.key in pinned) { Spacer(Modifier.width(4.dp)); HcIcon(Icons.Rounded.PushPin, stringResource(R.string.chats_pin), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = ICON_SMALL); Spacer(Modifier.width(4.dp)) }
                                            if (mute.on) { HcIcon(Icons.Rounded.NotificationsOff, stringResource(R.string.fs_n_muted_mark), tint = MaterialTheme.colorScheme.onSurfaceVariant, size = ICON_SMALL); Spacer(Modifier.width(4.dp)) }
                                            if (hasTime(r.lastTs)) Text(
                                                when (dayName(dayOf(r.lastTs), java.time.LocalDate.now())) {
                                                    io.harnesscontrol.app.chat.DayName.TODAY -> clockText(r.lastTs)
                                                    io.harnesscontrol.app.chat.DayName.YESTERDAY -> stringResource(R.string.chat_yesterday)
                                                    io.harnesscontrol.app.chat.DayName.DATE -> io.harnesscontrol.app.core.TimeFormat.dateShort(dayOf(r.lastTs))
                                                },
                                                style = MaterialTheme.typography.labelMedium, color = if (r.unread > 0) MaterialTheme.colorScheme.onSurface else Hc.text3,
                                            )
                                        }
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            val working = tr.why == io.harnesscontrol.app.chat.Why.WORKING
                                            val line = listLine(waitingTitle(r.waiting), r.draft, working, shown?.get(r.key) ?: last?.text)
                                            Text(
                                                if (pick != null && !r.live) stringResource(R.string.sf_ended_reason) else if (picked && !r.removable && pick == null) stringResource(R.string.chats_still_running) else when (line.kind) {
                                                    LineKind.WAITING -> stringResource(R.string.fs_c_waiting, line.text)
                                                    LineKind.DRAFT -> stringResource(R.string.fs_c_draft, line.text)
                                                    LineKind.WORKING -> (io.harnesscontrol.app.chat.ToolActivityRules.shown(chat.activity[name], true)?.takeIf { io.harnesscontrol.app.core.FunktionSchalterC.an(appCtx, io.harnesscontrol.app.core.FunktionSchalterC.W1) }?.let { toolLine(it) } ?: stringResource(R.string.chat_typing)) // 0.9.2 C: W1
                                                    LineKind.LAST -> line.text
                                                    LineKind.NONE -> trafficText(tr, estimate = false)
                                                },
                                                Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                color = when { (picked && !r.removable) || (pick != null && !r.live) -> MaterialTheme.colorScheme.onSurfaceVariant; line.kind == LineKind.WAITING -> Hc.gold; line.kind == LineKind.DRAFT -> MaterialTheme.colorScheme.error; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                                                fontStyle = if (line.kind == LineKind.NONE) androidx.compose.ui.text.font.FontStyle.Italic else null,
                                            )
                                            if (r.unread > 0) Box(Modifier.padding(start = 8.dp).defaultMinSize(minWidth = 24.dp, minHeight = 24.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape), contentAlignment = Alignment.Center) { // the counter: light plate with dark number, not gold (gold means "act")
                                                Text(if (r.unread > 99) "99+" else r.unread.toString(), style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = MaterialTheme.colorScheme.background, modifier = Modifier.padding(horizontal = 6.dp))
                                            }
                                        }
                                        Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) { // the state line of the draft: sign, state in words, then who and where
                                            StatusDot(tr, 16.dp); Spacer(Modifier.width(8.dp))
                                            Text(stateText(chat, name), style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold), color = if (tr.why == io.harnesscontrol.app.chat.Why.WAITS_FOR_YOU) Hc.gold else Hc.text2, maxLines = 1)
                                            Text(" \u00b7 " + listOf(chat.state.instances[name]?.tool.orEmpty().replaceFirstChar { c -> c.uppercase() }, s.name).filter { it.isNotBlank() }.joinToString(" \u00b7 "), style = MaterialTheme.typography.labelMedium, color = Hc.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    if (chosen != null && (pick == null || r.live)) { // look "Ruhe": a square of 24 dp with round corners at the end of the row; ticked = gold with the tick
                                        Spacer(Modifier.width(12.dp))
                                        HcCheckBox(picked, Modifier.padding(top = 14.dp))
                                    }
                                }
                                if (!(picked && pick != null)) androidx.compose.material3.HorizontalDivider(Modifier.padding(start = 24.dp + 52.dp + 14.dp, end = 24.dp), color = Hc.line) // draft `teilen`: a chosen row is the card colour over the whole width, without a hairline
                            }
                        }
                    }
                    item { Spacer(Modifier.height(88.dp)) } // the round button must not cover the last row
                }
            }
            RemovedUndoEffect(vm, snack)
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).safeDrawingPadding().padding(end = 80.dp)) // ends left of the round button
            // the round button for a new chat: opens the sessions of the one server, or lets one choose
            if (pick == null) Box(Modifier.align(Alignment.BottomEnd).safeDrawingPadding().padding(16.dp)) {
                val fresh = stringResource(R.string.chats_new)
                val startNew = {
                    val own = vm.servers.filter { !it.guest }
                    val open = { s: Server -> if (ChatHub.chats[s.id]?.status == ChatStatus.Online) vm.screen = Screen.Sessions(s.id) else if (ChatHub.chats[s.id] == null) vm.startChat(s) else scope.launch { drawer.open() } }
                    when { own.isEmpty() -> vm.screen = Screen.List; own.size == 1 -> open(own[0]); else -> newMenu = true }
                }
                LaunchedEffect(vm.newChatRequest) { if (vm.newChatRequest) { vm.newChatRequest = false; startNew() } } // the shortcut "New chat" of the app icon
                androidx.compose.material3.ExtendedFloatingActionButton( // look "Ruhe": a gold pill with the pen and the words, no shadow
                    onClick = { startNew() },
                    shape = CircleShape, containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
                    elevation = androidx.compose.material3.FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
                    modifier = Modifier.semantics { contentDescription = fresh },
                ) { HcIcon(Icons.Rounded.Edit, null); Spacer(Modifier.width(10.dp)); Text(fresh, style = MaterialTheme.typography.labelLarge) }
                androidx.compose.material3.DropdownMenu(expanded = newMenu, onDismissRequest = { newMenu = false }) {
                    vm.servers.filter { !it.guest }.forEach { s ->
                        androidx.compose.material3.DropdownMenuItem(text = { Text(s.name) }, leadingIcon = { HcIcon(Icons.Rounded.Dns, null) }, onClick = {
                            newMenu = false
                            if (ChatHub.chats[s.id]?.status == ChatStatus.Online) vm.screen = Screen.Sessions(s.id) else if (ChatHub.chats[s.id] == null) vm.startChat(s) else scope.launch { drawer.open() }
                        })
                    }
                }
            }
            pick?.let { p -> // 0.9.5: the way on, at the bottom: the names of the chosen chats over the button
                val targets = selectableChats(vm)
                TargetPickBar(p, TargetRules.namesLine(p.chosen.mapNotNull { targets[it] }.map { r -> vm.instanceProfile(r)?.name ?: r.session }), Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
            }
        }
    }
    if (about) AboutDialog { about = false }
    if (pushOpen) PushDialog(vm) { pushOpen = false }
}

@Composable
private fun DrawerRow(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, selected: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.NavigationDrawerItem(icon = { HcIcon(icon, null) }, label = { Text(stringResource(label)) }, selected = selected, onClick = onClick, modifier = Modifier.padding(horizontal = 12.dp))
}

/** About: the version and the licences of what the app is built from. */
@Composable
fun AboutDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.app_name) + " " + version) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(R.string.about_licences), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/** One slim row above the chats while some servers have no chat connection: how many, and a tap opens the menu where each one is connected. */
@Composable
private fun ServersAwayRow(count: Int, onClick: () -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            HcIcon(Icons.Rounded.CloudOff, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.chats_servers_away, count), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.connect), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        androidx.compose.material3.HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------------- one chat

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(vm: AppViewModel, ref: ChatRef, onHelp: () -> Unit) {
    val chat = ChatHub.chats[ref.serverId]
    val server = vm.server(ref.serverId)
    if (chat == null || server == null) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Chats })
        }
        return
    }
    DisposableEffect(ref) {
        ChatHub.viewing = ref
        onDispose { if (ChatHub.viewing == ref) ChatHub.viewing = null }
    }
    val scope = rememberCoroutineScope()
    val items = chat.state.items(ref.session)
    val inst = chat.state.instances[ref.session]
    val online = chat.status == ChatStatus.Online
    val linkLost = chat.link is io.harnesscontrol.app.chat.Link.Lost && chat.status !is ChatStatus.Connecting // 0.9.5 (draft `getrennt`): a lost link is a block with the button "Connect again"; the first connecting and the unchecked state stay a slim banner
    var tappedAt by remember(ref.serverId) { mutableStateOf<Long?>(null) } // when "Connect again" was tapped: what its attempt says is told after that
    LaunchedEffect(linkLost) { if (!linkLost) tappedAt = null }
    val showLinkBanner = !linkLost && (!online && chat.link !is io.harnesscontrol.app.chat.Link.Live || chat.link is io.harnesscontrol.app.chat.Link.Unchecked) // 0.9.5: not while a short gap is held back (link live), but also when the status says online and nobody has checked it
    val workingNow = inst?.state == RunState.WORKING && chat.link is io.harnesscontrol.app.chat.Link.Live // 0.9.5: "working" only on a proven link (stop button, tool line, progress)
    val rights = vm.rightsIn(ref.serverId, ref.session)
    val guest = server.guest
    val prof = remember(vm.profileTick, inst) { vm.instanceProfile(ref) }
    var menu by remember { mutableStateOf(false) }
    val muteChat = rememberMute(ref.serverId, ref.session)
    var guide by remember { mutableStateOf(false) }
    var quickHidden by rememberSaveable(ref.serverId, ref.session) { mutableStateOf(false) }
    var editProfile by remember { mutableStateOf(false) }
    var startDialog by remember { mutableStateOf(false) }
    var handoverDialog by remember { mutableStateOf(false) }
    var helpE by remember { mutableStateOf(false) }
    var subagentsOpen by remember { mutableStateOf(false) }
    val restart = { if (ChatSlots.startDialogEnabled) startDialog = true else vm.restartWithChannel(ref) } // the start package may ask first (bypass, code mode)
    val listState = rememberLazyListState()
    // 0.9.4: the keyboard comes up only by a tap into a field. A pull on the list closes it (never opens), and a field gives up its focus when the keyboard went away, so that nothing but a tap brings it back
    val imeUp = androidx.compose.foundation.layout.WindowInsets.isImeVisible
    val imeUpNow by androidx.compose.runtime.rememberUpdatedState(imeUp)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val closeOnDrag = remember { KeyboardCloseOnDrag({ imeUpNow }, { keyboard?.hide(); focusManager.clearFocus() }) }
    var imeWas by remember { mutableStateOf(false) }
    LaunchedEffect(imeUp) { if (imeUp != imeWas) io.harnesscontrol.app.chat.UiMotion.moveFor(io.harnesscontrol.app.chat.UiMotion.KEYBOARD_MS); if (KeyboardRule.releasesFocus(imeWas, imeUp)) focusManager.clearFocus(); imeWas = imeUp }
    // 0.9.4: the unread: the line "Ungelesene Nachrichten" before the first entry since the chat was last looked at, the list opens there, the unread are lifted. The time of the last look is taken NOW, before
    // "everything on the screen counts as read" (below) overwrites it; the set is made once per opening (ponytail: a first replay that arrives in parts after the opening is judged by its first batch).
    val readAtOpen = remember(ref) { vm.chatKeyOf(ref)?.let { vm.lastRead(it) } ?: 0.0 }
    var unreadIds by remember(ref) { mutableStateOf<List<String>?>(if (items.isNotEmpty()) unreadIdsOf(items, readAtOpen) else null) }
    var openLayoutDone by remember(ref) { mutableStateOf(false) } // the first layout of the opened chat is over; until then the list must not go to its end by itself when there are unread (it goes to them)
    LaunchedEffect(ref) { vm.transferMessage = null } // the note of another chat (e.g. "no channel") must not stand in this one
    LaunchedEffect(ref, items.isNotEmpty()) { if (unreadIds == null && items.isNotEmpty()) unreadIds = unreadIdsOf(items, readAtOpen) }
    val firstUnread = unreadIds?.firstOrNull()
    LaunchedEffect(firstUnread) {
        val id = firstUnread ?: return@LaunchedEffect
        items.indexOfFirst { it.id == id }.takeIf { it >= 0 }?.let { listState.showFromTopSettled(ChatReverse.flip(it, items.size)) }
    }
    val follow = remember { ChatFollow() } // new entries follow only a list that is at its end; a reader of the history is not pulled down, the entries below are counted
    var atEndNow by remember { mutableStateOf(true) }
    var below by remember { mutableStateOf(0) }
    var knownIds by remember(ref) { mutableStateOf<Set<String>>(emptySet()) } // what was in the chat before the newest entry came: only that one slides in
    LaunchedEffect(items.size, items.lastOrNull()?.id) { knownIds = items.map { it.id }.toSet() }
    LaunchedEffect(listState) { // the list is reversed (entry 0 = the newest, at the bottom), so the keyboard or a taller input field takes its room from the top and the last message stays where it is; only a new entry needs a push to the end
        snapshotFlow { listState.layoutInfo.totalItemsCount to ChatReverse.atEnd(listState.layoutInfo.totalItemsCount, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset) }
            .collect { (total, end) ->
                val step = follow.onLayout(total, end); atEndNow = step.atEnd; below = step.below
                if (step.scrollToEnd && total > 0 && !(firstUnread != null && !openLayoutDone)) listState.scrollToItem(0)
                if (total > 0) openLayoutDone = true
            }
    }
    LaunchedEffect(ref, items.size) { vm.chatKeyOf(ref)?.let { k -> items.lastOrNull { it.ts > 0 }?.let { vm.markRead(k, it.ts) } } } // everything on the screen counts as read
    val drafts = ChatDrafts.of(LocalContext.current); val draftKey = ChatDrafts.keyOf(ref)
    val inputState = rememberSaveable(ref.serverId, ref.session, saver = TextFieldState.Saver) { TextFieldState(drafts.load(draftKey)) } // what was typed stays when the chat is left, also over a restart (never a secret)
    val inputText: InputText = remember(inputState) { InputText(inputState) }
    var text by inputText // 0.9.3: the field is state based (a picture can only be pasted into such a field); `text` reads and writes its text
    // 0.9.5 (Tippen): `text` is read only in lambdas and effects, never in the composition of this screen: a letter must compose the field and nothing else (Tippen095Test). The screen needs one fact of the text: whether it is blank.
    val textBlank by remember(inputState) { derivedStateOf { inputState.text.isBlank() } }
    DraftSaver(inputState) { drafts.save(draftKey, it) } // the draft is saved 300 ms after the last letter and when the chat is left, from an effect
    var failure by remember { mutableStateOf<SendOutcome.Failed?>(null) }
    var sending by remember { mutableStateOf(false) }
    var showFiles by remember { mutableStateOf(false) }
    var mediaTab by remember { mutableStateOf<io.harnesscontrol.app.chat.MediaTab?>(null) } // 0.9.5 Medien: the page with images, files and links over the chat; the value is the tab it opens at
    var flashId by remember { mutableStateOf<String?>(null) } // "Im Chat zeigen": the message that is marked for a moment
    LaunchedEffect(flashId) { if (flashId != null) { delay(io.harnesscontrol.app.chat.MediaIndex.FLASH_MS); flashId = null } }
    var confirmClear by remember { mutableStateOf(false) }
    var replyTo by remember { mutableStateOf<TextItem?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var hitAt by remember { mutableStateOf(-1) }
    var viewerAt by remember { mutableStateOf<Int?>(null) } // the picture viewer, the place in [images]
    val images = remember(items) { imagesOf(items) }
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val hits = remember(items, query, searching) { if (searching) searchHits(items, query) else emptyList() }
    val hitIndex = hitAt.coerceIn(-1, hits.size - 1)
    val hitsBy = remember(hits) { hits.groupBy { it.itemId } }
    LaunchedEffect(query, searching) { hitAt = stepHit(-1, hits.size, true) } // a new search starts at the newest hit
    LaunchedEffect(hitIndex, query) { hits.getOrNull(hitIndex)?.let { h -> items.indexOfFirst { it.id == h.itemId }.takeIf { it >= 0 }?.let { listState.animateScrollToItem(ChatReverse.flip(it, items.size)) } } }
    var askPreview by remember { mutableStateOf(false) }
    var attachMenu by remember { mutableStateOf(false) }
    val startVideo = rememberVideoCapture { uri -> vm.uploadFile(ref, uri) } // a clip is a file: it does not go through the picture editor
    var fileOpen by remember { mutableStateOf<io.harnesscontrol.app.chat.Attachment?>(null) }
    val voice = vm.voice
    val ctx = LocalContext.current
    val motionOn = remember { ChatMotion.animated(FunktionSchalterA.an(ctx, FunktionSchalterA.ANIMATIONEN), animatorScale(ctx)) } // the switches of the extra functions are read when the chat opens
    val messagesOn = remember { FunktionSchalterA.an(ctx, FunktionSchalterA.NACHRICHTEN) } // W5
    val holdMicOn = remember { FunktionSchalterA.an(ctx, FunktionSchalterA.SPRACHE) } // W6
    val diffQuoteOn = remember { FunktionSchalterA.an(ctx, FunktionSchalterA.DIFF_ZITAT) } // W10
    val pinPrefs = remember { ctx.getSharedPreferences("hc", android.content.Context.MODE_PRIVATE) }
    var pinId by remember(ref) { mutableStateOf(pinPrefs.getString("pin_" + ChatDrafts.keyOf(ref), null)) }
    var voiceSettings by remember { mutableStateOf(false) }
    var micNote by remember { mutableStateOf<Int?>(null) }
    var pasteNote by remember { mutableStateOf(false) } // 0.9.3: "no picture on the clipboard", with the way that works (a Toast cuts the text off)
    val pasteNone = { pasteNote = true }
    val setText: (String) -> Unit = { text = it; failure = null }
    // hook points of the other packages (ChatSlots.kt): the guard that looks at what is sent, and a yes/no question as a dialog
    var confirm by remember { mutableStateOf<ConfirmState?>(null) }
    var guardNote by remember { mutableStateOf<String?>(null) }
    val confirmAsk = remember { ConfirmAsk { title, body, yes, no -> val d = kotlinx.coroutines.CompletableDeferred<Boolean>(); confirm = ConfirmState(title, body, yes, no, d); try { d.await() } finally { confirm = null } } }
    val guardFlow = remember { GuardFlow() } // vault package: looks at every text before it is sent or pasted
    // 0.9.5: pictures wait in a full-screen preview (PicturePreview.kt), each with its own text. The text of the chat field moves into the caption of the first picture and comes back if the preview is thrown away
    val pictures = remember { PictureDrafts() }
    var pictureNote by remember { mutableStateOf<String?>(null) }
    var sendingPictures by remember { mutableStateOf(false) }
    val addPictures: (List<android.net.Uri>) -> Unit = { uris -> scope.launch { pictures.add(ctx, uris, text) { setText("") } } }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(MAX_PICTURES)) { uris -> addPictures(uris) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) { if (PictureGate.isPicture(PictureGate.mimeOf(ctx.contentResolver.getType(uri), uri.lastPathSegment))) addPictures(listOf(uri)) else vm.uploadFile(ref, uri) } } // 0.9.5: "Attach file" with a picture: the preview, like every other way
    var cameraUri by remember { mutableStateOf<android.net.Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let { addPictures(listOf(it)) }; cameraUri = null }
    val startCamera = { cameraUri = vm.newCameraUri().also { camera.launch(it) } }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startCamera() }
    val sendPictures: () -> Unit = {
        if (!sendingPictures) scope.launch {
            sendingPictures = true
            try {
                val list = pictures.items.toList(); val captions = ArrayList<String>()
                for (d in list) { // every text goes through the same guards as a message: a key or a dangerous command is not sent on a picture either
                    var c = PictureRules.captionOf(d.text)
                    if (c.isNotEmpty()) {
                        val verdict = ChatSlots.sendGuard(ref, c, confirmAsk)
                        if (verdict is GuardVerdict.Block) { pictureNote = verdict.message; return@launch }
                        c = guardFlow.check(c) ?: return@launch
                    }
                    captions.add(c)
                }
                pictureNote = null; pictures.sent()
                haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
                follow.sentByMe() // what I send takes the list to the end
                vm.viewModelScope.launch { // runs on when the chat is left; what did not go out comes back into the preview
                    val rest = sendDrafts(vm, ref, list, captions)
                    if (rest.isNotEmpty()) { pictures.putBack(rest); pictureNote = ctx.getString(R.string.pp_back_unsent) }
                }
            } finally { sendingPictures = false }
        }
    }
    val slot = ChatSlotContext(vm, ref, { text }, setText, online, io.harnesscontrol.app.share.Right.WRITE in rights, workingNow)
    // the outbox (a message written offline or to a busy tool waits, shown, and goes by itself), the slash commands, the terminal view, the selection of messages
    val outKey = vm.chatKeyOf(ref)
    LaunchedEffect(Unit) { OutboxRunner.ensure(ctx, { vm.servers }) }
    val waiting = outKey?.let { OutboxRunner.of(it) }.orEmpty()
    val selfQueues = inst != null && inst.tool.lowercase().startsWith("claude") && inst.channel // Claude with its channel lines messages up itself
    var slashOpen by remember { mutableStateOf(false) }
    var slashLook by remember { mutableStateOf<SlashLook?>(null) }
    var customSlash by remember { mutableStateOf<List<SlashCommand>>(emptyList()) }
    val slashList = remember(inst?.tool, customSlash) { Slash.merge(Slash.builtIn(inst?.tool.orEmpty()), customSlash) }
    var showTerm by rememberSaveable(ref.serverId, ref.session) { mutableStateOf(false) } // off from the factory
    var selectMode by remember { mutableStateOf(false) }
    val selected = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val backState = BackState(viewerAt != null, attachMenu, searching, selectMode, replyTo != null) // Back closes the topmost thing first, the chat last
    androidx.activity.compose.BackHandler(backStep(backState) != BackStep.LEAVE) {
        when (backStep(backState)) {
            BackStep.CLOSE_VIEWER -> viewerAt = null
            BackStep.CLOSE_ATTACH -> attachMenu = false
            BackStep.CLOSE_SEARCH -> { searching = false; query = "" }
            BackStep.END_SELECTION -> { selectMode = false; selected.clear() }
            BackStep.DROP_REPLY -> replyTo = null
            BackStep.LEAVE -> Unit
        }
    }
    val nameOf: (TextItem) -> String = { if (it.sender == Sender.ASSISTANT) (prof?.name ?: ref.session) else if (it.senderId == null || it.senderId == vm.device?.id) vm.myName else vm.personProfile(it.senderId)?.name.orEmpty() }
    val bubbleWidth = bubbleMaxWidth(LocalChatWidthDp.current ?: androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp).dp // the width of the right pane in two-pane view
    var spoken by remember(ref) { mutableStateOf("") } // the newest answer, for the screen reader (live region below the list)
    var announced by remember(ref) { mutableStateOf(items.lastOrNull()?.id) }
    LaunchedEffect(items.lastOrNull()?.id) { announcement(items, announced, prof?.name ?: ref.session)?.let { spoken = it }; announced = items.lastOrNull()?.id }
    ShareInbox.draft?.let { d -> if (d.first == ref) LaunchedEffect(d) { setText(ShareRules.intoDraft(text, d.second)); ShareInbox.draft = null } }
    val runSlash: suspend (String) -> Unit = { line ->
        val name = line.drop(1).substringBefore(' ')
        if (name in SLASH_LOOK) {
            slashLook = SlashLook(line, null)
            val out = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { chat.sessionService().run(Slash.runAndLook(io.harnesscontrol.app.sessions.HC_SOCKET, "hc-${ref.session}", line, "s" + System.currentTimeMillis(), 2)).orEmpty() }
            slashLook = SlashLook(line, Slash.screenTail(out, 30))
        } else vm.sendQuick(ref, QuickCommand("s", line, line))
    }
    // one way out for everything the user sends: slash command, waiting (offline / busy), or at once; [stopFirst]: stop the assistant, then send this instead
    val deliver: suspend (String, Boolean) -> Unit = deliver@{ t, stopFirst ->
        sending = true
        try {
            val r = replyTo
            var body = if (r != null) withReply(r.text, t) else t
            val asCommand = r == null && !stopFirst && online && Slash.isCommand(t.trim(), slashList)
            if (!asCommand && body.isNotBlank()) {
                val verdict = ChatSlots.sendGuard(ref, body, confirmAsk)
                if (verdict is GuardVerdict.Block) { guardNote = verdict.message; return@deliver }
                body = guardFlow.check(body) ?: return@deliver // a key or a dangerous command in the text: the vault dialog or the question asks first; "Cancel" keeps the text in the field
            }
            guardNote = null
            val done = { if (text == t) text = ""; failure = null; replyTo = null }
            if (asCommand) { runSlash(t.trim()); done(); return@deliver }
            haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
            follow.sentByMe() // what I send takes the list to the end, wherever it stands
            if (stopFirst) { chat.stopInstance(ref.session); delay(600) }
            val wait = OutboxRule.waitFor(chat.status == ChatStatus.Online, chat.state.instances[ref.session]?.state == RunState.WORKING, selfQueues)
            if (wait != null && outKey != null) { OutboxRunner.add(ctx, outKey, body, wait); done(); return@deliver }
            when (val out = vm.sendText(ref, body)) {
                is SendOutcome.Sent -> done()
                is SendOutcome.Failed -> when {
                    outKey != null && out.reason == "network" -> { OutboxRunner.add(ctx, outKey, body, Wait.OFFLINE); done() } // the connection broke on the way: it waits and goes by itself
                    outKey != null && sendNote(out.reason) == SendNote.BUSY -> { OutboxRunner.add(ctx, outKey, body, Wait.BUSY); done() }
                    else -> failure = out
                }
            }
        } finally {
            sending = false
        }
    }
    var dictCancelled by remember { mutableStateOf(false) } // after "cancel" the late result of the recognizer must not write into the field again
    var textBeforeDictation by remember { mutableStateOf("") }
    var holdPhase by remember { mutableStateOf(HoldMic.Phase.IDLE) } // W6: the finger is on the microphone
    var holdLocked by remember { mutableStateOf(false) } // W6: locked, the finger may go
    LaunchedEffect(voice.dictState) { if (voice.dictState == DictState.IDLE) holdLocked = false }
    val setDictated: (String) -> Unit = { if (!dictCancelled) setText(it) }
    val beginDictation = { dictCancelled = false; textBeforeDictation = text; voice.startDictation(text, setDictated) }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) beginDictation() else voice.permissionDenied() }
    DisposableEffect(ref) { onDispose { voice.stopAll() } } // leaving the chat: nothing goes on speaking or listening
    LaunchedEffect(voice.dictState) { if (voice.dictState == DictState.STOPPING) { delay(3_100); voice.tick() } }
    val listening = voice.dictState != DictState.IDLE
    val reading = voice.read.active
    val autoOn = voice.autoPhase != io.harnesscontrol.app.voice.AutoPhase.OFF
    var tutorial by remember { mutableStateOf(false) }
    val startAuto = {
        val sendIt: (String, (Boolean) -> Unit) -> Unit = { t, done -> scope.launch { done(vm.sendText(ref, t) is SendOutcome.Sent) } }
        val answerIt: (String, String) -> Unit = { cardId, optionId -> chat.state.items(ref.session).filterIsInstance<CardItem>().firstOrNull { it.card.id == cardId }?.let { vm.answerCard(ref, it.card, CardDraft(it.card).pick(optionId)) } }
        val first = !voice.tutorialSeen
        val answerTextIt: (String, String, (Boolean) -> Unit) -> Unit = { cardId, t, done ->
            val c = chat.state.items(ref.session).filterIsInstance<CardItem>().firstOrNull { it.card.id == cardId }
            if (c != null && c.card.allowCustom) { vm.answerCard(ref, c.card, CardDraft.Answer(emptyList(), t)); done(true) } else sendIt(t, done)
        }
        voice.startAuto(chat.state.items(ref.session), sendIt, answerIt, answerTextIt)
        if (first) tutorial = true
    }
    val askMicAuto = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> if (ok) startAuto() else voice.permissionDenied() }
    val toggleAuto = {
        if (autoOn) { val left = voice.stopAuto(); if (left.isNotBlank()) text = left }
        else if (!voice.recognitionAvailable) micNote = R.string.voice_no_recognizer
        else if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED) { micNote = null; voice.clearDictError(); startAuto() }
        else { micNote = null; askMicAuto.launch(android.Manifest.permission.RECORD_AUDIO) }
    }
    LaunchedEffect(items.size, voice.autoPhase) { voice.autoItems(items) }
    LaunchedEffect(voice.autoLeftover) { voice.autoLeftover?.let { left -> text = if (text.isBlank()) left else text + " " + left; voice.clearAutoLeftover() } } // "Auto off" said by voice: what was not sent goes back to the field
    LaunchedEffect(autoOn) { while (autoOn) { delay(150); voice.autoTick() } }
    val view = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(autoOn) { view.keepScreenOn = autoOn; onDispose { view.keepScreenOn = false } }
    // a dark background needs light status bar icons; back to what it was when the chat is left
    val darkBg = vm.chatBg(vm.chatKeyOf(ref)).dark
    DisposableEffect(darkBg) {
        val c = (ctx as? android.app.Activity)?.window?.let { androidx.core.view.WindowCompat.getInsetsController(it, view) }
        val old = c?.isAppearanceLightStatusBars
        c?.isAppearanceLightStatusBars = !darkBg
        onDispose { if (c != null && old != null) c.isAppearanceLightStatusBars = old }
    }

    val bgKey = vm.chatKeyOf(ref)
    val bg = vm.chatBg(bgKey)
    var bgDialog by remember { mutableStateOf(false) }
    AppTheme(dark = bg.dark) {
    Box(Modifier.fillMaxSize()) {
    ChatBackdrop(bg, bgKey, vm.imageDir, io.harnesscontrol.app.core.ChatBgStore.imageName(if (vm.hasOwnBg(bgKey)) bgKey else null), calm = items.isNotEmpty(), calmAlpha = vm.display.clockStrength.calm, calmLight = vm.display.clockStrength.light, paused = { imeUp || listState.isScrollInProgress || viewerAt != null })
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground, LocalClockStrength provides vm.display.clockStrength) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Chats })
            val mediaOpenDesc = stringResource(R.string.media_open_desc)
            Row(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp)).clickable(onClickLabel = mediaOpenDesc, role = androidx.compose.ui.semantics.Role.Button) { mediaTab = io.harnesscontrol.app.chat.MediaTab.IMAGES }, verticalAlignment = Alignment.CenterVertically) { // 0.9.5: a tap on the name or the picture opens the page (it did nothing before)
            BotAvatar(prof?.name ?: ref.session, prof?.picture, inst?.tool.orEmpty(), 44)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(prof?.name ?: ref.session, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val tr = trafficOf(chat, ref.session); val working = tr.why == io.harnesscontrol.app.chat.Why.WORKING
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(tr, 12.dp); Spacer(Modifier.width(5.dp))
                    Text(if (working) stringResource(R.string.chat_typing) else stateText(chat, ref.session), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                approvalsOf(inst)?.let { Text(stringResource(R.string.chat_approvals_relay), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            }
            Box {
                HcIconButton(Icons.Rounded.MoreVert, stringResource(R.string.chat_menu), { menu = true })
                androidx.compose.material3.DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    var menuIndex = 0
                    @Composable fun entry(icon: androidx.compose.ui.graphics.vector.ImageVector, label: Int, enabled: Boolean = true, check: Boolean = false, click: () -> Unit) {
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text(stringResource(label)) }, enabled = enabled, onClick = { menu = false; click() }, modifier = Modifier.staffel(menuIndex++), // 0.9.5: the entries come in one after the other
                            leadingIcon = { HcIcon(icon, null) }, trailingIcon = if (check) ({ HcIcon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
                        )
                    }
                    if (io.harnesscontrol.app.share.Right.PREVIEW in rights) entry(Icons.Rounded.Visibility, R.string.preview_button, online) { askPreview = true }
                    entry(Icons.Rounded.PhotoLibrary, R.string.media_menu) { mediaTab = io.harnesscontrol.app.chat.MediaTab.IMAGES } // 0.9.5: also for guests (they see the same chat); "Serverordner" below is the folder on the server
                    if (!guest) entry(Icons.Rounded.Folder, R.string.chat_files, online) { showFiles = true }
                    if (io.harnesscontrol.app.share.Right.WRITE in rights) entry(Icons.Rounded.AutoMode, R.string.auto_menu, true, autoOn) { toggleAuto() }
                    if (!guest) entry(Icons.Rounded.Terminal, R.string.chat_mode_terminal, inst?.hasTerminal == true && online) { vm.openInstanceTerminal(ref) }
                    if (!guest) entry(Icons.Rounded.Bolt, R.string.quick_title, true, !quickHidden) { quickHidden = !quickHidden }
                    if (!guest) entry(Icons.Rounded.Terminal, R.string.e_term_view, inst?.hasTerminal == true && online, showTerm) { showTerm = !showTerm }
                    entry(Icons.Rounded.Checklist, R.string.e_select, items.isNotEmpty()) { selectMode = true; selected.clear() }
                    entry(Icons.Rounded.Search, R.string.fs_c_search_menu, items.isNotEmpty()) { searching = true }
                    androidx.compose.material3.HorizontalDivider()
                    if (!guest) entry(Icons.Rounded.SwapHoriz, R.string.t2_handover_menu, online) { handoverDialog = true }
                    if (!guest) entry(Icons.Rounded.Person, R.string.chat_profile) { editProfile = true }
                    entry(Icons.Rounded.NotificationsOff, if (muteChat.on) R.string.fs_n_unmute else R.string.fs_n_mute, true, muteChat.on) { muteChat.toggle() }
                    entry(Icons.Rounded.Palette, R.string.chat_background) { bgDialog = true }
                    entry(Icons.Rounded.RecordVoiceOver, R.string.voice_settings) { voiceSettings = true }
                    entry(Icons.Rounded.DeleteSweep, R.string.chat_clear) { confirmClear = true }
                    entry(Icons.Rounded.HelpOutline, R.string.help_title) { onHelp() }
                    if (!guest) androidx.compose.material3.DropdownMenuItem(// the subagents of this session (read only)
                        text = { Text((inst?.subagents ?: 0).let { if (it > 0) stringResource(R.string.fs_u_menu_n, it) else stringResource(R.string.fs_u_menu) }) },
                        enabled = online, onClick = { menu = false; subagentsOpen = true }, leadingIcon = { HcIcon(Icons.Rounded.AccountTree, null) },
                    )
                    entry(Icons.Rounded.Info, R.string.e_help_title) { helpE = true }
                }
            }
        }
        if (searching) ChatSearchBar(query, { query = it }, hits.size, hitIndex, { hitAt = stepHit(hitIndex, hits.size, true) }, { hitAt = stepHit(hitIndex, hits.size, false) }) { searching = false; query = "" }
        if (messagesOn) ChatMessages.pinned(items, pinId)?.let { p -> // the pinned message under the top line; a tap takes the list to it
            PinBar(p, { items.indexOfFirst { it.id == p.id }.takeIf { it >= 0 }?.let { scope.launch { listState.animateScrollToItem(ChatReverse.flip(it, items.size)) } } }, { pinId = null; pinPrefs.edit().remove("pin_" + ChatDrafts.keyOf(ref)).apply() })
        }
        if (!guest) SessionUsageBar(vm, ref) // the limits of this session (package A), read from the server
        if (linkLost) {
            val retry = io.harnesscontrol.app.chat.RetryRules.of(tappedAt, chat.trying, chat.lastFailedAt)
            val last = (chat.link as io.harnesscontrol.app.chat.Link.Lost).lastMs
            val permanent = chat.status is ChatStatus.NoService || chat.status is ChatStatus.Closed
            StandBlock(
                stringResource(R.string.link_lost_title),
                if (permanent) linkText(chat, guest) else if (last != null) stringResource(R.string.link_lost_sub, server.name, io.harnesscontrol.app.core.TimeFormat.hm(last)) else stringResource(R.string.link_lost_sub_nolast, server.name),
                stringResource(if (retry == io.harnesscontrol.app.chat.Retry.RUNNING) R.string.link_retrying else R.string.link_retry), Icons.Rounded.Refresh,
                { tappedAt = System.currentTimeMillis(); vm.reconnectChats(server) }, // 0.9.4: the same call as a tap on the banner: a waiting loop tries at once, an ended one starts again (AppViewModel.reconnectChats)
                note = if (retry == io.harnesscontrol.app.chat.Retry.FAILED) stringResource(R.string.link_retry_failed) else null, busy = retry == io.harnesscontrol.app.chat.Retry.RUNNING,
            )
        }
        if (showLinkBanner) Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().clickable { vm.server(ref.serverId)?.let { vm.reconnectChats(it) } }) { // 0.9.4: a tap connects at once
            Text(linkText(chat, guest), Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
        }
        // a Claude session without its channel can only take text (no pictures, no files): say so, and offer to start it again with the channel
        var graceOver by remember(ref) { mutableStateOf(false) }
        LaunchedEffect(ref, inst?.channel) { graceOver = false; delay(NO_CHANNEL_GRACE_MS); graceOver = true } // the channel needs a few seconds after the start
        val ended = inst?.state == RunState.ENDED
        if (online && !guest && ended) StandBlock( // look "Ruhe" (draft `beendet`); the button is what it was: the session is ended and started again in its folder (AppViewModel.restartWithChannel), or the start dialog asks first
            chat.endedAt[ref.session]?.let { stringResource(R.string.chat_ended_at, io.harnesscontrol.app.core.TimeFormat.hm(it)) } ?: stringResource(R.string.chat_ended),
            stringResource(R.string.chat_ended_sub), stringResource(R.string.chat_restart), Icons.Rounded.PlayArrow, { restart() },
        )
        if (noChannelBannerShown(online, guest, ended, graceOver, inst, chat.state.openCards(ref.session).size)) Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.chat_no_channel), Modifier.weight(1f).padding(vertical = 8.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { restart() }, colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_restart_channel)) }
            }
        }
        chat.notices[ref.session]?.let { n ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (n.code == "no_hook_state") stringResource(R.string.notice_no_hook_state) else n.text, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    if (n.code == "no_hook_state") TextButton(onClick = { guide = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.notice_guide)) }
                    HcIconButton(Icons.Rounded.Close, stringResource(R.string.close), { chat.notices.remove(ref.session) })
                }
            }
        }
        vm.transfer?.let { t ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val pct = if (t.total > 0) (t.done * 100 / t.total).toInt() else 0
                        Text(stringResource(if (t.up) R.string.chat_sending_file else R.string.chat_receiving_file, t.name, pct), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = { vm.cancelTransfer() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_file_cancel)) }
                    }
                    LinearProgressIndicator(progress = { if (t.total > 0) t.done.toFloat() / t.total else 0f }, modifier = Modifier.fillMaxWidth())
                }
            }
        }
        vm.transferMessage?.let { m ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m, Modifier.weight(1f).padding(vertical = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { vm.transferMessage = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
                }
            }
        }
        if (selectMode) SelectBar(
            selected.size,
            onCopy = {
                val plan = forwardPlan(items.filterIsInstance<TextItem>().filter { it.id in selected }) { if (it.sender == Sender.ASSISTANT) (prof?.name ?: ref.session) else if (it.senderId == null || it.senderId == vm.device?.id) vm.myName else vm.personProfile(it.senderId)?.name.orEmpty() }
                (ctx.getSystemService(android.content.ClipboardManager::class.java)).setPrimaryClip(android.content.ClipData.newPlainText("chat", plan.text)); selectMode = false; selected.clear()
            },
            onShare = {
                val picked = items.filterIsInstance<TextItem>().filter { it.id in selected }
                val plan = forwardPlan(picked) { if (it.sender == Sender.ASSISTANT) (prof?.name ?: ref.session) else if (it.senderId == null || it.senderId == vm.device?.id) vm.myName else vm.personProfile(it.senderId)?.name.orEmpty() }
                selectMode = false; selected.clear()
                scope.launch { shareOut(ctx, vm, ref, plan) }
            },
            onClose = { selectMode = false; selected.clear() },
        )
        if (showTerm && !guest && inst?.hasTerminal == true) TerminalPeek(chat, ref.session, online, onOpen = { vm.openInstanceTerminal(ref) })
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(Modifier.fillMaxSize().nestedScroll(closeOnDrag), state = listState, reverseLayout = true, verticalArrangement = Arrangement.spacedBy(12.dp)) { // reversed (the newest at the bottom); 0.9.4: a pull on the list only CLOSES the keyboard (the nested scroll of the keyboard insets also pulled it up at the end of the list)
            when (emptyView(items.isEmpty(), online, chat.state.lastSeq >= 0 || inst != null, chat.status == ChatStatus.Connecting || chat.status is ChatStatus.Reconnecting)) { // "no messages" only when the connection stands and the list is really empty
                EmptyView.LOADING -> item { ChatLoadingHint() }
                EmptyView.EMPTY -> item { // look "Ruhe": the clock stands big behind, below it a serif line and one sentence
                    Column(Modifier.fillParentMaxHeight().fillMaxWidth().padding(vertical = 24.dp, horizontal = 12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) { // below the clock, straight above the field (draft chat-leer)
                        Text(stringResource(R.string.chat_empty_title), style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                        Text(stringResource(R.string.chat_empty_hint, prof?.name ?: ref.session), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Normal), color = Hc.text2, textAlign = TextAlign.Center)
                    }
                }
                EmptyView.NONE -> Unit
            }
            val seps = daySeparators(items)
            val arrivalIds = knownIds // the entries that were there before the newest one came
            itemsIndexed(items.asReversed(), key = { _, it -> it.id }, contentType = { _, it -> it::class }) { ridx, item -> // 0.9.5: contentType, so that a bubble that scrolls out is reused for the next one of its kind instead of being built from scratch
                val idx = ChatReverse.flip(ridx, items.size) // the place in the chat: what the code below knows (neighbours, ticks, the changes under an answer)
                val arrival = remember(item.id) { motionOn && ridx == 0 && ChatMotion.isArrival(arrivalIds, item.id) }
                Box((if (motionOn) Modifier.animateItem().then(if (arrival) Modifier.arrives() else Modifier) else Modifier).then(if (item.id == flashId) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.ZEIGEN_BLITZ), RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp)) else Modifier)) { // 0.9.4: the unread are lifted
                Column {
                if (item.id in seps) DayPill(item.ts)
                if (item.id == firstUnread) UnreadDivider()
                when (item) {
                    is TextItem -> {
                        val mine = item.sender == Sender.USER && (item.senderId == null || item.senderId == vm.device?.id)
                        val author = if (item.sender == Sender.ASSISTANT) "assistant" else item.senderId ?: "me"
                        val prev = items.getOrNull(idx - 1) as? TextItem
                        val prevAuthor = prev?.let { if (it.sender == Sender.ASSISTANT) "assistant" else it.senderId ?: "me" }
                        val who = remember(vm.profileTick, prof, author) { if (item.sender == Sender.ASSISTANT) (prof?.name ?: ref.session) to prof?.picture else vm.personProfile(item.senderId)?.let { it.name to it.picture } ?: (item.senderId.orEmpty() to null) }
                        val rs = voice.read.takeIf { it.messageId == item.id }
                        val next = items.getOrNull(idx + 1) as? TextItem
                        val nextAuthor = next?.let { if (it.sender == Sender.ASSISTANT) "assistant" else it.senderId ?: "me" }
                        Bubble(
                            item, mine, nextAuthor != author, if (!mine && author != prevAuthor) who else null,
                            reading = rs?.active == true, marked = rs?.range,
                            onPlay = { voice.toggleRead(item.id, item.text) }, onTapAt = { voice.readFrom(item.id, item.text, it) },
                            time = if (hasTime(item.ts)) clockText(item.ts) else null, ticks = if (mine) ticks(items, idx) else 0, onReply = { replyTo = item },
                            thumb = { att -> vm.fileOf(ref, att) }, onFile = { a -> val i = images.indexOfFirst { it.fileId == a.fileId }; if (a.isImage && i >= 0) viewerAt = i else fileOpen = a },
                            extra = BubbleExtra(bubbleWidth, hitsBy[item.id].orEmpty().map { it.range }, hits.getOrNull(hitIndex)?.takeIf { it.itemId == item.id }?.range, io.harnesscontrol.app.share.Right.WRITE in rights, if (mine) null else who.first,
                                onForward = { scope.launch { shareOut(ctx, vm, ref, forwardPlan(listOf(item), nameOf)) } },
                                onQuote = if (messagesOn) ({ q: String -> ChatMessages.quoteTarget(items, idx, q)?.let { at -> scope.launch { listState.animateScrollToItem(ChatReverse.flip(at, items.size)) } }; Unit }) else null,
                                onPin = if (messagesOn && item.attachment == null) { { pinId = ChatMessages.togglePin(pinId, item.id).also { n -> pinPrefs.edit().apply { if (n == null) remove("pin_" + ChatDrafts.keyOf(ref)) else putString("pin_" + ChatDrafts.keyOf(ref), n) }.apply() } } } else null,
                                pinned = pinId == item.id, markable = messagesOn),
                        )
                        TurnChangesSlot(ref, items, idx, guest, onQuote = if (diffQuoteOn) ({ q: String -> replyTo = TextItem("diff:" + System.nanoTime(), 0.0, Sender.ASSISTANT, q) }) else null) // a line of the changes becomes the quote of the message: "Changes (N files, +x -y)" under the last text of an answer
                    }
                    is io.harnesscontrol.app.chat.NoteItem -> NoteHint(item)
                    is CardItem -> CardView(item, chat.problems[item.id], online && io.harnesscontrol.app.share.Right.APPROVE in rights, onTerminal = { vm.openInstanceTerminal(ref) }, share = run {
                        val said = cardShareText(item.card, item.resolution, stringResource(R.string.card_allowed), stringResource(R.string.card_denied), stringResource(R.string.fs_c_answer))
                        CardShare(said, io.harnesscontrol.app.share.Right.WRITE in rights, onCopy = { ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("chat", said)) },
                            onReply = { replyTo = TextItem(item.id, item.ts, Sender.ASSISTANT, said) }, onForward = { scope.launch { shareOut(ctx, vm, ref, ForwardPlan(said, emptyList())) } })
                    }) { a ->
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Confirm)
                        // a request for a secret: after the approval the vault writes the value into the file (fingerprint), the service only hears how it went
                        if (item.card.secret != null && a.selected.isNotEmpty() && "deny" !in a.selected) scope.launch { vm.transferMessage = fulfillSecret(ctx, ref, item.card, a).ifBlank { null } }
                        else vm.answerCard(ref, item.card, a)
                    }
                }
                }
                // selecting messages to forward: a tap on a message ticks it; only text, pictures and files of the chat can be ticked
                if (selectMode && item is TextItem) {
                    val on = item.id in selected
                    val pickDesc = stringResource(R.string.e_select_message)
                    Box(Modifier.matchParentSize().clickable(onClickLabel = pickDesc) { if (on) selected.remove(item.id) else selected.add(item.id) }.then(if (on) Modifier.background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.TOENUNG_16)) else Modifier).semantics { this.selected = on })
                }
                }
            }
        }
        if (!atEndNow && items.isNotEmpty()) ScrollDownButton(below, { scope.launch { listState.animateScrollToItem(0) } }, Modifier.align(Alignment.BottomEnd).padding(8.dp))
        if (messagesOn) FloatingDayHost(listState, items, Modifier.align(Alignment.TopCenter)) // the day of the oldest message on the screen, while the list moves
        }
        Box(Modifier.size(1.dp).semantics { liveRegion = androidx.compose.ui.semantics.LiveRegionMode.Polite; contentDescription = spoken })
        guardNote?.let { n -> Text(n, Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        failure?.let { f ->
            when (sendNote(f.reason)) {
                SendNote.HOOKS -> Unit // the banner above says it and has the guide
                SendNote.ENDED -> Text(stringResource(R.string.chat_ended_not_sent), Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) // the banner offers the restart; the text stays in the field
                SendNote.BUSY -> Text(stringResource(R.string.chat_busy), Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall) // quiet: nothing is wrong, the text stays in the field
                SendNote.OTHER -> Text(failText(f.reason), Modifier.padding(vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        }
        (voice.dictError ?: voice.read.error)?.let { e ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(voiceErrorText(e), Modifier.weight(1f).padding(vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { voice.clearDictError(); voice.clearReadError() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
            }
        }
        if (pasteNote) Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.a93_paste_none), Modifier.weight(1f).padding(vertical = 4.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = { pasteNote = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
        }
        micNote?.let { n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(n), Modifier.weight(1f).padding(vertical = 4.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { micNote = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
            }
        }
        if (listening) Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_CODE.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
          Column {
            Text(
                stringResource(if (voice.dictState == DictState.STOPPING) R.string.voice_stopping else R.string.voice_listening, stringResource(if (voice.dictLang == io.harnesscontrol.app.voice.VoiceLang.DE) R.string.voice_lang_de else R.string.voice_lang_en)),
                Modifier.padding(horizontal = 12.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium,
            )
            if (holdMicOn && (holdPhase == HoldMic.Phase.HOLDING || holdLocked)) Text(stringResource(if (holdLocked) R.string.a92_hold_locked else R.string.a92_hold_hint), Modifier.padding(start = 12.dp, end = 12.dp, bottom = 8.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
          }
        }
        if (autoOn) AutoPanel(voice, onHelp = { tutorial = true }, onOff = { toggleAuto() })
        ChatPanelSlot(slot)
        if (waiting.isNotEmpty()) OutboxStrip(waiting, OutboxRunner.refused, online, onRemove = { OutboxRunner.remove(it) }, onRetry = { OutboxRunner.retry(it) }, onToText = { q -> if (text.isBlank()) { text = q.text; OutboxRunner.remove(q.id) } })
        if (!guest) SlashChipsFor(inputState, slashList) { c -> setText("/" + c.name + if (c.takesArg) " " else "") }
        if (!guest && !autoOn && !quickHidden) QuickBar(vm, ref) { quickHidden = true }
        replyTo?.let { r ->
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Row(Modifier.padding(start = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).heightIn(min = 32.dp).background(MaterialTheme.colorScheme.primary))
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                        Text(stringResource(R.string.chat_reply_to), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        Text(r.text.trim().lines().firstOrNull { it.isNotBlank() }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                    HcIconButton(Icons.Rounded.Close, stringResource(R.string.close), { replyTo = null })
                }
            }
        }
        if (!autoOn && stopAndSendOffered(workingNow, textBlank, io.harnesscontrol.app.share.Right.WRITE in rights, sending)) Text(stringResource(R.string.f_stop_send_hint), Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) // the long press is no secret
        if (!autoOn) {
            val attach = stringResource(R.string.chat_attach)
            val canWrite = io.harnesscontrol.app.share.Right.WRITE in rights
            val working = workingNow
            val tapMic = {
                when {
                    listening -> voice.stopDictation()
                    reading -> Unit // echo protection: the microphone stays shut while something is read aloud
                    !voice.recognitionAvailable -> micNote = R.string.voice_no_recognizer
                    androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.RECORD_AUDIO) == android.content.pm.PackageManager.PERMISSION_GRANTED -> { micNote = null; voice.clearDictError(); beginDictation() }
                    else -> { micNote = null; askMic.launch(android.Manifest.permission.RECORD_AUDIO) }
                }
            }
            // one round accent button on the right: stop (reading, recording, or the assistant at work), the microphone while the field is empty, else send; they change with a short zoom
            val act = when { reading || listening -> 0; working && textBlank && canWrite -> 1; textBlank && canWrite -> 2; else -> 3 }
            val holdLockPx = with(androidx.compose.ui.platform.LocalDensity.current) { HoldMic.LOCK_DP.dp.toPx() }; val holdCancelPx = with(androidx.compose.ui.platform.LocalDensity.current) { HoldMic.CANCEL_DP.dp.toPx() }
            val hold = remember(holdLockPx, holdCancelPx) { HoldMic(holdLockPx, holdCancelPx) }
            val actNow by androidx.compose.runtime.rememberUpdatedState(act)
            ChatComposerLayout(
                field = {
                    ChatInputField(
                        inputState, guardFlow, enabled = canWrite, readOnly = listening,
                        placeholder = stringResource(if (canWrite) R.string.chat_input_hint else R.string.chat_no_write),
                        onImage = if (!guest && canWrite && online && vm.transfer == null) ({ u -> cachePasted(ctx, u)?.let { addPictures(listOf(it)) } }) else null, // a picture from the keyboard is attached like "Attach picture"
                        onEnter = { if (text.isNotBlank() && canWrite && !sending) { val t = text; scope.launch { deliver(t, false) } } }, // Enter of a keyboard with keys sends, Shift+Enter is a new line
                        onEdited = { failure = null },
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                tools = {
                    if (!guest) Box {
                        HcIconButton(Icons.Rounded.AttachFile, attach, { attachMenu = true }, enabled = online && vm.transfer == null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        androidx.compose.material3.DropdownMenu(expanded = attachMenu, onDismissRequest = { attachMenu = false }) {
                            var attachIndex = 0 // 0.9.5: the entries come in one after the other, as in the other menus
                            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.attach_photo)) }, leadingIcon = { HcIcon(Icons.Rounded.Image, null) }, onClick = { attachMenu = false; pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }, modifier = Modifier.staffel(attachIndex++))
                            AttachPasteItem(onPicture = { u -> if (cachePasted(ctx, u)?.let { addPictures(listOf(it)) } == null) pasteNone() }, onNone = { pasteNone() }, onDone = { attachMenu = false }, modifier = Modifier.staffel(attachIndex++)) // 0.9.3: always offered; the clipboard is read at the tap, and a hint says when there is no picture
                            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.attach_camera)) }, leadingIcon = { HcIcon(Icons.Rounded.PhotoCamera, null) }, onClick = {
                                attachMenu = false
                                if (androidx.core.content.ContextCompat.checkSelfPermission(ctx, android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) startCamera() else askCamera.launch(android.Manifest.permission.CAMERA)
                            }, modifier = Modifier.staffel(attachIndex++))
                            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.y_attach_video)) }, leadingIcon = { HcIcon(Icons.Rounded.PhotoCamera, null) }, onClick = { attachMenu = false; startVideo() }, modifier = Modifier.staffel(attachIndex++))
                            androidx.compose.material3.DropdownMenuItem(text = { Text(stringResource(R.string.attach_file)) }, leadingIcon = { HcIcon(Icons.Rounded.InsertDriveFile, null) }, onClick = { attachMenu = false; pick.launch(arrayOf("*/*")) }, modifier = Modifier.staffel(attachIndex++))
                        }
                    }
                    if (!guest && canWrite) ToolLabel(Icons.Rounded.Bolt, stringResource(R.string.e_slash_open), online, {
                        slashOpen = true
                        scope.launch { customSlash = Slash.parseCustom(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { chat.sessionService().run(Slash.listCustomCommand(io.harnesscontrol.app.sessions.HC_SOCKET, "hc-${ref.session}")).orEmpty() }) } // what the session has of its own
                    })
                    ChatComposerExtraSlot(slot)
                },
                action = {
            Box(Modifier.pointerInput(holdMicOn, hold) { // hold the microphone to record, slide up to lock, slide left to cancel; a quick tap works as before
                if (!holdMicOn) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = androidx.compose.ui.input.pointer.PointerEventPass.Initial)
                    if (actNow != 2) return@awaitEachGesture
                    down.consume(); hold.down(); holdPhase = hold.phase; tapMic()
                    var upAt = down.uptimeMillis
                    while (true) {
                        val c = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed) { upAt = c.uptimeMillis; break }
                        when (hold.move(c.position.x - down.position.x, c.position.y - down.position.y)) {
                            HoldMic.Phase.LOCKED -> { holdLocked = true; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate) }
                            HoldMic.Phase.CANCELLED -> { dictCancelled = true; voice.stopDictation(); text = textBeforeDictation; haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject) }
                            else -> Unit
                        }
                        holdPhase = hold.phase
                    }
                    if (hold.up(upAt - down.uptimeMillis) == HoldMic.Up.STOP) voice.stopDictation()
                    holdPhase = hold.phase
                }
            }) {
            androidx.compose.animation.AnimatedContent(
                act, label = "action",
                transitionSpec = { (androidx.compose.animation.scaleIn(androidx.compose.animation.core.tween(160)) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160))) togetherWith (androidx.compose.animation.scaleOut(androidx.compose.animation.core.tween(120)) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(120))) },
            ) { which ->
                val description = stringResource(when (which) { 0 -> if (reading) R.string.voice_stop_reading else R.string.voice_stop_listening; 1 -> R.string.chat_stop; 2 -> R.string.voice_mic; else -> R.string.chat_send })
                val stopAndSend = which == 3 && stopAndSendOffered(working, textBlank, canWrite, sending) // long press while the assistant works: stop it and send this instead
                ChatActionButton(
                    icon = when (which) { 0, 1 -> Icons.Rounded.Stop; 2 -> Icons.Rounded.Mic; else -> Icons.AutoMirrored.Rounded.Send },
                    description = description,
                    enabled = which != 3 || (!textBlank && !sending && canWrite),
                    onLongClick = if (stopAndSend) ({ val t = text; scope.launch { deliver(t, true) } }) else null,
                    onLongClickLabel = stringResource(R.string.e_stop_and_send),
                    onClick = {
                        if (which <= 1) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.Reject)
                        when (which) {
                            0 -> if (reading) voice.stopRead() else voice.stopDictation()
                            1 -> vm.stopInstance(ref)
                            2 -> tapMic()
                            else -> { val t = text; scope.launch { deliver(t, false) } }
                        }
                    },
                )
            }
            }
                },
            )
        }
    }
    }
    }
    }
    fileOpen?.let { FileDialog(vm, ref, it) { fileOpen = null } }
    viewerAt?.let { i -> ImageViewer(images, i, { a -> vm.fileOf(ref, a) }) { viewerAt = null } }
    if (pictures.open) PicturePreview(
        pictures, motion = motionOn, sending = sendingPictures, note = pictureNote,
        onAdd = { pickPhoto.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        onSend = sendPictures, onCancel = { pictures.cancel()?.let { if (text.isBlank()) setText(it) } }, target = ref.session,
    )
    mediaTab?.let { t ->
        MediaPage(
            title = prof?.name ?: ref.session, items = items, start = t, online = online, views = remember { io.harnesscontrol.app.chat.MediaViewStore(io.harnesscontrol.app.keys.PrefsText(pinPrefs)) },
            who = { s, id -> if (s == Sender.ASSISTANT) (prof?.name ?: ref.session) else if (id == null || id == vm.device?.id) null else vm.personProfile(id)?.name.orEmpty() },
            fetch = { a -> vm.fetchOf(ref, a) }, probe = { a -> vm.fileStillThere(ref, a) }, localFile = { a -> vm.fileLocal(ref, a) },
            onOpenFile = { a -> fileOpen = a },
            onShow = { id -> mediaTab = null; io.harnesscontrol.app.chat.MediaIndex.chatIndexOf(items, id)?.let { at -> scope.launch { listState.showFromTop(ChatReverse.flip(at, items.size)); flashId = id } } },
            onClose = { mediaTab = null },
        )
    }
    if (bgDialog) BackgroundDialog(vm, bgKey) { bgDialog = false }
    if (guide) AlertDialog(
        onDismissRequest = { guide = false }, title = { Text(stringResource(R.string.notice_guide_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(R.string.notice_guide_text), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton(onClick = { guide = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
    if (voiceSettings) VoiceSettingsDialog(voice) { voiceSettings = false }
    ChatDialogsSlot(slot)
    if (subagentsOpen) SubagentsDialog(ref, inst?.subagents) { subagentsOpen = false }
    GuardDialogs(guardFlow)
    if (helpE) AlertDialog(
        onDismissRequest = { helpE = false }, title = { Text(stringResource(R.string.e_help_title)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(stringResource(R.string.e_help_text) + "\n" + stringResource(R.string.y_swipe_help) + "\n" + stringResource(R.string.y_apk_help) + "\n" + stringResource(R.string.y_video_help) + "\n" + stringResource(R.string.fs_c_help), style = MaterialTheme.typography.bodyMedium) } },
        confirmButton = { TextButton(onClick = { helpE = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
    if (slashOpen) SlashSheet(
        slashList, inst?.tool.orEmpty(), onClose = { slashOpen = false },
        onRun = { line -> slashOpen = false; scope.launch { runSlash(line) } },
    )
    slashLook?.let { l -> SlashLookDialog(l, onClose = { slashLook = null }) }
    StartDialogSlot(vm, ref, startDialog) { startDialog = false }
    HandoverHost(vm, ref, handoverDialog) { handoverDialog = false }
    confirm?.let { c -> AlertDialog(
        onDismissRequest = { c.answer.complete(false) }, title = { Text(c.title) }, text = { Text(c.text) },
        confirmButton = { TextButton(onClick = { c.answer.complete(true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(c.yes) } },
        dismissButton = { TextButton(onClick = { c.answer.complete(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(c.no) } },
    ) }
    if (tutorial) AutoTutorialDialog { tutorial = false }
    if (editProfile) ProfileDialog(stringResource(R.string.chat_profile), prof?.name ?: ref.session, prof?.picture, true, prof?.description, { editProfile = false }) { n, d, p -> vm.saveInstanceProfile(ref, io.harnesscontrol.app.share.Profile(n, d, p)); editProfile = false }
    if (askPreview) PreviewDialog(vm, ref, chat) { askPreview = false }
    vm.previewFailed?.let { n -> AlertDialog(onDismissRequest = { vm.previewFailed = null }, text = { Text(stringResource(R.string.preview_failed, n)) }, confirmButton = { TextButton(onClick = { vm.previewFailed = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } }) }
    if (showFiles) FilesDialog(vm, ref, chat) { showFiles = false }
    if (confirmClear) AlertDialog(
        onDismissRequest = { confirmClear = false },
        title = { Text(stringResource(R.string.chat_clear)) },
        text = { Text(stringResource(R.string.chat_clear_text)) },
        confirmButton = { TextButton(onClick = { chat.clearHistory(ref.session); confirmClear = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_clear_do), color = MaterialTheme.colorScheme.error) } },
        dismissButton = { TextButton(onClick = { confirmClear = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun failText(reason: String): String = when {
    reason == "network" -> stringResource(R.string.chat_not_sent_network)
    reason == "nofiles" -> stringResource(R.string.chat_not_sent_files)
    reason.startsWith("refused:") -> stringResource(R.string.chat_not_sent_refused, reason.removePrefix("refused:"))
    reason.startsWith("file:") -> stringResource(R.string.chat_not_sent_file, reason.removePrefix("file:"))
    reason.startsWith("error:") -> stringResource(R.string.card_problem_other) + " (" + reason.removePrefix("error:") + ")"
    else -> stringResource(R.string.chat_not_sent_network)
}

private const val SHOWN_CHARS = 3_000

/** A swipe on a yes/no card counts after this many pixels and is sent after this many milliseconds, unless taken back. */
private const val SWIPE_PX = 160f
private const val SWIPE_UNDO_MS = 3_000L

/** A question of a hook (see [ConfirmAsk]) while its dialog is on the screen. */
private class ConfirmState(val title: String, val text: String, val yes: String, val no: String, val answer: kotlinx.coroutines.CompletableDeferred<Boolean>)

/** How long a Claude session may show "no channel" before the banner appears: the channel connects a few seconds after the start. */
private const val NO_CHANNEL_GRACE_MS = 8_000L

/** Look "Ruhe": the answers have no bubble; behind their text the clock is veiled (the screen colour at [ThemaWerte.TEXT_SCHLEIER]) so that the text keeps 4.5:1 over it. */
@Composable
private fun textVeil(): Color = MaterialTheme.colorScheme.surface.copy(alpha = LocalClockStrength.current.veil) // 0.9.5: denser with a stronger clock (ClockStrengthTest)

/** 0.9.5: bare text on the clock (the day line, the chip of the changes) gets the veil as soon as the clock is stronger than quiet; in quiet the dimmed clock itself keeps 4.5:1 for the three text grades (ClockStrengthTest). */
@Composable
internal fun Modifier.clockVeil(): Modifier =
    if (LocalClockStrength.current == io.harnesscontrol.app.core.ClockStrength.QUIET) this else this.background(textVeil(), RoundedCornerShape(ThemaWerte.ECKE_SCHLEIER.dp)).padding(horizontal = 10.dp, vertical = 2.dp)

/** Above the text of an answer (look "Ruhe"): who and when in the third text grade, the quiet speaker at the right end (read aloud, a 48 dp target). */
@Composable
private fun AgentLine(who: String?, time: String?, readable: Boolean, reading: Boolean, playLabel: String, onPlay: () -> Unit) {
    if (who == null && time == null && !readable) return
    Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(listOfNotNull(who, time).joinToString(" "), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = Hc.text3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (readable) Box(Modifier.size(48.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onPlay).semantics { contentDescription = playLabel }, contentAlignment = Alignment.Center) {
            HcIcon(if (reading) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Hc.text3, size = ICON_SMALL)
        }
    }
}

/** A day separator in the chat: a small pill with "Today", "Yesterday" or the date. */
@Composable
private fun DayPill(ts: Double) {
    val day = dayOf(ts); val today = java.time.LocalDate.now()
    val text = when (dayName(day, today)) {
        io.harnesscontrol.app.chat.DayName.TODAY -> stringResource(R.string.chat_today)
        io.harnesscontrol.app.chat.DayName.YESTERDAY -> stringResource(R.string.chat_yesterday)
        io.harnesscontrol.app.chat.DayName.DATE -> io.harnesscontrol.app.core.TimeFormat.dateLong(day)
    }
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { // look "Ruhe": a small spaced capital line, no pill
        Text(text.uppercase(), Modifier.clockVeil(), style = MaterialTheme.typography.labelMedium.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(ThemaWerte.KICKER_LAUFWEITE_EM, androidx.compose.ui.unit.TextUnitType.Em)), color = Hc.text3)
    }
}

/**
 * A message: a bubble with a small corner on the side of the sender, the time and (for own messages) one tick for sent and two for
 * answered inside the bubble at the bottom right, a quote on top if the message answers another one. Swiping a message to the right starts a reply.
 */
@Composable
private fun Bubble(item: TextItem, mine: Boolean, tail: Boolean, header: Pair<String, ByteArray?>?, reading: Boolean, marked: IntRange?, onPlay: () -> Unit, onTapAt: (Int) -> Unit, time: String?, ticks: Int, onReply: () -> Unit, thumb: suspend (Attachment) -> java.io.File?, onFile: (Attachment) -> Unit, extra: BubbleExtra) {
    var full by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) } // the menu of a long press
    var marking by remember { mutableStateOf(false) } // text can be marked with the finger only after "Mark text"
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    var pendingLink by remember { mutableStateOf<String?>(null) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    var drag by remember { mutableStateOf(0f) }
    val ctx = LocalContext.current
    val play = stringResource(if (reading) R.string.voice_stop_reading else R.string.voice_play)
    val markColor = MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.MARKIERUNG)
    val shape: androidx.compose.ui.graphics.Shape = if (mine) RoundedCornerShape(topStart = ThemaWerte.ECKE_BLASE.dp, topEnd = ThemaWerte.ECKE_BLASE.dp, bottomEnd = ThemaWerte.ECKE_BLASE_SPITZE.dp, bottomStart = ThemaWerte.ECKE_BLASE.dp) else RoundedCornerShape(ThemaWerte.ECKE_SCHLEIER.dp) // own: a calm bubble with a small fourth corner; others: no bubble, only the veil
    val (quote, body) = remember(item.text) { if (item.sender == Sender.ASSISTANT) null to item.text else splitQuote(item.text) }
    val me = stringResource(R.string.fs_c_me)
    val readable = item.attachment == null && item.text.isNotBlank()
    val caption = item.attachment?.caption.orEmpty() // the text that went with the picture
    val a11y = bubbleDescription(extra.who ?: me, time, item.text, item.attachment?.name?.let { if (caption.isBlank()) it else "$it. $caption" })
    val menuLabel = stringResource(R.string.fs_c_msg_menu); val replyLabel = stringResource(R.string.fs_c_msg_reply); val openLabel = stringResource(R.string.file_open)
    val actions = (if (caption.isNotBlank()) listOfNotNull(MsgAction.COPY, MsgAction.REPLY.takeIf { extra.canWrite }, MsgAction.FORWARD) else msgActions(if (item.attachment != null) item.attachment.name else item.text, item.attachment != null, extra.canWrite)) + listOfNotNull(MsgAction.PIN.takeIf { extra.onPin != null })
    Box(Modifier.fillMaxWidth()) {
    ReplyArrow(drag, Modifier.align(Alignment.CenterStart))
    Column(
        Modifier.fillMaxWidth().longPressWatch(item.id) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); menu = true }
            .pointerInput(item.id) { detectHorizontalDragGestures(onDragEnd = { if (replyArmed(drag)) onReply(); drag = 0f }, onDragCancel = { drag = 0f }) { _, dx -> val before = drag; drag = (drag + dx).coerceAtLeast(0f); if (crossedReply(before, drag)) haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.GestureThresholdActivate) } },
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (header != null) Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 2.dp).clearAndSetSemantics { }) { // the name is part of the description of the bubble
            ProfileAvatar(header.first.ifEmpty { "?" }, header.second, 24)
            Spacer(Modifier.width(6.dp))
            Text(header.first, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(if (mine) Modifier.padding(start = 40.dp, end = 12.dp) else Modifier, verticalAlignment = Alignment.CenterVertically) {
            Surface(
                color = if (mine) Hc.ownBubble.copy(alpha = LocalClockStrength.current.bubble) else textVeil(), // own: light accent; others: neutral; both let the background shine through a little
                shape = shape,
                modifier = (if (mine) Modifier.weight(1f, fill = false).widthIn(max = extra.maxWidth) else Modifier.weight(1f)).clearAndSetSemantics { // one sentence (who, when, what) instead of four stops; the actions are offered as actions
                    contentDescription = a11y
                    onLongClick(menuLabel) { menu = true; true }
                    customActions = listOfNotNull(
                        CustomAccessibilityAction(play) { onPlay(); true }.takeIf { readable },
                        CustomAccessibilityAction(replyLabel) { onReply(); true }.takeIf { extra.canWrite },
                        item.attachment?.let { att -> CustomAccessibilityAction(openLabel) { onFile(att); true } },
                    )
                },
            ) {
                Column(if (mine) Modifier.padding(start = 18.dp, end = 18.dp, top = 12.dp, bottom = 8.dp) else Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    if (!mine) AgentLine(if (header != null) null else extra.who, time, readable, reading, play, onPlay) // sender, time and the quiet speaker above the text
                    item.attachment?.let { att ->
                        if (att.fileId == null) Row(verticalAlignment = Alignment.CenterVertically) { HcIcon(Icons.Rounded.AttachFile, null, size = ICON_SMALL); Spacer(Modifier.width(4.dp)); Text(stringResource(R.string.chat_attachment, att.name), style = MaterialTheme.typography.labelLarge) } // a file in the instance's folder (old way)
                        else if (att.isImage) ImageThumb(att, thumb, onFile) // a picture of the channel: shown small in the bubble, a tap opens it
                        else FileCard(att, onFile)
                        if (caption.isNotBlank()) Text(caption, Modifier.padding(bottom = 2.dp).then(if (att.isImage && att.fileId != null) Modifier.widthIn(max = PICTURE_WIDTH) else Modifier), style = MaterialTheme.typography.bodyLarge)
                    }
                    quote?.let { q ->
                        Row(Modifier.padding(bottom = 4.dp).height(androidx.compose.foundation.layout.IntrinsicSize.Min).then(extra.onQuote?.let { go -> Modifier.clickable { go(q) } } ?: Modifier)) { // a tap on the quote goes to the message it quotes
                            Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                            Text(q, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    if (item.attachment == null) {
                        val shift = item.text.length - body.length // the quote at the start is not part of the shown text
                        val marked = marked?.let { (it.first - shift)..(it.last - shift) }?.takeIf { it.last >= 0 }?.let { it.first.coerceAtLeast(0)..it.last }
                        val shown = if (body.length > SHOWN_CHARS) body.take(SHOWN_CHARS) + "…" else body
                        val hitColor = MaterialTheme.colorScheme.tertiary.copy(alpha = ThemaWerte.SUCHTREFFER); val hitNow = MaterialTheme.colorScheme.tertiary.copy(alpha = ThemaWerte.SUCHTREFFER_AKTIV)
                        val styled = remember(shown, marked, markColor, extra.hits, extra.current, hitColor, hitNow) {
                            buildAnnotatedString {
                                val m = marked?.takeIf { it.first < shown.length }
                                if (m == null) append(shown) else {
                                    val a = m.first; val b = minOf(m.last + 1, shown.length)
                                    append(shown.substring(0, a)); withStyle(SpanStyle(background = markColor)) { append(shown.substring(a, b)) }; append(shown.substring(b))
                                }
                                for (h in shiftRanges(extra.hits, shift, shown.length)) addStyle(SpanStyle(background = if (h == extra.current?.let { shiftRanges(listOf(it), shift, shown.length).firstOrNull() }) hitNow else hitColor), h.first, h.last + 1) // hits of the chat search
                            }
                        }
                        // a tap on the text reads on from that sentence
                        if (marking && extra.markable) MarkableText(shown, MaterialTheme.typography.bodyLarge) // all of the text marked, the handles narrow it down, "Copy" takes the part
                        else if (item.sender == Sender.ASSISTANT) MaybeSelectable(marking) { MarkdownText(shown, marked ?: extra.current, onTapAt, { pendingLink = it }) } // the assistant writes markdown; what people type is shown as typed
                        else MaybeSelectable(marking) {
                            Text(
                                styled, style = MaterialTheme.typography.bodyLarge, onTextLayout = { layout = it },
                                modifier = Modifier.pointerInput(shown) { detectTapGestures { pos -> layout?.let { onTapAt(it.getOffsetForPosition(pos) + (item.text.length - body.length)) } } },
                            )
                        }
                        if (marking) TextButton(onClick = { marking = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_c_msg_mark_done)) }
                    }
                    if (body.length > SHOWN_CHARS) TextButton(onClick = { full = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_show_all, item.text.length)) }
                    if (mine && (time != null || ticks > 0 || readable)) Row(Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                        // read aloud: a small speaker in the line of the time (tap again to stop)
                        if (readable) Box(Modifier.size(28.dp).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onPlay).semantics { contentDescription = play }, contentAlignment = Alignment.Center) {
                            HcIcon(if (reading) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, null, tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ThemaWerte.NEBENTEXT), size = ICON_SMALL)
                        }
                        if (time != null) Text(time, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ThemaWerte.NEBENTEXT))
                        if (ticks > 0) { Spacer(Modifier.width(3.dp)); HcIcon(if (ticks >= 2) Icons.Rounded.DoneAll else Icons.Rounded.Done, stringResource(if (ticks >= 2) R.string.chat_ticks_answered else R.string.chat_ticks_sent), tint = if (ticks >= 2) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = ThemaWerte.NEBENTEXT), size = ICON_SMALL) }
                    }
                }
            }
        }
    }
    MessageMenu(menu, actions, { menu = false }, extra.pinned) { a ->
        menu = false
        when (a) {
            MsgAction.COPY -> ctx.getSystemService(android.content.ClipboardManager::class.java).setPrimaryClip(android.content.ClipData.newPlainText("chat", if (caption.isNotBlank()) caption else item.text))
            MsgAction.PIN -> extra.onPin?.invoke()
            MsgAction.REPLY -> onReply()
            MsgAction.FORWARD -> extra.onForward()
            MsgAction.READ_FROM -> onTapAt(0)
            MsgAction.MARK -> marking = true
        }
    }
    }
    if (full) FullTextDialog(item.text) { full = false }
    pendingLink?.let { url ->
        AlertDialog(
            onDismissRequest = { pendingLink = null },
            title = { Text(stringResource(R.string.md_open_link)) },
            text = { Column { Text(stringResource(R.string.md_open_link_text)); Text(url, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono) } },
            confirmButton = {
                TextButton(
                    onClick = { pendingLink = null; try { ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)).addCategory(android.content.Intent.CATEGORY_BROWSABLE)) } catch (_: android.content.ActivityNotFoundException) { } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.md_open)) }
            },
            dismissButton = { TextButton(onClick = { pendingLink = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/**
 * A picture in a bubble: fetched once (and kept on the phone), 240 dp wide. Its height comes from the shape the app remembers ([PictureShape], [PictureDims]), so that the list does not jump when the picture arrives; until then a grey plate keeps the room.
 * It reports where it is on the screen ([ViewerOrigins]): the viewer opens out of this place and closes back into it.
 */
@Composable
private fun ImageThumb(att: Attachment, load: suspend (Attachment) -> java.io.File?, onOpen: (Attachment) -> Unit) {
    val ctx = LocalContext.current
    // 0.9.5: a picture that is already in the shared picture memory is there in the first frame (no grey square, no flicker when the bubble comes back into view); one stat of the file, the folder is AppViewModel.chatFilesDir
    val first = remember(att.fileId, att.name) { att.fileId?.let { io.harnesscontrol.app.chat.chatFile(java.io.File(ctx.cacheDir, "chatfiles"), it, att.name) }?.takeIf { it.isFile }?.let { f -> MediaThumbs.cached(io.harnesscontrol.app.chat.chatThumbKey(f.path, f.lastModified(), 720))?.asImageBitmap() } }
    val bitmap by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(first, att.fileId) {
        value = load(att)?.let { f -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { decodeThumb(f, 720) } }
    }
    val b = bitmap
    val known = remember(att.fileId, att.name) { PictureDims.ratioOf(ctx, att.fileId, att.name) }
    val ratio = b?.let { PictureShape.ratio(it.width, it.height) } ?: known ?: PictureShape.DEFAULT_RATIO
    LaunchedEffect(b) { if (b != null) att.fileId?.let { PictureDims.put(ctx, PictureShape.idKey(it), b.width, b.height) } }
    androidx.compose.runtime.DisposableEffect(att.fileId) { onDispose { att.fileId?.let { ViewerOrigins.remove(it) } } }
    val shape = RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp)
    Box(
        Modifier.padding(bottom = 4.dp).width(PICTURE_WIDTH).aspectRatio(ratio).clip(shape)
            .onGloballyPositioned { c -> att.fileId?.let { ViewerOrigins.put(it, c.boundsInWindow()) } }
            .clickable { onOpen(att) }.semantics { contentDescription = att.name },
    ) {
        if (b != null) androidx.compose.foundation.Image(b, att.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        else Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.onSurface.copy(alpha = ThemaWerte.TOENUNG_08)), contentAlignment = Alignment.Center) { HcIcon(Icons.Rounded.Image, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** The width of a picture in a bubble; the text under it wraps at the same width, so the bubble is as wide as the picture. */
private val PICTURE_WIDTH = 240.dp

/** A file in a bubble: a card with its name and size; a tap offers open, share and save. */
@Composable
private fun FileCard(att: Attachment, onOpen: (Attachment) -> Unit) {
    Row(Modifier.padding(bottom = 4.dp).clip(RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp)).clickable { onOpen(att) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primary.copy(alpha = ThemaWerte.TOENUNG_18), CircleShape), contentAlignment = Alignment.Center) { HcIcon(Icons.Rounded.InsertDriveFile, null, tint = MaterialTheme.colorScheme.primary) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.widthIn(max = 220.dp)) {
            Text(att.name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sizeText(att.size), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** The picture of [f] with at most [maxPx] on its long side (the file is read twice: size first, then the reduced picture); null if it is not a picture. 0.9.5: kept in the shared picture memory (MediaThumbs, the budget of the media page), so a bubble that scrolls back in does not read the file again. */
private fun decodeThumb(f: java.io.File, maxPx: Int): androidx.compose.ui.graphics.ImageBitmap? {
    val key = io.harnesscontrol.app.chat.chatThumbKey(f.path, f.lastModified(), maxPx)
    MediaThumbs.cached(key)?.let { return it.asImageBitmap() }
    val o = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(f.path, o)
    if (o.outWidth <= 0) return null
    var sample = 1
    while (maxOf(o.outWidth, o.outHeight) / sample > maxPx) sample *= 2
    val bmp = android.graphics.BitmapFactory.decodeFile(f.path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    MediaThumbs.put(key, bmp)
    return bmp.asImageBitmap()
}

/** "Open with" for a file of the chat: the chooser of the system, without this app itself among the targets (it only reads its own backup files and invitations). */
internal fun openWithoutUs(ctx: android.content.Context, uri: android.net.Uri, mime: String): android.content.Intent =
    android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION), null)
        .putExtra(android.content.Intent.EXTRA_EXCLUDE_COMPONENTS, arrayOf(android.content.ComponentName(ctx, io.harnesscontrol.app.MainActivity::class.java)))
        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)

/** What can be done with a file of the chat: open it in another app, share it, save it where the user chooses. It is fetched first if it is not on the phone yet. */
@Composable
private fun FileDialog(vm: AppViewModel, ref: ChatRef, att: Attachment, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var progress by remember { mutableStateOf(0f) }
    val file by androidx.compose.runtime.produceState<java.io.File?>(null, att.fileId) { value = vm.fileOf(ref, att) { d, t -> if (t > 0) progress = d.toFloat() / t } }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(file) { if (file == null) { delay(8_000); if (file == null && progress == 0f) failed = true } }
    val mime = att.mime ?: "*/*"
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(mime)) { uri ->
        val f = file
        if (uri != null && f != null) { runCatching { ctx.contentResolver.openOutputStream(uri)?.use { o -> f.inputStream().use { it.copyTo(o) } } }; onClose() }
    }
    fun uriOf(f: java.io.File) = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    val apk = io.harnesscontrol.app.chat.ApkInstall.isApk(att.name, att.mime)
    var installOpen by remember { mutableStateOf(false) }
    if (installOpen) file?.let { ApkInstallDialog(it, att.name) { installOpen = false; onClose() } }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(att.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column {
                Text(sizeText(att.size) + (att.mime?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (file == null) { if (failed) Text(stringResource(R.string.file_unavailable), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) }
                else Column(Modifier.padding(top = 8.dp)) {
                    if (apk) TextButton(onClick = { installOpen = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { HcIcon(Icons.Rounded.Download, null); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.y_apk_install), Modifier.weight(1f)) }
                    else TextButton(onClick = { runCatching { ctx.startActivity(openWithoutUs(ctx, uriOf(file!!), mime)) }; onClose() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { HcIcon(Icons.Rounded.OpenInNew, null); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.file_open), Modifier.weight(1f)) }
                    TextButton(onClick = { val plan = ForwardPlan("", listOf(att)); ShareInbox.offer(Shared(null, listOf(uriOf(file!!)), toApp = { shareToOtherApp(ctx, plan, listOf(uriOf(file!!))) })); onClose() }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { HcIcon(Icons.Rounded.Share, null); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.file_share), Modifier.weight(1f)) }
                    TextButton(onClick = { save.launch(att.name) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { HcIcon(Icons.Rounded.Download, null); Spacer(Modifier.width(12.dp)); Text(stringResource(R.string.file_save), Modifier.weight(1f)) }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/** A hint of the app in the conversation, e.g. a refused file: small, centred, with its own words (not the service's). */
@Composable
private fun NoteHint(item: io.harnesscontrol.app.chat.NoteItem) {
    val text = stringResource(
        when (io.harnesscontrol.app.chat.refusedWhy(item.code, item.reason)) {
            io.harnesscontrol.app.chat.RefusedWhy.SECRET -> R.string.chat_not_sent_file_refused
            io.harnesscontrol.app.chat.RefusedWhy.OUTSIDE -> R.string.refused_outside
            io.harnesscontrol.app.chat.RefusedWhy.SERVICE -> R.string.refused_service
            io.harnesscontrol.app.chat.RefusedWhy.MISSING -> R.string.refused_missing
            io.harnesscontrol.app.chat.RefusedWhy.NOT_ABSOLUTE -> R.string.refused_not_absolute
            io.harnesscontrol.app.chat.RefusedWhy.NOT_REGULAR -> R.string.refused_not_regular
            io.harnesscontrol.app.chat.RefusedWhy.HARDLINK -> R.string.refused_hardlink
            io.harnesscontrol.app.chat.RefusedWhy.EMPTY -> R.string.chat_not_sent_empty
            io.harnesscontrol.app.chat.RefusedWhy.TOO_LARGE -> R.string.chat_not_sent_too_large
            io.harnesscontrol.app.chat.RefusedWhy.CHANGED -> R.string.refused_changed
            io.harnesscontrol.app.chat.RefusedWhy.SCAN_TIMEOUT -> R.string.refused_scan_timeout
            io.harnesscontrol.app.chat.RefusedWhy.UNREADABLE -> R.string.refused_unreadable
            io.harnesscontrol.app.chat.RefusedWhy.WORKDIR_SECRET, io.harnesscontrol.app.chat.RefusedWhy.WORKDIR -> R.string.chat_not_sent_workdir
            io.harnesscontrol.app.chat.RefusedWhy.WORKDIR_SERVICE -> R.string.refused_workdir_service
            io.harnesscontrol.app.chat.RefusedWhy.QUOTA -> R.string.chat_not_sent_quota
            io.harnesscontrol.app.chat.RefusedWhy.FILE -> R.string.refused_file
        },
    )
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Surface(color = MaterialTheme.colorScheme.errorContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.widthIn(max = 320.dp)) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.Top) {
                HcIcon(Icons.Rounded.Info, null, tint = MaterialTheme.colorScheme.onErrorContainer, size = ICON_SMALL, modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.width(8.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
            }
        }
    }
}

/** A very long text in pieces, so that nothing has to lay out 200 000 characters at once. */
@Composable
private fun FullTextDialog(text: String, onClose: () -> Unit) {
    val parts = remember(text) { text.chunked(2_000) }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
        text = {
            SelectionContainer {
                LazyColumn(Modifier.heightIn(max = 420.dp)) { items(parts.size) { Text(parts[it], style = MaterialTheme.typography.bodyMedium) } }
            }
        },
    )
}

@Composable
private fun FilesDialog(vm: AppViewModel, ref: ChatRef, chat: ServerChat, onClose: () -> Unit) {
    var files by remember { mutableStateOf<List<RemoteFile>?>(null) }
    var folder by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<RemoteFile?>(null) }
    LaunchedEffect(ref) {
        folder = runCatching { chat.folder(ref.session) }.getOrNull()
        files = runCatching { chat.files(ref.session) }.getOrDefault(emptyList())
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val f = pending
        if (uri != null && f != null && folder != null) { vm.downloadFile(ref, folder + "/" + f.name, f.name, uri); onClose() }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.chat_files_title, ref.session)) },
        text = {
            Column {
                folder?.let { Text(stringResource(R.string.chat_files_folder, it), style = MaterialTheme.typography.bodySmall) }
                val list = files
                if (list != null && list.isEmpty()) Text(stringResource(R.string.chat_files_empty), Modifier.padding(top = 8.dp))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(list.orEmpty().filter { !it.isDir }, key = { it.name }) { f ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(f.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(sizeText(f.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            TextButton(onClick = { pending = f; save.launch(f.name) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.chat_file_save)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

internal fun sizeText(n: Long): String = when {
    n >= 1L shl 30 -> "%.1f GB".format(n / 1073741824.0)
    n >= 1L shl 20 -> "%.1f MB".format(n / 1048576.0)
    n >= 1L shl 10 -> "%.0f KB".format(n / 1024.0)
    else -> "$n B"
}

// ---------------------------------------------------------------------------------------------------------------------------------------- cards

/** One button under a message: flat, rounded, tinted, as wide as the message. */
@Composable
private fun InlineButton(label: String, enabled: Boolean, modifier: Modifier = Modifier, strong: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    // look "Ruhe": the action is a full gold pill (dark text on gold), everything else is a pill with a line round it; opaque, the background must not shine through
    val shape = RoundedCornerShape(ThemaWerte.ECKE_KNOPF.dp)
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val textColor = if (strong && enabled) Hc.onGold else if (enabled) MaterialTheme.colorScheme.onSurface else Hc.text3.copy(alpha = ThemaWerte.GESPERRT_TEXT)
    Surface(
        color = if (strong) (if (enabled) Hc.gold else MaterialTheme.colorScheme.surfaceVariant) else Color.Transparent, shape = shape,
        border = if (strong) null else BorderStroke(1.dp, if (enabled) Hc.line2 else Hc.line),
        modifier = modifier.heightIn(min = 52.dp).drueckt(src).clip(shape).clickable(interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            if (icon != null) { HcIcon(icon, null, tint = if (strong && enabled) Hc.onGold else Hc.text2); Spacer(Modifier.width(10.dp)) }
            Text(label, color = textColor, style = MaterialTheme.typography.labelLarge, maxLines = 3, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}

/** A line of a multiple choice: a square tick box (gold when ticked) and the text; the whole row is the target (52 dp high). */
@Composable
private fun OptionRow(label: String, checked: Boolean, enabled: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).toggleable(value = checked, enabled = enabled, role = androidx.compose.ui.semantics.Role.Checkbox, onValueChange = { onToggle() }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HcCheckBox(checked)
        Spacer(Modifier.width(16.dp))
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (checked) androidx.compose.ui.text.font.FontWeight.Medium else androidx.compose.ui.text.font.FontWeight.Normal))
    }
}

/** The small capital line above the title of a card: a question (a question mark, grey) or an approval (a lock, gold). Display-only cards (limit, model) say nothing. */
@Composable
private fun CardKicker(permission: Boolean, multi: Boolean, displayOnly: Boolean) {
    if (displayOnly) return
    val color = if (permission) Hc.gold else Hc.text3
    Row(verticalAlignment = Alignment.CenterVertically) {
        HcIcon(if (permission) Icons.Rounded.Lock else Icons.Rounded.HelpOutline, null, tint = color, size = ICON_SMALL)
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(if (permission) R.string.card_kicker_permission else if (multi) R.string.card_kicker_multi else R.string.card_kicker_question).uppercase(),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold, letterSpacing = androidx.compose.ui.unit.TextUnit(0.14f, androidx.compose.ui.unit.TextUnitType.Em)), color = color,
        )
    }
}

/**
 * A question of the assistant: the question in a bubble, the answers as buttons right under it (yes/no side by side,
 * lettered choices one per line, ticks plus Send for several); a field for an own answer if the card takes one. The cards that show the assistant's own state
 * (limit, model, login) only show it and have one button that opens the terminal: nothing is ever answered for them from here.
 */
@Composable
fun CardView(item: CardItem, problem: CardProblem?, enabled: Boolean, onTerminal: () -> Unit, share: CardShare? = null, onAnswer: (CardDraft.Answer) -> Unit) {
    val card = item.card
    var shareMenu by remember(card.id) { mutableStateOf(false) } // a long press on the card opens the menu of a message (copy, forward, reply)
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val draft = remember(card.id) { CardDraft(card) }
    var ticked by remember(card.id) { mutableStateOf(draft.ticked) }
    var ownOpen by remember(card.id) { mutableStateOf(false) }
    var own by remember(card.id) { mutableStateOf("") }
    val res = item.resolution
    val view = displayOnly(card)
    // a swipe on an open yes/no card: right = yes, left = no; it is only sent after 3 seconds, and "Undo" in between takes it back
    var swipe by remember(card.id) { mutableStateOf<Boolean?>(null) }
    var drag by remember(card.id) { mutableStateOf(0f) }
    val swipeable = res == null && !view && enabled && layoutOf(card) == CardLayout.YES_NO
    val permission = layoutOf(card) == CardLayout.YES_NO && card.options.any { io.harnesscontrol.app.chat.ApprovalWords.isAllow(card, it) } // look "Ruhe": the permission card has a gold lock and a gold edge
    val cardShape = RoundedCornerShape(ThemaWerte.ECKE_KARTE.dp)
    val edge = if (permission) Hc.goldEdge else Hc.line
    val ground = MaterialTheme.colorScheme.surfaceContainerLow // s1
    var swipeRefused by remember(card.id) { mutableStateOf(false) }
    LaunchedEffect(swipe) {
        val yes = swipe ?: return@LaunchedEffect
        delay(SWIPE_UNDO_MS)
        val o = io.harnesscontrol.app.chat.SwipeAnswer.optionFor(card, yes)
        swipe = null
        if (o != null) onAnswer(draft.pick(o.id))
    }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp).clip(cardShape).background(ground).border(BorderStroke(1.dp, edge), cardShape).then(if (swipeable) Modifier.pointerInput(card.id) { detectHorizontalDragGestures(onDragEnd = { if (drag > SWIPE_PX) { if (io.harnesscontrol.app.chat.SwipeAnswer.refusedAsDangerous(card, true)) swipeRefused = true else swipe = true } else if (drag < -SWIPE_PX) swipe = false; drag = 0f }, onDragCancel = { drag = 0f }) { _, dx -> drag += dx } } else Modifier).padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 20.dp),
        horizontalAlignment = Alignment.Start, verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(color = Color.Transparent, shape = androidx.compose.ui.graphics.RectangleShape, modifier = Modifier.fillMaxWidth().then(if (share != null) Modifier.longPressWatch(card.id) { haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress); shareMenu = true } else Modifier).then(if (io.harnesscontrol.app.chat.waitsInTerminal(card) && res == null) Modifier.clickable(onClick = onTerminal) else Modifier)) { // a tap on the limit card opens the terminal
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CardKicker(permission, layoutOf(card) == CardLayout.MULTI, view)
                if (card.secret != null) Text(stringResource(R.string.secret_ask_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (card.kind == "first_start") Text(stringResource(R.string.first_start_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (card.fromTerminal) Text(stringResource(R.string.card_from_terminal), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(if (io.harnesscontrol.app.chat.waitsInTerminal(card)) stringResource(R.string.card_limit_title) else io.harnesscontrol.app.chat.ApprovalWords.toolOf(card)?.let { stringResource(R.string.card_allow_tool, it) } ?: card.title, style = MaterialTheme.typography.headlineSmall)
                if (io.harnesscontrol.app.chat.ApprovalWords.readableContext(card).isNotEmpty()) Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(ThemaWerte.ECKE_CODE.dp), border = BorderStroke(1.dp, Hc.line), modifier = Modifier.fillMaxWidth()) {
                    SelectionContainer { Text(io.harnesscontrol.app.chat.ApprovalWords.readableContext(card).joinToString("\n"), Modifier.padding(14.dp), style = MaterialTheme.typography.bodySmall.copy(fontSize = 16.sp, lineHeight = 24.sp), fontFamily = HcMono, maxLines = 10, overflow = TextOverflow.Ellipsis) }
                }
                if (view) {
                    card.options.forEach { Text(it.label, style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono) }
                    Text(stringResource(R.string.card_display_only), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (res != null) {
                    (res.selected.mapNotNull { id -> io.harnesscontrol.app.chat.ApprovalWords.choiceOf(card, id)?.let { if (it) stringResource(R.string.card_allowed) else stringResource(R.string.card_denied) } ?: card.options.firstOrNull { o -> o.id == id }?.label } + listOfNotNull(res.custom)).forEach { Row(verticalAlignment = Alignment.CenterVertically) { HcIcon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary, size = ICON_SMALL); Spacer(Modifier.width(6.dp)); Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.primary) } }
                    Text(
                        stringResource(
                            when (res.by) {
                                "app" -> R.string.card_answered_app
                                "terminal" -> R.string.card_answered_terminal
                                "timeout" -> R.string.card_answered_timeout
                                else -> R.string.card_answered_unknown
                            },
                        ),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        if (share != null) MessageMenu(shareMenu, msgActions(share.text, false, share.canWrite).filter { it == MsgAction.COPY || it == MsgAction.REPLY || it == MsgAction.FORWARD }, { shareMenu = false }) { a ->
            shareMenu = false
            when (a) { MsgAction.COPY -> share.onCopy(); MsgAction.REPLY -> share.onReply(); MsgAction.FORWARD -> share.onForward(); else -> Unit }
        }
        swipe?.let { yes ->
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(if (yes) R.string.e_swipe_allow else R.string.e_swipe_deny), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextButton(onClick = { swipe = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_swipe_undo)) }
                }
            }
        }
        if (swipeRefused && res == null) Text(stringResource(R.string.y_swipe_dangerous), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        if (view && res == null) Column(Modifier.fillMaxWidth()) { InlineButton(stringResource(R.string.card_open_terminal), true, Modifier.fillMaxWidth(), onClick = onTerminal) }
        else if (res == null) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            when (layoutOf(card)) {
                CardLayout.YES_NO -> Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    card.options.forEach { o -> InlineButton(if (io.harnesscontrol.app.chat.ApprovalWords.isAllow(card, o)) stringResource(R.string.card_allow) else if (io.harnesscontrol.app.chat.ApprovalWords.isDeny(card, o)) stringResource(R.string.card_deny) else o.label, enabled, Modifier.weight(1f), strong = o.role == OptionRole.ALLOW) { onAnswer(draft.pick(o.id)) } }
                }
                CardLayout.CHOICES -> card.options.forEachIndexed { i, o -> InlineButton(letterOf(i) + "   " + o.label, enabled, Modifier.fillMaxWidth()) { onAnswer(draft.pick(o.id)) } }
                CardLayout.MULTI -> {
                    Column { card.options.forEachIndexed { i, o ->
                        if (i > 0) androidx.compose.material3.HorizontalDivider(color = Hc.line)
                        OptionRow(o.label, o.id in ticked, enabled) { draft.toggle(o.id); ticked = draft.ticked }
                    } }
                    InlineButton(stringResource(R.string.card_send), enabled && ticked.isNotEmpty(), Modifier.fillMaxWidth(), strong = true, icon = Icons.Rounded.ArrowUpward) { draft.send()?.let(onAnswer) }
                }
            }
            if (card.allowCustom) {
                InlineButton(stringResource(R.string.card_own_answer), true, Modifier.fillMaxWidth(), icon = Icons.Rounded.Edit) { ownOpen = !ownOpen }
                if (ownOpen) {
                    OutlinedTextField(own, { own = it; draft.custom = it }, modifier = Modifier.fillMaxWidth(), maxLines = 4, shape = RoundedCornerShape(ThemaWerte.ECKE_FELD.dp))
                    InlineButton(stringResource(R.string.card_send), enabled && own.isNotBlank(), Modifier.fillMaxWidth(), strong = true, icon = Icons.Rounded.ArrowUpward) { draft.send()?.let(onAnswer) }
                }
            }
            if (problem != null) Text(
                stringResource(
                    when (problem) {
                        CardProblem.MENU_CHANGED -> R.string.card_problem_menu_changed
                        CardProblem.ALREADY_ANSWERED -> R.string.card_problem_answered
                        CardProblem.NO_OWN_ANSWER -> R.string.card_problem_no_own
                        CardProblem.OFFLINE -> R.string.card_problem_offline
                        CardProblem.TERMINAL_ONLY -> R.string.card_problem_terminal_only
                        CardProblem.OTHER -> R.string.card_problem_other
                    },
                ),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------------------------------- sending, waiting, slash commands, forwarding

/** The answers of these commands only show on the screen of the session; the chat reads the screen and shows it as a card. */
private val SLASH_LOOK = setOf("cost", "usage", "status", "context", "stats")

/** A command run for its screen answer: [text] is null while it is read. */
private class SlashLook(val command: String, val text: String?)

/** A tool under the input field as in the draft: the symbol and its word in the second text grade (look "Ruhe"), 48 dp high. */
@Composable
private fun ToolLabel(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        HcIcon(icon, null, tint = Hc.text2); Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelMedium, color = Hc.text2)
    }
}

/**
 * The round button on the right of the input line. Like a filled icon button, and a long press does something of its own where [onLongClick] is given
 * (stop the assistant and send what is typed instead); [onLongClickLabel] is what a screen reader says for it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatActionButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)?, onLongClickLabel: String) {
    val bg = if (enabled) Hc.gold else Hc.field
    val fg = if (enabled) Hc.onGold else Hc.text3.copy(alpha = ThemaWerte.GESPERRT_TEXT)
    val src = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier.size(48.dp).drueckt(src).clip(CircleShape).background(bg)
            .combinedClickable(interactionSource = src, indication = androidx.compose.foundation.LocalIndication.current, enabled = enabled, role = androidx.compose.ui.semantics.Role.Button, onClickLabel = description, onLongClick = onLongClick, onLongClickLabel = if (onLongClick != null) onLongClickLabel else null, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { HcIcon(icon, null, tint = fg) }
}

/** What waits to be sent: one line per message with the reason ("waits for the connection" / "is sent as soon as free"); a refused one says why and can be tried again, moved back into the field, or deleted. */
@Composable
private fun OutboxStrip(list: List<Queued>, refused: Map<String, String>, online: Boolean, onRemove: (String) -> Unit, onRetry: (String) -> Unit, onToText: (Queued) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp)) {
            list.forEach { q ->
                val why = refused[q.id]
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.heightIn(min = 48.dp)) {
                    HcIcon(Icons.Rounded.Schedule, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, size = ICON_SMALL)
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.text.trim().lines().firstOrNull { it.isNotBlank() }.orEmpty(), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (why != null) stringResource(R.string.e_wait_refused, failText(why)) else if (q.wait == Wait.SCHEDULED) stringResource(R.string.c092_sched_at, scheduleLabel(q.due)) else stringResource(if (q.wait == Wait.OFFLINE) (if (online) R.string.e_wait_sending else R.string.e_wait_offline) else R.string.e_wait_busy),
                            style = MaterialTheme.typography.labelSmall, color = if (why != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                    if (why != null) TextButton(onClick = { onRetry(q.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) }
                    else TextButton(onClick = { onToText(q) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_wait_edit)) }
                    HcIconButton(Icons.Rounded.Close, stringResource(R.string.e_wait_delete), { onRemove(q.id) })
                }
            }
        }
    }
}

/** The commands that start with what is typed after the slash; a tap puts the name into the field. */
/** The chips of the slash commands under the field while the text starts with "/". It reads the text itself, here and not in the chat screen, so that a letter composes only this (0.9.5, Tippen). */
@Composable
private fun SlashChipsFor(state: TextFieldState, list: List<SlashCommand>, onPick: (SlashCommand) -> Unit) {
    if (state.text.startsWith("/")) SlashChips(Slash.suggest(list, state.text.toString()), onPick)
}

@Composable
private fun SlashChips(list: List<SlashCommand>, onPick: (SlashCommand) -> Unit) {
    if (list.isEmpty()) return
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        list.forEach { c ->
            androidx.compose.material3.AssistChip(
                onClick = { onPick(c) }, label = { Text("/" + c.name, maxLines = 1, style = MaterialTheme.typography.labelLarge) }, modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(ThemaWerte.ECKE_GROSS.dp), colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = ThemaWerte.SCHEIBE_DICHT)),
            )
        }
    }
}

/**
 * The command bar: every slash command of the tool of this instance (and the commands and skills the session has of its own), searchable; a tap runs it. `/model` asks for the
 * model first, a command that takes a word asks for it; the rest is typed into the session at once. The list is not hard-wired to one tool: it comes from [Slash.builtIn] by tool.
 */
@Composable
private fun SlashSheet(list: List<SlashCommand>, tool: String, onClose: () -> Unit, onRun: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    var arg by remember { mutableStateOf<SlashCommand?>(null) }
    var word by remember { mutableStateOf("") }
    val models = Slash.models(tool)
    val shown = list.filter { query.isBlank() || query.trim().removePrefix("/").lowercase() in it.name.lowercase() }
    val a = arg
    if (a != null) {
        AlertDialog(
            onDismissRequest = { arg = null },
            title = { Text("/" + a.name) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (a.name == "model" && models.isNotEmpty()) {
                        Text(stringResource(R.string.e_slash_model), style = MaterialTheme.typography.bodyMedium)
                        models.forEach { m -> TextButton(onClick = { onRun("/model " + (if (m == "default") "default" else m)) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(m, Modifier.weight(1f)) } }
                        TextButton(onClick = { onRun("/model") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.e_slash_model_menu), Modifier.weight(1f)) }
                    } else {
                        OutlinedTextField(word, { word = it.replace("\n", " ") }, singleLine = true, label = { Text(stringResource(R.string.e_slash_arg)) }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = { if (!(a.name == "model" && models.isNotEmpty())) TextButton(onClick = { onRun("/" + a.name + if (word.isBlank()) "" else " " + word.trim()) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_slash_run)) } },
            dismissButton = { TextButton(onClick = { arg = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.e_slash_title)) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(stringResource(R.string.chats_search)) }, modifier = Modifier.fillMaxWidth())
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(shown, key = { it.name }) { c ->
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { if (c.takesArg) { word = ""; arg = c } else onRun("/" + c.name) }, verticalAlignment = Alignment.CenterVertically) {
                            Text("/" + c.name, Modifier.weight(1f), fontFamily = HcMono, style = MaterialTheme.typography.bodyLarge)
                            if (c.custom) Text(stringResource(R.string.e_slash_own), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            else if (c.takesArg) Text("…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/** The answer of /cost, /usage and the like as a card: what the session's screen shows, read once. */
@Composable
private fun SlashLookDialog(l: SlashLook, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(l.command) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (l.text == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else SelectionContainer { Text(l.text.ifBlank { stringResource(R.string.e_slash_nothing) }, fontFamily = HcMono, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/** The terminal inside the chat: the last lines of the session's screen, renewed every few seconds while it is shown; off from the factory, the menu of the chat switches it on. */
@Composable
private fun TerminalPeek(chat: ServerChat, session: String, online: Boolean, onOpen: () -> Unit) {
    var screen by remember { mutableStateOf("") }
    LaunchedEffect(session, online) {
        while (online) {
            screen = Slash.screenTail(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { chat.sessionService().run(Slash.peekCommand(io.harnesscontrol.app.sessions.HC_SOCKET, "hc-$session")).orEmpty() }, 12)
            delay(2_500)
        }
    }
    Surface(color = Color(ThemaWerte.TERMINAL_GRUND), shape = RoundedCornerShape(ThemaWerte.ECKE_CHIP.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Column(Modifier.padding(8.dp)) {
            Text(screen.ifBlank { "…" }, color = Color(ThemaWerte.TERMINAL_TEXT), fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall, maxLines = 12, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().semantics { contentDescription = screen })
            TextButton(onClick = onOpen, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_term_open), color = Color(ThemaWerte.TERMINAL_LINK)) }
        }
    }
}

/** The bar while messages are being picked: how many, copy, share, leave. */
@Composable
private fun SelectBar(count: Int, onCopy: () -> Unit, onShare: () -> Unit, onClose: () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.e_selected, count), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            HcIconButton(Icons.Rounded.ContentCopy, stringResource(R.string.e_select_copy), onCopy, enabled = count > 0, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            HcIconButton(Icons.Rounded.Share, stringResource(R.string.e_select_share), onShare, enabled = count > 0, tint = MaterialTheme.colorScheme.onPrimaryContainer)
            HcIconButton(Icons.Rounded.Close, stringResource(R.string.close), onClose, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}

/** Forwards the selected messages: opens the choice of chats (several can be chosen, pictures have the preview); "other app" is offered there too (ShareTarget.kt). */
private suspend fun shareOut(ctx: android.content.Context, vm: AppViewModel, ref: ChatRef, plan: ForwardPlan) = forwardInApp(ctx, vm, ref, plan)
