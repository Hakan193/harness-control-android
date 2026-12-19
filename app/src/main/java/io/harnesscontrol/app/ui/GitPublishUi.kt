package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.changes.GhState
import io.harnesscontrol.app.changes.PublishInfo
import io.harnesscontrol.app.changes.WorktreeFailure
import io.harnesscontrol.app.changes.gitMessage
import io.harnesscontrol.app.changes.parsePublishInfo
import io.harnesscontrol.app.changes.prBody
import io.harnesscontrol.app.changes.prCommand
import io.harnesscontrol.app.changes.prTitleOk
import io.harnesscontrol.app.changes.prUrl
import io.harnesscontrol.app.changes.publishInfoCommand
import io.harnesscontrol.app.changes.pushCommand
import io.harnesscontrol.app.changes.pushed
import io.harnesscontrol.app.chat.ChatHub
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The switch "Own working copy" of the start dialog of a new session. */
@Composable
fun WorktreeSwitchRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.t1a_worktree), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked, onChange)
        }
        Text(stringResource(R.string.t1a_worktree_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The problem text of the start dialog for a working copy that could not be made. */
fun worktreeProblem(why: WorktreeFailure): Int = when (why) {
    WorktreeFailure.NO_REPO -> R.string.t1a_wt_norepo
    WorktreeFailure.NO_FOLDER -> R.string.t1a_wt_nofolder
    WorktreeFailure.EXISTS -> R.string.t1a_wt_exists
    WorktreeFailure.BRANCH_TAKEN -> R.string.t1a_wt_branch
    WorktreeFailure.FAILED -> R.string.t1a_wt_failed
}

private class Pending(val pr: Boolean, val info: PublishInfo?)

/**
 * Push and pull request for the branch of the folder [root] (the changes screen). A tap on a button reads the repository and opens a dialog with branch, remote, target and the commits;
 * only its confirm button sends anything. Nothing is ever sent by itself.
 */
@Composable
fun GitPublishSection(serverId: String, root: String) {
    val scope = rememberCoroutineScope()
    var info by remember(root) { mutableStateOf<PublishInfo?>(null) }
    var asked by remember(root) { mutableStateOf(false) }
    var pending by remember { mutableStateOf<Pending?>(null) }
    var busy by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    val uri = LocalUriHandler.current
    suspend fun read(gh: Boolean): PublishInfo? = withContext(Dispatchers.IO) { ChatHub.chats[serverId]?.sessionService()?.run(publishInfoCommand(root, gh))?.let(::parsePublishInfo) }
    LaunchedEffect(root) { info = read(false); asked = true }
    fun ask(pr: Boolean) { scope.launch { busy = true; done = false; url = null; failed = null; val i = read(pr); info = i; pending = Pending(pr, i); busy = false } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (asked && info == null) Text(stringResource(R.string.t1a_no_remote), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        info?.let { i ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { ask(false) }, enabled = !busy && i.toPush.isNotEmpty(), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.t1a_push)) }
                OutlinedButton(onClick = { ask(true) }, enabled = !busy && i.forPr.isNotEmpty(), modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text(stringResource(R.string.t1a_pr)) }
            }
        }
        if (busy) Text(stringResource(R.string.t1a_working), style = MaterialTheme.typography.bodySmall)
        if (done) Text(url?.let { stringResource(R.string.t1a_pr_opened, it) } ?: stringResource(R.string.t1a_pushed), color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodyMedium)
        url?.let { u -> TextButton(onClick = { runCatching { uri.openUri(u) } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.t1a_open)) } }
        failed?.let { Text(stringResource(R.string.t1a_failed) + "\n" + it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, fontFamily = HcMono) }
    }
    pending?.let { p ->
        val i = p.info
        if (i == null) pending = null else {
        var title by remember(i.branch) { mutableStateOf(i.forPr.lastOrNull()?.subject.orEmpty()) }
        var hooks by remember(i.branch) { mutableStateOf(false) }
        val ghOk = !p.pr || i.gh == GhState.OK
        val list = if (p.pr) i.forPr else i.toPush
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(if (p.pr) R.string.t1a_pr_title else R.string.t1a_push_title)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(if (p.pr) R.string.t1a_what_pr else R.string.t1a_what_push, i.branch, i.remote, i.remoteUrl), style = MaterialTheme.typography.bodyMedium)
                    if (p.pr) Text(if (i.base != null) stringResource(R.string.t1a_target, i.base) else stringResource(R.string.t1a_target_default), style = MaterialTheme.typography.bodyMedium)
                    when {
                        p.pr && i.gh == GhState.MISSING -> Text(stringResource(R.string.t1a_gh_missing), color = MaterialTheme.colorScheme.error)
                        p.pr && i.gh == GhState.NOT_LOGGED_IN -> Text(stringResource(R.string.t1a_gh_nologin), color = MaterialTheme.colorScheme.error)
                    }
                    if (p.pr) OutlinedTextField(title, { title = it.lines().first() }, label = { Text(stringResource(R.string.t1a_pr_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.t1a_commits, list.size), style = MaterialTheme.typography.titleSmall)
                    if (list.isEmpty()) Text(stringResource(R.string.t1a_no_commits))
                    list.forEach { c -> Text("${c.hash}  ${c.subject}", style = MaterialTheme.typography.bodySmall, fontFamily = HcMono) }
                    if (list.size >= 30) Text(stringResource(R.string.t1a_more), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(Modifier.fillMaxWidth().clickable { hooks = !hooks }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(hooks, { hooks = it }); Text(stringResource(R.string.t1a_hooks), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = ghOk && list.isNotEmpty() && (!p.pr || prTitleOk(title) != null),
                    onClick = {
                        pending = null
                        scope.launch {
                            busy = true
                            val svc = ChatHub.chats[serverId]?.sessionService()
                            val ok = withContext(Dispatchers.IO) {
                                var out = ""
                                var good = true
                                if (i.toPush.isNotEmpty()) { out = svc?.run(pushCommand(root, i.remote, i.branch, hooks)).orEmpty(); good = pushed(out) }
                                if (good && p.pr) { out = svc?.run(prCommand(root, i.base, i.branch, title, prBody(i.forPr), hooks)).orEmpty(); url = prUrl(out); good = url != null }
                                if (!good) failed = gitMessage(out).ifEmpty { "?" }
                                good
                            }
                            busy = false
                            done = ok
                            if (ok) info = read(false)
                        }
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(if (p.pr) R.string.t1a_do_pr else R.string.t1a_do_push)) }
            },
            dismissButton = { TextButton(onClick = { pending = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
        }
    }
}
