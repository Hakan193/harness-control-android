package io.harnesscontrol.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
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
import io.harnesscontrol.app.core.TimeFormat
import io.harnesscontrol.app.sessions.HarnessProfile
import io.harnesscontrol.app.sessions.ResumeEntry
import io.harnesscontrol.app.sessions.StartOptions
import io.harnesscontrol.app.sessions.listResumable
import io.harnesscontrol.app.sessions.supportsResume
import io.harnesscontrol.app.sessions.withResume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The earlier conversations of [entries], newest first: date, first message (cut), length. [selected] is the id that is chosen; [onPick] gets the entry that was tapped. */
@Composable
fun ResumeList(entries: List<ResumeEntry>, selected: String?, onPick: (ResumeEntry) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        entries.forEach { e ->
            Row(Modifier.fillMaxWidth().clickable { onPick(e) }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected = selected == e.id, onClick = { onPick(e) })
                Column(Modifier.weight(1f)) {
                    Text(e.first ?: stringResource(R.string.t2_resume_no_text), style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.t2_resume_meta, if (e.modified > 0) TimeFormat.dateTime(e.modified * 1000) else "?", e.entries, ((e.bytes + 1023) / 1024).toInt()),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The part of the start dialog that lists the earlier conversations of [folder] for [h] (read from the server, read only) and puts the chosen one into the start options through [onChange].
 * Shows nothing for an agent without a list.
 */
@Composable
fun ResumeSection(vm: AppViewModel, serverId: String, folder: String, h: HarnessProfile, o: StartOptions, onChange: (StartOptions) -> Unit) {
    if (!supportsResume(h) || folder.isBlank()) return
    var entries by remember(serverId, folder, h.id) { mutableStateOf<List<ResumeEntry>?>(null) }
    LaunchedEffect(serverId, folder, h.id) {
        entries = null
        val chat = ChatHub.chats[serverId]
        entries = if (chat == null) emptyList() else withContext(Dispatchers.IO) { runCatching { listResumable(chat.sessionService(), h, folder) }.getOrDefault(emptyList()) }
    }
    Text(stringResource(R.string.t2_resume_title), style = MaterialTheme.typography.titleSmall)
    val list = entries
    when {
        list == null -> Text(stringResource(R.string.t2_resume_loading), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        list.isEmpty() -> Text(stringResource(R.string.t2_resume_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            Text(stringResource(R.string.t2_resume_hint), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            ResumeList(list, o.value("resume")) { e -> onChange(if (o.value("resume") == e.id) o.with("resume", null) else withResume(o, e.id)) }
        }
    }
}
