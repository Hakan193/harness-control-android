package io.harnesscontrol.app.ui

import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatHub
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.chat.CostFormat
import io.harnesscontrol.app.chat.CostStore
import io.harnesscontrol.app.chat.Guard
import io.harnesscontrol.app.chat.ListFilter
import io.harnesscontrol.app.chat.ListMarks
import io.harnesscontrol.app.chat.OutboxRunner
import io.harnesscontrol.app.chat.Schedule
import io.harnesscontrol.app.chat.ToolActivity
import io.harnesscontrol.app.chat.ToolActivityRules
import io.harnesscontrol.app.chat.ToolKind
import io.harnesscontrol.app.chat.Verdict
import io.harnesscontrol.app.chat.Wait
import io.harnesscontrol.app.core.FunktionSchalterC
import io.harnesscontrol.app.core.chatKey

/** The words for a tool in the language of the app: "Edits  app.py". Other tools keep their own name. */
@Composable
fun toolLine(a: ToolActivity): String {
    val word = when (ToolActivityRules.kindOf(a.tool)) {
        ToolKind.READ -> stringResource(R.string.c092_tool_read); ToolKind.EDIT -> stringResource(R.string.c092_tool_edit); ToolKind.WRITE -> stringResource(R.string.c092_tool_write)
        ToolKind.RUN -> stringResource(R.string.c092_tool_run); ToolKind.SEARCH -> stringResource(R.string.c092_tool_search); ToolKind.WEB -> stringResource(R.string.c092_tool_web)
        ToolKind.TASK -> stringResource(R.string.c092_tool_task); ToolKind.OTHER -> a.tool
    }
    return if (a.target.isBlank()) word else word + " \u00b7 " + a.target
}

/** W1: what the agent does right now, above the input line of the chat: a thin moving bar and the tool line. Nothing while it does not work or when no tool is reported (old service, no hook). */
@Composable
fun ActivityPanel(c: ChatSlotContext) {
    val ctx = LocalContext.current
    if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W1)) return
    val a = ToolActivityRules.shown(ChatHub.chats[c.ref.serverId]?.activity?.get(c.ref.session), c.working) ?: return
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Text(toolLine(a), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 2.dp))
    }
}

/** W8: cost and running time of the session as a small line in the bar above the chat; a tap says where the numbers come from. Without cost only the time. */
@Composable
fun CostChip(vm: AppViewModel, ref: ChatRef) {
    val ctx = LocalContext.current
    if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W8)) return
    val cost = CostStore.map["${ref.serverId}/${ref.session}"]
    val first = ChatHub.chats[ref.serverId]?.state?.items(ref.session)?.firstOrNull { it.ts > 0 }?.ts
    val dur = CostFormat.durationOf(cost, first, System.currentTimeMillis())
    if (cost?.usd == null && dur == null) return
    var open by remember { mutableStateOf(false) }
    val parts = listOfNotNull(cost?.usd?.let { stringResource(R.string.c092_cost_cost, CostFormat.usd(it)) }, dur?.let { CostFormat.duration(it.first) })
    Text(parts.joinToString(" \u00b7 "), Modifier.heightIn(min = 32.dp).clickable { open = true }.wrapContentHeight(androidx.compose.ui.Alignment.CenterVertically), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (open) AlertDialog(
        onDismissRequest = { open = false }, title = { Text(stringResource(R.string.c092_cost_title)) },
        text = {
            Column {
                Text(stringResource(if (cost?.usd != null) R.string.c092_cost_hint else R.string.c092_cost_none))
                if (dur != null) Text("\n" + stringResource(if (dur.second) R.string.c092_dur_chat else R.string.c092_dur_status, CostFormat.duration(dur.first)))
            }
        },
        confirmButton = { TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

/** W3: the tabs All / Unread / Waiting / Working / Archive with their numbers. Look "Ruhe": text only, the active one in the main text colour with a 2 dp gold line under it, the others in the third grade; scrolls sideways when the system font is large. */
@Composable
fun FilterChips(selected: ListFilter, counts: Map<ListFilter, Int>, onSelect: (ListFilter) -> Unit) {
    val soft = Hc.text2; val quiet = Hc.text3; val gold = Hc.gold; val strong = MaterialTheme.colorScheme.onSurface
    LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        items(ListFilter.entries.toList(), key = { it.name }) { f ->
            val name = stringResource(when (f) { ListFilter.ALL -> R.string.c092_f_all; ListFilter.UNREAD -> R.string.c092_f_unread; ListFilter.WAITING -> R.string.c092_f_waiting; ListFilter.WORKING -> R.string.c092_f_working; ListFilter.ARCHIVE -> R.string.c092_f_archive })
            val n = counts[f] ?: 0
            val on = f == selected
            Box(Modifier.heightIn(min = 48.dp).selectable(selected = on, role = androidx.compose.ui.semantics.Role.Tab, onClick = { onSelect(f) }), contentAlignment = Alignment.Center) {
                Text(
                    androidx.compose.ui.text.buildAnnotatedString {
                        append(name)
                        if (n > 0 && f != ListFilter.ALL) { append(" "); withStyle(androidx.compose.ui.text.SpanStyle(fontSize = 14.sp, color = if (on) soft else quiet)) { append(n.toString()) } }
                    },
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium), color = if (on) strong else quiet,
                )
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(if (on) gold else Color.Transparent))
            }
        }
    }
}

