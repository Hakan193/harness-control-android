package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.NotifyRules
import io.harnesscontrol.app.chat.NotifySettings

/** whether the notifications of one chat are muted, and how to switch that; for the menu of the chat list and the menu of the chat. */
class MuteToggle(val on: Boolean, val toggle: () -> Unit)

@Composable
fun rememberMute(serverId: String, session: String): MuteToggle {
    val ctx = LocalContext.current
    val settings = remember { NotifySettings(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    val on = remember(tick, serverId, session) { settings.isMuted(serverId, session) }
    return MuteToggle(on) { settings.toggleMuted(serverId, session); tick++ }
}

/** + 14: the switches of the notifications (content of the notification, quiet hours). Only shows what [NotifySettings] keeps; a settings page can place this as it is. */
@Composable
fun NotifySettingsSection() {
    val ctx = LocalContext.current
    val s = remember { NotifySettings(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    val content = remember(tick) { s.content }; val quiet = remember(tick) { s.quietOn }
    val from = remember(tick) { s.quietFrom }; val to = remember(tick) { s.quietTo }
    fun pick(minute: Int, set: (Int) -> Unit) = android.app.TimePickerDialog(ctx, { _, h, m -> set(h * 60 + m); tick++ }, minute / 60, minute % 60, true).show()
    Column(Modifier.padding(bottom = 8.dp)) {
        Text(stringResource(R.string.fs_n_set_title), style = MaterialTheme.typography.titleSmall)
        SwitchLine(R.string.fs_n_set_content, R.string.fs_n_set_content_hint, content) { s.content = it; tick++ }
        SwitchLine(R.string.fs_n_set_quiet, R.string.fs_n_set_quiet_hint, quiet) { s.quietOn = it; tick++ }
        if (quiet) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { pick(from) { s.quietFrom = it } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_n_set_from, NotifyRules.clockText(from))) }
            OutlinedButton(onClick = { pick(to) { s.quietTo = it } }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_n_set_to, NotifyRules.clockText(to))) }
        }
    }
}

@Composable
private fun SwitchLine(label: Int, hint: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(label), style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = change, modifier = Modifier.padding(start = 8.dp))
    }
}
