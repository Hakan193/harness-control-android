package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ChatRef
import io.harnesscontrol.app.sessions.ExtraField
import io.harnesscontrol.app.sessions.GENERIC_PROFILE
import io.harnesscontrol.app.sessions.HARNESSES
import io.harnesscontrol.app.sessions.HarnessProfile
import io.harnesscontrol.app.sessions.OptType
import io.harnesscontrol.app.sessions.StartOptions

@Composable
private fun SwitchRow(label: String, hint: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().clickable { onChange(!checked) }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(checked, onChange)
        }
        if (hint != null) Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** The name of a profile on screen: the generic one has no fixed name of its own. */
@Composable
fun harnessLabel(h: HarnessProfile) = if (h.generic) stringResource(R.string.sd_agent_generic) else h.label

/**
 * The dialog before every start of a session: which agent, the switches of that agent (bypass, Code Mode, continue, model, effort), free fields and a pre-command.
 * [optionsFor] gives what the dialog begins with for an agent. [fixedName] (restart): no choice of name and agent. The dialog changes nothing itself: [onStart] gets the result.
 */
@Composable
fun StartDialog(
    title: Int, confirm: Int, harnesses: List<HarnessProfile>, first: HarnessProfile, optionsFor: (HarnessProfile) -> StartOptions, nameFor: ((HarnessProfile) -> String)?,
    problem: Int?, busy: Boolean, onStart: (HarnessProfile, StartOptions, String) -> Unit, onDismiss: () -> Unit,
    // begin: a part under the switches of the agent (the list of earlier conversations); the lambda may change the options
    extra: (@Composable (HarnessProfile, StartOptions, (StartOptions) -> Unit) -> Unit)? = null,
    // end
) {
    var h by remember { mutableStateOf(first) }
    var o by remember(h.id) { mutableStateOf(optionsFor(h)) }
    var nameTouched by remember { mutableStateOf(false) }
    var name by remember(h.id) { mutableStateOf(nameFor?.invoke(h).orEmpty()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (harnesses.size > 1) {
                    Text(stringResource(R.string.sd_agent), style = MaterialTheme.typography.titleSmall)
                    harnesses.forEach { p ->
                        Row(Modifier.fillMaxWidth().clickable { h = p }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = h.id == p.id, onClick = { h = p })
                            Text(harnessLabel(p))
                        }
                    }
                }
                if (nameFor != null) OutlinedTextField(name, { name = it.take(52); nameTouched = true }, label = { Text(stringResource(R.string.sd_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (nameFor != null) WorktreeSwitchRow(o.on(io.harnesscontrol.app.changes.WORKTREE_OPT)) { o = o.toggled(io.harnesscontrol.app.changes.WORKTREE_OPT, it) } // T1a: own working copy (new session only)
                if (h.generic) OutlinedTextField(o.command, { o = o.copy(command = it) }, label = { Text(stringResource(R.string.sd_command)) }, supportingText = { Text(stringResource(R.string.sd_command_hint)) }, modifier = Modifier.fillMaxWidth(), maxLines = 3)
                for (opt in h.options) {
                    when {
                        opt.type == OptType.TOGGLE -> {
                            val (label, hint) = when (opt.id) {
                                "bypass" -> R.string.sd_bypass to R.string.sd_bypass_hint
                                "code_mode" -> R.string.sd_code_mode to R.string.sd_code_mode_hint
                                else -> R.string.sd_continue to R.string.sd_continue_hint
                            }
                            SwitchRow(stringResource(label), stringResource(hint), o.on(opt.id)) { o = o.toggled(opt.id, it) }
                        }
                        else -> {
                            OutlinedTextField(
                                o.values[opt.id].orEmpty(), { o = o.with(opt.id, it) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                                label = { Text(stringResource(if (opt.id == "effort") R.string.sd_effort else R.string.sd_model)) },
                            )
                            if (opt.choices.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                opt.choices.forEach { c -> FilterChip(selected = o.value(opt.id) == c, onClick = { o = o.with(opt.id, if (o.value(opt.id) == c) null else c) }, label = { Text(c) }) }
                            }
                        }
                    }
                }
                extra?.invoke(h, o) { o = it }
                if (o.on("code_mode") && o.on("continue")) Text(stringResource(R.string.sd_code_mode_continue), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                Text(stringResource(R.string.sd_extras), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.sd_extras_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                o.extras.forEachIndexed { i, f ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(f.on, { v -> o = o.copy(extras = o.extras.toMutableList().also { it[i] = f.copy(on = v) }) })
                        OutlinedTextField(f.text, { t -> o = o.copy(extras = o.extras.toMutableList().also { it[i] = f.copy(text = t) }) }, label = { Text(stringResource(R.string.sd_extra_field)) }, modifier = Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 3)
                    }
                    Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                        HcIconButton(Icons.Rounded.ArrowUpward, stringResource(R.string.sd_up), { o = o.copy(extras = o.extras.swap(i, i - 1)) }, enabled = i > 0)
                        HcIconButton(Icons.Rounded.ArrowDownward, stringResource(R.string.sd_down), { o = o.copy(extras = o.extras.swap(i, i + 1)) }, enabled = i < o.extras.size - 1)
                        HcIconButton(Icons.Rounded.Delete, stringResource(R.string.sd_delete), { o = o.copy(extras = o.extras.filterIndexed { j, _ -> j != i }) })
                    }
                }
                TextButton(onClick = { o = o.copy(extras = o.extras + ExtraField(System.nanoTime().toString(), "")) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.sd_add)) }
                SwitchRow(stringResource(R.string.sd_pre), null, o.preOn) { o = o.copy(preOn = it) }
                OutlinedTextField(o.pre, { o = o.copy(pre = it) }, enabled = o.preOn, label = { Text(stringResource(R.string.sd_pre)) }, supportingText = { Text(stringResource(R.string.sd_pre_hint), color = MaterialTheme.colorScheme.error) }, modifier = Modifier.fillMaxWidth(), maxLines = 4, textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = HcMono))
                problem?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = {
            Button(
                onClick = { onStart(h, o, name.trim()) },
                enabled = !busy && (nameFor == null || name.isNotBlank()) && (!h.generic || o.command.isNotBlank()),
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (busy) R.string.sd_starting else confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun <T> List<T>.swap(a: Int, b: Int): List<T> = if (a !in indices || b !in indices) this else toMutableList().also { val t = it[a]; it[a] = it[b]; it[b] = t }

/** The agents of the start dialog of a server: the installed ones of the list, and the generic one for any other. */
fun startableProfiles(installed: Map<String, String>?): List<HarnessProfile> = if (installed == null) emptyList() else HARNESSES.filter { installed.containsKey(it.binary) } + GENERIC_PROFILE

/**
 * The dialog for starting a session that ended or runs without chat anew (the chat opens it where it used to restart at once, see ChatSlots.StartDialogSlot): the agent and its folder are the ones
 * of the session, what it was started with is the beginning, Continue is on. Call it always; it shows only while [open].
 */
@Composable
fun RestartStartDialog(vm: AppViewModel, ref: ChatRef, open: Boolean, onClose: () -> Unit) {
    if (!open) return
    val was = remember(ref) { vm.rememberedSession(ref) }
    val h = vm.profileOfSession(ref, was)
    StartDialog(
        title = R.string.sd_title_restart, confirm = R.string.sd_restart, harnesses = listOf(h), first = h,
        optionsFor = { p -> io.harnesscontrol.app.sessions.restartOptions(p, was) },
        nameFor = null, problem = null, busy = false,
        onStart = { p, o, _ -> vm.restartWithChannel(ref, p.id, o); onClose() },
        onDismiss = onClose,
    )
}
