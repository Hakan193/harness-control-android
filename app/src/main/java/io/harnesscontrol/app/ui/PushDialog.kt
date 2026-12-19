package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import io.harnesscontrol.app.chat.PushStore
import org.unifiedpush.android.connector.UnifiedPush

/** The text for the server's `channel.json` that makes it push to [endpoint]; the service sends only "reply", "done", "choice waiting" and the instance name, never text. */
fun pushServerSnippet(endpoint: String): String = "\"notify\": {\n  \"url\": \"" + endpoint.replace("\\", "\\\\").replace("\"", "\\\"") + "\",\n  \"mode\": \"unifiedpush\"\n}"

/**
 * Notifications when the app is closed, without Google: the app registers with a UnifiedPush distributor on the phone (for example the ntfy app) and gets an address;
 * that address goes into the server's `channel.json`. Nothing here talks to any push service itself.
 */
@Composable
fun PushDialog(vm: AppViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val store = remember { PushStore(ctx) }
    var tick by remember { mutableIntStateOf(0) }
    val distributors = remember(tick) { runCatching { UnifiedPush.getDistributors(ctx) }.getOrDefault(emptyList()) }
    val activity = ctx as? android.app.Activity
    fun enable(serverId: String, name: String) {
        store.setName(serverId, name)
        val register = { UnifiedPush.register(ctx, serverId, ctx.getString(R.string.app_name)); tick++ }
        val pick = { if (activity != null) UnifiedPush.tryPickDistributor(activity) { ok -> if (ok) register() } }
        if (activity != null) UnifiedPush.tryUseCurrentOrDefaultDistributor(activity) { ok -> if (ok) register() else pick() } else pick()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.e_push_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                NotifySettingsSection() // + 14
                Text(stringResource(R.string.e_push_intro), style = MaterialTheme.typography.bodyMedium)
                if (distributors.isEmpty()) Text(stringResource(R.string.e_push_no_distributor), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                vm.servers.filter { !it.guest }.forEach { s ->
                    val ep = store.endpoint(s.id)
                    Column(Modifier.padding(top = 12.dp)) {
                        Text(s.name, style = MaterialTheme.typography.titleSmall)
                        if (ep == null) {
                            store.failed(s.id)?.let { Text(stringResource(R.string.e_push_failed, it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                            OutlinedButton(onClick = { enable(s.id, s.name) }, enabled = distributors.isNotEmpty() || activity != null, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_push_enable)) }
                        } else {
                            Text(stringResource(R.string.e_push_on), style = MaterialTheme.typography.bodySmall)
                            SelectionContainer { Text(pushServerSnippet(ep), fontFamily = HcMono, style = MaterialTheme.typography.bodySmall, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { (ctx.getSystemService(android.content.ClipboardManager::class.java)).setPrimaryClip(android.content.ClipData.newPlainText("push", pushServerSnippet(ep))) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_push_copy)) }
                                TextButton(onClick = { UnifiedPush.unregister(ctx, s.id); store.setEndpoint(s.id, null); tick++ }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.e_push_off)) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}
