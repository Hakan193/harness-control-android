package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.sessions.DetectedSession
import io.harnesscontrol.app.sessions.initialOptions

@Composable
private fun ageText(s: Long?): String = when {
    s == null -> "?"
    s < 3600 -> stringResource(R.string.sessions_age_min, (s / 60).toInt())
    s < 86400 -> stringResource(R.string.sessions_age_hour, (s / 3600).toInt(), (s % 3600 / 60).toInt())
    else -> stringResource(R.string.sessions_age_day, (s / 86400).toInt(), (s % 86400 / 3600).toInt())
}

/** The assistants that run on one server (tmux sessions of all sockets, and processes outside tmux): which one, where, since when, and whether the chat sees it. */
@Composable
fun SessionsScreen(vm: AppViewModel, serverId: String, onHelp: () -> Unit) {
    BackHandler { vm.screen = Screen.Chats }
    val server = vm.server(serverId)
    LaunchedEffect(serverId) { vm.refreshSessions(serverId) }
    val list = vm.detected[serverId]
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Chats })
            Text(stringResource(R.string.sessions_title, server?.name.orEmpty()), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            OutlinedButton(onClick = { vm.refreshSessions(serverId) }, enabled = !vm.detecting, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_refresh)) }
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        Button(onClick = { vm.loadNewSession(serverId); vm.screen = Screen.NewSession(serverId) }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.sessions_new)) }
        vm.sessionNote?.let { n ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(n), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { vm.sessionNote = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) }
            }
        }
        ResourceCard(vm.resources[serverId], vm.fiveHour[serverId], vm.health[serverId])
        if (list == null) Text(stringResource(R.string.newsession_loading), style = MaterialTheme.typography.bodyMedium)
        else if (list.isEmpty()) Text(stringResource(R.string.sessions_empty), style = MaterialTheme.typography.bodyMedium)
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list.orEmpty(), key = { it.pid }) { s -> SessionCard(vm, serverId, s) }
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(vm: AppViewModel, serverId: String, s: DetectedSession) {
    val attached = vm.isAttached(serverId, s)
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(s.harness.label, style = MaterialTheme.typography.titleMedium)
            Text(s.folder ?: stringResource(R.string.sessions_folder_unknown), style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.sessions_since, ageText(s.ageSeconds)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                if (s.tmux != null) stringResource(R.string.sessions_in_tmux, s.tmux.socket, s.tmux.session) else stringResource(R.string.sessions_not_tmux),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val (line, exact) = io.harnesscontrol.app.overview.lineState(s.tmux?.session?.removePrefix("hc-")?.let { ChatHub.chats[serverId]?.state?.instances?.get(it) }, io.harnesscontrol.app.overview.stateOf(vm.states[serverId].orEmpty(), s.tmux))
            StateLine(line, estimated = !exact)
            Text(stringResource(if (attached) R.string.sessions_chat_yes else R.string.sessions_chat_no), style = MaterialTheme.typography.bodySmall, color = if (attached) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            // "Chat" always opens the chat, never the terminal. A session without chat gets a clear hint and "start new with chat" instead.
            val hasChat = attached && (s.harness.id != "claude" || vm.hasChannel(serverId, s))
            if (!hasChat) Text(stringResource(R.string.sessions_no_channel), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            var confirm by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (hasChat) Button(onClick = { vm.openSessionChat(serverId, s) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_chat_open)) }
                else Button(onClick = { confirm = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_restart_chat)) }
                if (s.tmux != null) OutlinedButton(onClick = { vm.openSessionTerminal(serverId, s.tmux.socket, s.tmux.session) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_terminal)) }
                if (s.folder != null) OutlinedButton(onClick = { vm.openChanges(serverId, s.folder) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.changes_button)) }
            }
            if (confirm) AlertDialog(
                onDismissRequest = { confirm = false },
                title = { Text(stringResource(R.string.sessions_restart_title)) },
                text = { Text(stringResource(R.string.sessions_restart_text)) },
                confirmButton = { Button(onClick = { confirm = false; vm.attachToChat(serverId, s) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_restart_chat)) } },
                dismissButton = { TextButton(onClick = { confirm = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
            )
        }
    }
}

