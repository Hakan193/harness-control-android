package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.subagents.AgentInfo
import io.harnesscontrol.app.subagents.AgentState
import io.harnesscontrol.app.subagents.AgentsSnapshot
import io.harnesscontrol.app.subagents.Problem
import io.harnesscontrol.app.subagents.clockLabel
import io.harnesscontrol.app.subagents.durationMs
import io.harnesscontrol.app.subagents.formatDuration
import io.harnesscontrol.app.subagents.pollSubagents
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val POLL_MS = 4000L

/**
 * The subagents of one chat (menu of the chat): a list, and by a tap a read-only view of one (latest steps, or the final report). Everything is read over SSH while this is open
 * (see subagents/) and kept in memory only: leaving the view drops it. [reported]: how many subagents the channel counts as running (null: not reported).
 */
@Composable
fun SubagentsDialog(ref: ChatRef, reported: Int?, onClose: () -> Unit) {
    var snap by remember { mutableStateOf(AgentsSnapshot(null, null, null, null)) }
    var open by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    val count by rememberUpdatedState(reported)
    LaunchedEffect(ref, open) {
        snap = snap.copy(detail = null)
        val svc = ChatHub.chats[ref.serverId]?.sessionService()
        while (true) {
            now = System.currentTimeMillis()
            val r = pollSubagents({ c -> withContext(Dispatchers.IO) { svc?.run(c) } }, ref.session, snap.dir, open, count, now)
            snap = if (r.problem == null) r else snap.copy(dir = r.dir ?: snap.dir, problem = r.problem)
            delay(POLL_MS)
        }
    }
    val shown = snap.list?.firstOrNull { it.id == open }
    Dialog(onDismissRequest = { if (open != null) open = null else onClose() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    HcIconButton(BackIcon, stringResource(R.string.back), { if (open != null) open = null else onClose() })
                    Text(shown?.description?.ifEmpty { null } ?: stringResource(R.string.fs_u_title), Modifier.weight(1f).padding(start = 6.dp), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text(stringResource(R.string.fs_u_hint), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                snap.problem?.let { Text(stringResource(if (it == Problem.NO_DATA) R.string.fs_u_nodata else R.string.fs_u_unreadable), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
                if (open == null) AgentList(snap, now) { open = it } else AgentDetailView(snap, shown, now)
            }
        }
    }
}

@Composable
private fun stateColor(s: AgentState): Color = when (s) { AgentState.RUNNING -> LocalOk.current; AgentState.DONE -> MaterialTheme.colorScheme.onSurfaceVariant; AgentState.ABORTED -> MaterialTheme.colorScheme.error }

@Composable
private fun stateLabel(s: AgentState) = stringResource(when (s) { AgentState.RUNNING -> R.string.fs_u_running; AgentState.DONE -> R.string.fs_u_done; AgentState.ABORTED -> R.string.fs_u_aborted })

/** State, start, duration and model of one subagent, in two lines. */
@Composable
private fun AgentFacts(a: AgentInfo, now: Long, model: String?) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stateLabel(a.state), color = stateColor(a.state), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
        if (a.type.isNotEmpty()) Text(a.type, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val parts = listOfNotNull(
        a.startMs?.let { stringResource(R.string.fs_u_started, clockLabel(it, now)) },
        durationMs(a, now)?.let { stringResource(R.string.fs_u_duration, formatDuration(it)) },
        (model ?: a.model)?.let { stringResource(R.string.fs_u_model, it) },
    )
    if (parts.isNotEmpty()) Text(parts.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun AgentList(snap: AgentsSnapshot, now: Long, onOpen: (String) -> Unit) {
    val list = snap.list
    when {
        list == null -> if (snap.problem == null) Text(stringResource(R.string.fs_u_loading))
        list.isEmpty() -> Text(stringResource(R.string.fs_u_none))
        else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.id }) { a ->
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onOpen(a.id) }) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(a.description.ifEmpty { a.id }, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        AgentFacts(a, now, null)
                    }
                }
            }
        }
    }
}

/** A running (or aborted) subagent: its latest steps; one that is done: its final report. Text can be selected (long press), nothing is copied by itself. */
@Composable
private fun AgentDetailView(snap: AgentsSnapshot, a: AgentInfo?, now: Long) {
    val d = snap.detail
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (a != null) AgentFacts(a, now, d?.model)
        Text(stringResource(R.string.fs_u_masked), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        when {
            d == null -> if (snap.problem == null) Text(stringResource(R.string.fs_u_loading))
            a?.state == AgentState.DONE && d.report != null -> {
                Text(stringResource(R.string.fs_u_report), style = MaterialTheme.typography.titleSmall)
                SelectionContainer { Text(d.report, style = MaterialTheme.typography.bodyMedium) }
            }
            else -> {
                if (a?.state == AgentState.DONE) Text(stringResource(R.string.fs_u_no_report), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.fs_u_steps), style = MaterialTheme.typography.titleSmall)
                if (d.steps.isEmpty()) Text(stringResource(R.string.fs_u_no_steps))
                SelectionContainer {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        for (s in d.steps.asReversed()) Text((s.timeMs?.let { clockLabel(it, now) + "  " } ?: "") + s.tool + " " + s.text, fontFamily = HcMono, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
