package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.OutboxRunner
import io.harnesscontrol.app.chat.Wait
import io.harnesscontrol.app.core.chatKey
import io.harnesscontrol.app.sessions.HANDOVER_BUDGET
import io.harnesscontrol.app.sessions.HANDOVER_LAST_N
import io.harnesscontrol.app.sessions.HandoverLabels
import io.harnesscontrol.app.sessions.StartOutcome
import io.harnesscontrol.app.sessions.awaitReady
import io.harnesscontrol.app.sessions.buildHandover
import io.harnesscontrol.app.sessions.defaultSessionName
import io.harnesscontrol.app.sessions.handoverMessages
import io.harnesscontrol.app.sessions.initialOptions
import io.harnesscontrol.app.sessions.instanceReady
import io.harnesscontrol.app.sessions.paneFolderCommand
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LAST_CHOICES = listOf(6, HANDOVER_LAST_N, 24)
private val BUDGET_CHOICES = listOf(4000, HANDOVER_BUDGET, 16000)

/** The reason texts of a start that did not work, the same ones as the dialog for a new session. */
private fun startProblem(why: String): Int = when (why) {
    "BAD_ARGS" -> R.string.newsession_err_args
    "BAD_NAME" -> R.string.newsession_err_name
    "TAKEN" -> R.string.newsession_err_taken
    "NO_TMUX" -> R.string.newsession_err_tmux
    "NO_FOLDER" -> R.string.newsession_err_folder
    "ENDED_AT_ONCE" -> R.string.newsession_err_ended
    "NOT_INSTALLED" -> R.string.newsession_err_installed
    else -> R.string.card_problem_other
}

/**
 * "Hand over to another agent": first the summary of the chat (last messages plus goal, cut to a budget) to read and change, and the agent to hand over to; then the start dialog of that
 * agent with its own profile. The new session starts in the same folder; its first message is the summary, put into the outbox of the new chat once the session is up (it goes by itself, and
 * stays visible there if it cannot). The old session is not touched. Call it always; it shows only while [open].
 */
@Composable
fun HandoverHost(vm: AppViewModel, ref: ChatRef, open: Boolean, onClose: () -> Unit) {
    if (!open) return
    val ctx = LocalContext.current
    val chat = ChatHub.chats[ref.serverId]
    val from = remember(ref) { vm.profileOfSession(ref) }
    val fromName = harnessLabel(from)
    val msgs = remember(ref) { handoverMessages(chat?.state?.items(ref.session).orEmpty()) }
    var installed by remember(ref) { mutableStateOf<Map<String, String>?>(null) }
    var taken by remember(ref) { mutableStateOf<Set<String>>(emptySet()) }
    var folder by remember(ref) { mutableStateOf<String?>(null) }
    LaunchedEffect(ref) {
        val svc = chat?.sessionService() ?: run { installed = emptyMap(); return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            taken = svc.ourNames()
            folder = chat?.state?.instances?.get(ref.session)?.cwd?.takeIf { it.startsWith("/") }
                ?: svc.run(paneFolderCommand(ref.session))?.trim()?.takeIf { it.startsWith("/") }
                ?: vm.rememberedSession(ref)?.folder?.takeIf { it.startsWith("/") }
            installed = svc.installed()
        }
    }
    val targets = startableProfiles(installed).filter { !it.generic }
    var targetId by remember(ref) { mutableStateOf<String?>(null) }
    val target = targets.firstOrNull { it.id == targetId } ?: targets.firstOrNull { it.id != from.id } ?: targets.firstOrNull()
    var lastN by remember(ref) { mutableIntStateOf(HANDOVER_LAST_N) }
    var budget by remember(ref) { mutableIntStateOf(HANDOVER_BUDGET) }
    val labels = HandoverLabels(
        header = stringResource(R.string.t2_ho_header, fromName, folder.orEmpty()), goal = stringResource(R.string.t2_ho_goal),
        user = stringResource(R.string.t2_ho_user), agent = stringResource(R.string.t2_ho_agent, fromName),
        omitted = { n -> ctx.getString(R.string.t2_ho_omitted, n) },
    )
    var text by remember(ref, lastN, budget, folder) { mutableStateOf(buildHandover(msgs, labels, lastN, budget)) }
    var step by remember(ref) { mutableIntStateOf(0) }
    var busy by remember(ref) { mutableStateOf(false) }
    var problem by remember(ref) { mutableStateOf<Int?>(null) }

    if (step == 0 || target == null) AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.t2_handover_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.t2_handover_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (installed == null) Text(stringResource(R.string.t2_handover_loading))
                else {
                    Text(stringResource(R.string.t2_handover_agent), style = MaterialTheme.typography.titleSmall)
                    targets.forEach { p ->
                        Row(Modifier.fillMaxWidth().clickable { targetId = p.id }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = target?.id == p.id, onClick = { targetId = p.id })
                            Text(harnessLabel(p))
                        }
                    }
                    if (folder == null) Text(stringResource(R.string.t2_handover_nofolder), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LAST_CHOICES.forEach { n -> FilterChip(selected = lastN == n, onClick = { lastN = n }, label = { Text(stringResource(R.string.t2_handover_last, n)) }) }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    BUDGET_CHOICES.forEach { b -> FilterChip(selected = budget == b, onClick = { budget = b }, label = { Text(stringResource(R.string.t2_handover_budget, b)) }) }
                }
                if (msgs.isEmpty()) Text(stringResource(R.string.t2_handover_empty), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                OutlinedTextField(
                    text, { text = it }, modifier = Modifier.fillMaxWidth(), minLines = 6, maxLines = 14, label = { Text(stringResource(R.string.t2_handover_text)) },
                    supportingText = { Text(stringResource(R.string.t2_handover_count, text.length)) },
                )
            }
        },
        confirmButton = { Button(onClick = { problem = null; step = 1 }, enabled = target != null && folder != null && text.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.t2_handover_next)) } },
        dismissButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    ) else StartDialog(
        title = R.string.t2_handover_start_title, confirm = R.string.t2_handover_start, harnesses = listOf(target), first = target,
        optionsFor = { p -> initialOptions(p, vm.startPrefs.last(ref.serverId, p.id), owner = vm.server(ref.serverId)?.bypassAuto ?: false) },
        nameFor = { p -> defaultSessionName(p, folder.orEmpty(), taken) }, problem = problem, busy = busy,
        onStart = { p, o, n ->
            val svc = chat?.sessionService(); val f = folder; val server = vm.servers.firstOrNull { it.id == ref.serverId }; val body = text.trim()
            if (svc != null && f != null && server != null && !busy) {
                busy = true; problem = null
                vm.viewModelScope.launch {
                    val r = withContext(Dispatchers.IO) { svc.start(p, installed.orEmpty(), f, o, n) { vm.startPrefs.saveSession(ref.serverId, n, it) } }
                    busy = false
                    when (r) {
                        is StartOutcome.Failed -> problem = startProblem(r.why)
                        is StartOutcome.Started -> {
                            vm.startPrefs.saveLast(ref.serverId, p.id, o); vm.refreshSessions(ref.serverId)
                            vm.screen = Screen.Chat(ChatRef(ref.serverId, r.name))
                            onClose()
                            // the first message waits in the outbox of the new chat until the session is up (a Claude session has its channel after a few seconds); it is shown there and goes by itself
                            awaitReady { instanceReady(chat?.state?.instances?.get(r.name)) }
                            OutboxRunner.add(ctx.applicationContext, chatKey(server, r.name), body, Wait.BUSY)
                        }
                    }
                }
            }
        },
        onDismiss = { step = 0 },
    )
}
