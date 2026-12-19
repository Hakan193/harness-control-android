package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.HostKeyQuestion

@Composable
fun HelpDialog(textRes: Int, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.ok)) } },
        title = { Text(stringResource(R.string.help_title)) },
        text = { Text(stringResource(textRes), modifier = Modifier.verticalScroll(rememberScrollState())) },
    )
}

/** First contact: tapping the big button trusts. Changed key: loud warning, the safe button is the default. */
@Composable
fun HostKeyDialog(p: PendingHostKey) {
    val q = p.question
    if (q is HostKeyQuestion.RouteMismatch) { RouteMismatchDialog(q) { p.answer.complete(false) }; return } // warning only, no connection
    val changed = q is HostKeyQuestion.Changed
    AlertDialog(
        onDismissRequest = { p.answer.complete(false) },
        title = {
            Text(
                stringResource(if (changed) R.string.hostkey_changed_title else R.string.hostkey_new_title),
                color = if (changed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val where = "${q.host}:${q.port}"
                Text(stringResource(if (changed) R.string.hostkey_changed_text else R.string.hostkey_new_text, where))
                Text("\n${stringResource(R.string.hostkey_now)}\n${q.offered.type}\n${q.offered.fingerprint}", style = MaterialTheme.typography.bodySmall, fontFamily = HcMono)
                if (q is HostKeyQuestion.Changed) {
                    Text("\n${stringResource(R.string.hostkey_before)}", style = MaterialTheme.typography.bodySmall)
                    q.known.forEach { Text("${it.type}\n${it.fingerprint}", style = MaterialTheme.typography.bodySmall, fontFamily = HcMono) }
                }
            }
        },
        confirmButton = {
            if (changed) {
                TextButton(onClick = { p.answer.complete(true) }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.hostkey_replace), color = MaterialTheme.colorScheme.error)
                }
            } else {
                Button(onClick = { p.answer.complete(true) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.hostkey_trust)) }
            }
        },
        dismissButton = {
            if (changed) {
                Button(onClick = { p.answer.complete(false) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.hostkey_stop)) }
            } else {
                TextButton(onClick = { p.answer.complete(false) }) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

@Composable
fun SecretDialog(p: SecretPrompt) {
    var value by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = { p.answer.complete(null) },
        title = { Text(stringResource(if (p.forPassphrase) R.string.prompt_passphrase else R.string.prompt_password, p.serverName)) },
        text = {
            OutlinedTextField(
                value, { value = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = { Button(onClick = { p.answer.complete(value) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.connect)) } },
        dismissButton = { TextButton(onClick = { p.answer.complete(null) }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun ConnectingDialog(onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        confirmButton = { TextButton(onClick = onCancel, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        text = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.padding(end = 16.dp))
                Text(stringResource(R.string.connecting))
            }
        },
    )
}

@Composable
fun ErrorDialog(e: ConnectError, onRetry: () -> Unit, onEdit: () -> Unit, onClose: () -> Unit) {
    var details by remember { mutableStateOf(false) }
    val raw = e.code !in setOf("rejected", "auth", "badkey", "cancelled", "invalidated", "nokey", "timeout", "refused")
    val shownDetail = if (raw) e.code else e.detail
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(e.server.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(
                        when (e.code) {
                            "rejected" -> R.string.err_hostkey_rejected
                            "auth" -> R.string.err_auth
                            "badkey" -> R.string.err_badkey
                            "cancelled" -> R.string.err_cancelled
                            "invalidated" -> R.string.err_invalidated
                            "nokey" -> R.string.err_nokey
                            "timeout" -> R.string.err_timeout
                            "refused" -> R.string.err_refused
                            else -> R.string.err_connect
                        },
                    ),
                )
                if (shownDetail != null) {
                    TextButton(onClick = { details = !details }) { Text(stringResource(R.string.details)) }
                    if (details) Text(shownDetail, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { Button(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.try_again)) } },
        dismissButton = {
            Row {
                TextButton(onClick = onEdit) { Text(stringResource(R.string.edit_server)) }
                TextButton(onClick = onClose, colors = ButtonDefaults.textButtonColors()) { Text(stringResource(R.string.close)) }
            }
        },
    )
}