/** "Mon 14:30" style label of a planned time, in the phone's language. */
fun scheduleLabel(ms: Long): String = io.harnesscontrol.app.core.TimeFormat.dateTime(ms)

/** W9: the button next to the send button that plans the text for later. Only with text in the field and the right to write. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RowScope.ScheduleButton(c: ChatSlotContext) {
    val ctx = LocalContext.current
    if (!FunktionSchalterC.an(ctx, FunktionSchalterC.W9) || !c.canWrite || c.text().isBlank()) return
    var open by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(0) } // 0 none, 1 date, 2 time
    var dateMs by remember { mutableStateOf(0L) }
    var note by remember { mutableStateOf<Int?>(null) }
    HcIconButton(Icons.Rounded.Schedule, stringResource(R.string.c092_sched_button), { note = null; open = true })
    val plan = { due: Long ->
        val server = c.vm.server(c.ref.serverId)
        val why = Schedule.check(due, System.currentTimeMillis())
        note = when {
            why == Schedule.Why.TOO_SOON -> R.string.c092_sched_soon
            why == Schedule.Why.TOO_FAR -> R.string.c092_sched_far
            Guard.check(c.text()) !is Verdict.Fine -> R.string.c092_sched_guard // nobody is there to be asked when it goes out: a secret or a dangerous command is sent by hand
            server == null -> R.string.c092_sched_soon
            else -> null
        }
        if (note == null && server != null) {
            OutboxRunner.add(ctx, chatKey(server, c.ref.session), c.text(), Wait.SCHEDULED, due)
            c.setText(""); open = false; picking = 0
        }
    }
    if (open && picking == 0) AlertDialog(
        onDismissRequest = { open = false }, title = { Text(stringResource(R.string.c092_sched_title)) },
        text = {
            Column {
                Schedule.presets(System.currentTimeMillis()).forEach { (kind, t) ->
                    val label = when (kind) { Schedule.Preset.IN_30_MIN -> R.string.c092_sched_p0; Schedule.Preset.IN_1_HOUR -> R.string.c092_sched_p1; Schedule.Preset.EVENING -> R.string.c092_sched_p2; Schedule.Preset.MORNING -> R.string.c092_sched_p3 }
                    TextButton(onClick = { plan(t) }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(label) + " \u00b7 " + scheduleLabel(t), Modifier.weight(1f)) }
                }
                TextButton(onClick = { picking = 1 }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.c092_sched_pick), Modifier.weight(1f)) }
                note?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {}, dismissButton = { TextButton(onClick = { open = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
    if (open && picking == 1) {
        val st = rememberDatePickerState(initialSelectedDateMillis = System.currentTimeMillis())
        DatePickerDialog(
            onDismissRequest = { picking = 0 },
            confirmButton = { TextButton(onClick = { dateMs = st.selectedDateMillis ?: System.currentTimeMillis(); picking = 2 }) { Text(stringResource(R.string.c092_sched_next)) } },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(st) }
    }
    if (open && picking == 2) {
        val st = rememberTimePickerState(initialHour = 8, initialMinute = 0, is24Hour = true)
        AlertDialog(
            onDismissRequest = { picking = 0 }, title = { Text(stringResource(R.string.c092_sched_title)) },
            text = { Column { TimePicker(st); note?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) } } },
            confirmButton = { TextButton(onClick = { plan(Schedule.combine(dateMs, st.hour, st.minute)) }) { Text(stringResource(R.string.c092_sched_set)) } },
            dismissButton = { TextButton(onClick = { picking = 0 }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** W3: the two extra buttons of the bar while chats are chosen: archive (or take out of the archive) and mark as unread (or as read). */
@Composable
fun ListSelectExtras(marks: ListMarks, chosen: Set<String>, done: () -> Unit) {
    val inArchive = marks.allIn(ListMarks.ARCHIVED, chosen)
    val unread = marks.allIn(ListMarks.UNREAD, chosen)
    HcIconButton(if (unread) Icons.Rounded.MarkChatRead else Icons.Rounded.MarkChatUnread, stringResource(if (unread) R.string.c092_mark_read else R.string.c092_mark_unread), { marks.toggleUnread(chosen); done() })
    HcIconButton(if (inArchive) Icons.Rounded.Unarchive else Icons.Rounded.Archive, stringResource(if (inArchive) R.string.c092_unarchive else R.string.c092_archive), { marks.toggleArchive(chosen); done() })
}