/** The folder of a new session; "Start" opens the start dialog (agent, bypass, Code Mode, continue, model, effort, free fields), which starts it and opens its chat. */
@Composable
fun NewSessionScreen(vm: AppViewModel, serverId: String, onHelp: () -> Unit) {
    BackHandler { vm.screen = Screen.Sessions(serverId) }
    val st = vm.newSession
    var folder by remember { mutableStateOf("") }
    var browse by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    val installed = st?.installed
    val available = startableProfiles(installed)
    LaunchedEffect(st?.home) { if (folder.isEmpty()) io.harnesscontrol.app.sessions.startFolder(vm.botFolder(serverId), st?.home)?.let { folder = it } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(12.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Sessions(serverId) })
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        Text(stringResource(R.string.newsession_title), style = MaterialTheme.typography.headlineLarge)
        if (installed == null) Text(stringResource(R.string.newsession_loading))
        else {
            OutlinedTextField(folder, { folder = it }, label = { Text(stringResource(R.string.newsession_folder)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { browse = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.newsession_choose_folder)) }
                val bot = vm.botFolderTick.let { vm.botFolder(serverId) }
                if (bot != null && bot == folder.trim()) TextButton(onClick = { vm.setBotFolder(serverId, null) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.newsession_bot_folder_clear)) }
                else TextButton(onClick = { vm.setBotFolder(serverId, folder.trim()) }, enabled = folder.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.newsession_bot_folder)) }
            }
            vm.botFolderTick.let { vm.botFolder(serverId) }?.let { Text(stringResource(R.string.newsession_bot_folder_set, it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            Button(onClick = { vm.newSession?.problem = null; dialog = true }, enabled = folder.isNotBlank() && st.starting == false, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.newsession_start)) }
        }
    }
    if (dialog && st != null) StartDialog(
        title = R.string.sd_title, confirm = R.string.sd_start, harnesses = available, first = available.first(),
        optionsFor = { p -> initialOptions(p, vm.startPrefs.last(serverId, p.id), owner = vm.server(serverId)?.bypassAuto ?: false) },
        nameFor = { p -> vm.suggestName(p, folder) }, problem = st.problem, busy = st.starting,
        onStart = { p, o, n -> vm.startSession(serverId, p, folder.trim(), o, n) },
        onDismiss = { dialog = false },
        extra = { p, o, set -> ResumeSection(vm, serverId, folder.trim(), p, o, set) },
    )
    if (browse) FolderDialog(vm, serverId, folder.ifBlank { st?.home.orEmpty() }, onDismiss = { browse = false }) { folder = it; browse = false }
}

/** Folders of the server, one level at a time, over the file channel. [start] is where it opens. */
@Composable
private fun FolderDialog(vm: AppViewModel, serverId: String, start: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var path by remember { mutableStateOf(start.ifBlank { "/" }) }
    var dirs by remember { mutableStateOf<List<String>?>(null) }
    var noFiles by remember { mutableStateOf(false) }
    LaunchedEffect(path) { val l = runCatching { vm.listFolders(serverId, path) }.getOrNull(); dirs = l.orEmpty(); noFiles = l == null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.newsession_choose_folder)) },
        text = {
            Column {
                Text(path, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (noFiles) Text(stringResource(R.string.newsession_folder_nofiles), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    if (path != "/") item { TextButton(onClick = { path = path.trimEnd('/').substringBeforeLast('/').ifEmpty { "/" } }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("‹ " + stringResource(R.string.newsession_folder_up), Modifier.weight(1f)) } }
                    items(dirs.orEmpty(), key = { it }) { d -> TextButton(onClick = { path = path.trimEnd('/') + "/" + d }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(d, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
            }
        },
        confirmButton = { Button(onClick = { onPick(path) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.newsession_folder_use)) } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}
