package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.changes.ChangeKind
import io.harnesscontrol.app.changes.FileChange
import io.harnesscontrol.app.changes.LineKind
import io.harnesscontrol.app.changes.lineKind
import io.harnesscontrol.app.overview.FiveHour
import io.harnesscontrol.app.overview.Resources
import io.harnesscontrol.app.overview.STATUSLINE_SCRIPT
import io.harnesscontrol.app.overview.SessionState
import java.text.DateFormat
import java.util.Date

private fun gb(kb: Long) = "%.1f GB".format(kb / 1048576.0)

/** Disk, memory and load of the server, and the 5-hour limit if (and only if) the documented way to read it is set up. */
@Composable
fun ResourceCard(r: Resources?, limit: FiveHour?, health: io.harnesscontrol.app.overview.Health? = null) {
    var how by remember { mutableStateOf(false) }
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (r == null) Text(stringResource(R.string.overview_none), style = MaterialTheme.typography.bodyMedium)
            else {
                Meter(stringResource(R.string.overview_disk), r.diskPercent / 100f, stringResource(R.string.overview_disk_text, gb(r.diskUsedKb), gb(r.diskTotalKb), r.diskPercent))
                Meter(stringResource(R.string.overview_memory), r.memUsedPercent / 100f, stringResource(R.string.overview_memory_text, gb(r.memTotalKb - r.memAvailKb), gb(r.memTotalKb), r.memUsedPercent))
                Meter(stringResource(R.string.overview_load), (r.loadPerCpu.toFloat()).coerceIn(0f, 1f), stringResource(R.string.overview_load_text, "%.2f".format(r.load1), "%.2f".format(r.load5), "%.2f".format(r.load15), r.cpus))
            }
            health?.let { h ->
                if (h.service != null) Text(stringResource(R.string.y_health_service, h.service), style = MaterialTheme.typography.bodyMedium, color = if (h.serviceOk) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                if (h.dockerRestarting != null || h.dockerFailed != null) Text(
                    if (h.dockerOk) stringResource(R.string.y_health_docker_ok) else stringResource(R.string.y_health_docker_bad, h.dockerRestarting ?: 0, h.dockerFailed ?: 0),
                    style = MaterialTheme.typography.bodyMedium, color = if (h.dockerOk) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
                )
            }
            if (limit != null) Meter(stringResource(R.string.overview_limit), (limit.usedPercent / 100).toFloat(), stringResource(R.string.overview_limit_text, limit.usedPercent.toInt(), io.harnesscontrol.app.core.TimeFormat.hm(limit.resetsAt * 1000)))
            else Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.overview_limit) + ": " + stringResource(R.string.overview_limit_na), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { how = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.overview_limit_how_button)) }
            }
        }
    }
    if (how) AlertDialog(
        onDismissRequest = { how = false },
        title = { Text(stringResource(R.string.overview_limit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.overview_limit_how), style = MaterialTheme.typography.bodyMedium)
                SelectionContainer { Text(STATUSLINE_SCRIPT, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono) }
            }
        },
        confirmButton = { TextButton(onClick = { how = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Meter(label: String, fraction: Float, text: String) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LinearProgressIndicator(progress = { fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
    }
}

/** "working / waiting for you / done", always marked as a guess. */
@Composable
fun StateLine(s: SessionState?, estimated: Boolean = true) {
    val text = when (s) {
        SessionState.WORKING -> R.string.state_working
        SessionState.WAITING -> R.string.state_waiting
        SessionState.DONE -> R.string.state_done
        else -> R.string.state_unknown
    }
    Text(if (estimated) stringResource(R.string.state_estimated, stringResource(text)) else stringResource(text), style = MaterialTheme.typography.bodySmall, color = if (s == SessionState.WAITING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
}

private fun diffText(text: String, add: Color, remove: Color, hunk: Color, meta: Color): AnnotatedString = buildAnnotatedString {
    for (l in text.lines()) {
        val c = when (lineKind(l)) { LineKind.ADD -> add; LineKind.REMOVE -> remove; LineKind.HUNK -> hunk; LineKind.META -> meta; LineKind.CONTEXT -> Color.Unspecified }
        withStyle(SpanStyle(color = c)) { append(l) }; append("\n")
    }
}

@Composable
private fun kindText(k: ChangeKind) = stringResource(
    when (k) {
        ChangeKind.MODIFIED -> R.string.changes_modified; ChangeKind.ADDED -> R.string.changes_added; ChangeKind.DELETED -> R.string.changes_deleted
        ChangeKind.RENAMED -> R.string.changes_renamed; ChangeKind.UNTRACKED -> R.string.changes_new; ChangeKind.CONFLICT -> R.string.changes_conflict; ChangeKind.OTHER -> R.string.changes_other
    },
)

/** What changed in the folder of a session: files, the difference of each (folded out on a tap), commit of the chosen files, discard of one file. Nothing is pushed from here but by the confirmed dialogs of GitPublishSection (T1a). */
@Composable
fun ChangesScreen(vm: AppViewModel, serverId: String, folder: String, onHelp: () -> Unit) {
    BackHandler { vm.screen = Screen.Sessions(serverId) }
    val st = vm.changes
    var message by remember { mutableStateOf("") }
    var confirmCommit by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf<FileChange?>(null) }
    var discardStep by remember { mutableStateOf(0) }
    val add = LocalOk.current; val remove = MaterialTheme.colorScheme.error; val hunk = MaterialTheme.colorScheme.tertiary; val meta = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.Sessions(serverId) })
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.changes_title), style = MaterialTheme.typography.titleMedium)
                Text(folder, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = { vm.loadChanges(serverId, folder) }, enabled = st?.loading == false, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sessions_refresh)) }
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        if (st == null || st.loading) Text(stringResource(R.string.newsession_loading))
        else if (st.root == null || st.status == null) Text(stringResource(R.string.changes_no_repo), color = MaterialTheme.colorScheme.onSurfaceVariant)
        else {
            val s = st.status!!
            Text(stringResource(R.string.changes_branch, s.branch ?: "?", s.files.size), style = MaterialTheme.typography.bodyMedium)
            st.note?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium) }
            st.gitText?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono) }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (s.files.isEmpty()) Text(stringResource(R.string.changes_clean))
                s.files.forEach { c ->
                    PremiumCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = c.path in st.selected, onCheckedChange = { st.selected = if (it) st.selected + c.path else st.selected - c.path })
                                Column(Modifier.weight(1f)) {
                                    Text(c.path, style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(kindText(c.kind), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        c.orig?.let { HcIcon(BackIcon, null, Modifier.padding(horizontal = 3.dp), MaterialTheme.colorScheme.onSurfaceVariant, 12.dp); Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    }
                                }
                                TextButton(onClick = { vm.showDiff(serverId, c) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (st.diffs.containsKey(c.path)) R.string.changes_hide else R.string.changes_show)) }
                            }
                            st.diffs[c.path]?.let { d ->
                                Column(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                    Text(diffText(d.text, add, remove, hunk, meta), style = MaterialTheme.typography.bodySmall, fontFamily = HcMono, fontSize = 11.sp, softWrap = false)
                                }
                                if (d.truncated) Text(stringResource(R.string.changes_truncated), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (c.kind != ChangeKind.RENAMED && c.kind != ChangeKind.CONFLICT) TextButton(onClick = { discard = c; discardStep = 1 }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.changes_discard), color = MaterialTheme.colorScheme.error) }
                        }
                    }
                }
            }
            // the part under the list scrolls on its own (a long error text of push or pull request must not push the buttons off the screen)
            Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.files.isNotEmpty()) {
                OutlinedTextField(message, { message = it }, label = { Text(stringResource(R.string.changes_message)) }, maxLines = 4, modifier = Modifier.fillMaxWidth())
                Button(onClick = { confirmCommit = true }, enabled = message.isNotBlank() && st.selected.isNotEmpty() && !st.busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text(stringResource(R.string.changes_commit, st.selected.size)) }
            }
            st.root?.let { GitPublishSection(serverId, it) } // T1a: push and pull request, each only after a confirmation dialog (ui/GitPublishUi.kt, changes/GitPublish.kt)
            }
        }
    }
    if (confirmCommit) st?.let { s ->
        AlertDialog(
            onDismissRequest = { confirmCommit = false },
            title = { Text(stringResource(R.string.changes_confirm_commit_title)) },
            text = { Column { Text(stringResource(R.string.changes_confirm_commit, s.selected.size)); Text(message.trim(), style = MaterialTheme.typography.bodyMedium, fontFamily = HcMono, modifier = Modifier.padding(top = 8.dp)) } },
            confirmButton = { Button(onClick = { confirmCommit = false; vm.commitChanges(serverId, folder, message); message = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.changes_do_commit)) } },
            dismissButton = { TextButton(onClick = { confirmCommit = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
    discard?.let { c ->
        AlertDialog(
            onDismissRequest = { discard = null; discardStep = 0 },
            title = { Text(stringResource(if (discardStep == 1) R.string.changes_discard else R.string.changes_discard_really)) },
            text = { Column { Text(c.path, fontFamily = HcMono, style = MaterialTheme.typography.bodyMedium); Text(stringResource(if (discardStep == 1) R.string.changes_discard_text else R.string.changes_discard_text2), Modifier.padding(top = 8.dp)) } },
            confirmButton = {
                Button(
                    onClick = { if (discardStep == 1) discardStep = 2 else { vm.discardChange(serverId, folder, c); discard = null; discardStep = 0 } },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(if (discardStep == 1) R.string.changes_discard_continue else R.string.changes_discard_yes), color = MaterialTheme.colorScheme.onPrimary) }
            },
            dismissButton = { TextButton(onClick = { discard = null; discardStep = 0 }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** The buttons of an instance: one tap types the button's text into its session; "…" opens the list to add, edit or delete. */
@Composable
fun QuickBar(vm: AppViewModel, ref: io.harnesscontrol.app.chat.ChatRef, onHide: () -> Unit) {
    var manage by remember { mutableStateOf(false) }
    val list = vm.quickFor(ref)
    val swipe = androidx.compose.material3.rememberSwipeToDismissBoxState(confirmValueChange = { if (it != androidx.compose.material3.SwipeToDismissBoxValue.Settled) onHide(); false })
    Column {
        // small quiet chips above the field; a swipe to the side puts them away (the menu of the chat brings them back)
        androidx.compose.material3.SwipeToDismissBox(swipe, backgroundContent = {}) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                list.forEach { c ->
                    androidx.compose.material3.AssistChip(
                        onClick = { vm.sendQuick(ref, c) }, label = { Text(c.label, maxLines = 1, style = MaterialTheme.typography.labelMedium) },
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(ThemaWerte.ECKE_GROSS.dp),
                        colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = ThemaWerte.SCHEIBE_DICHT)),
                    )
                }
                androidx.compose.material3.AssistChip(
                    onClick = { manage = true }, shape = androidx.compose.foundation.shape.RoundedCornerShape(ThemaWerte.ECKE_GROSS.dp),
                    label = { if (list.isEmpty()) Text(stringResource(R.string.quick_title), style = MaterialTheme.typography.labelMedium) else HcIcon(Icons.Rounded.Tune, stringResource(R.string.quick_title), size = ICON_SMALL) },
                    colors = androidx.compose.material3.AssistChipDefaults.assistChipColors(containerColor = MaterialTheme.colorScheme.surface.copy(alpha = ThemaWerte.SCHEIBE_DICHT)),
                )
            }
        }
        vm.quickNote?.let { n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(n), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { vm.quickNote = null }, modifier = Modifier.heightIn(min = 40.dp)) { Text(stringResource(R.string.ok)) }
            }
        }
    }
    if (manage) QuickDialog(vm, ref) { manage = false }
}

@Composable
private fun QuickDialog(vm: AppViewModel, ref: io.harnesscontrol.app.chat.ChatRef, onClose: () -> Unit) {
    val list = vm.quickFor(ref)
    var editing by remember { mutableStateOf<io.harnesscontrol.app.quick.QuickCommand?>(null) }
    val tplCompact = io.harnesscontrol.app.quick.QuickCommand("t-compact", stringResource(R.string.quick_tpl_compact), stringResource(R.string.quick_tpl_compact_text))
    val tplTests = io.harnesscontrol.app.quick.QuickCommand("t-tests", stringResource(R.string.quick_tpl_tests), stringResource(R.string.quick_tpl_tests_text))
    val tplStatus = io.harnesscontrol.app.quick.QuickCommand("t-status", stringResource(R.string.quick_tpl_status), stringResource(R.string.quick_tpl_status_text))
    val e = editing
    if (e != null) {
        var label by remember(e.id) { mutableStateOf(e.label) }; var text by remember(e.id) { mutableStateOf(e.text) }; var enter by remember(e.id) { mutableStateOf(e.enter) }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(R.string.quick_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(label, { label = it.take(io.harnesscontrol.app.quick.QuickCommand.MAX_LABEL) }, label = { Text(stringResource(R.string.quick_label)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(text, { text = it.take(io.harnesscontrol.app.quick.QuickCommand.MAX_TEXT) }, label = { Text(stringResource(R.string.quick_text)) }, maxLines = 6, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(enter, { enter = it }); Text(stringResource(R.string.quick_enter)) }
                }
            },
            confirmButton = { Button(onClick = { vm.saveQuick(ref, io.harnesscontrol.app.quick.QuickCommand(e.id, label.trim(), text, enter)); editing = null }, enabled = label.isNotBlank() && text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { editing = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.quick_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                list.forEach { c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { editing = c }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.quick_edit)) }
                        TextButton(onClick = { vm.removeQuick(ref, c.id) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.quick_delete), color = MaterialTheme.colorScheme.error) }
                    }
                }
                Text(stringResource(R.string.quick_templates), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                for (t in listOf(tplCompact, tplTests, tplStatus)) if (list.none { it.id == t.id }) TextButton(onClick = { vm.saveQuick(ref, t) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("+ " + t.label, Modifier.weight(1f)) }
                OutlinedButton(onClick = { editing = io.harnesscontrol.app.quick.QuickCommand("q" + System.currentTimeMillis(), "", "") }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.quick_add)) }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}
