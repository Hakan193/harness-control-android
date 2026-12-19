package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.DangerReason
import io.harnesscontrol.app.chat.Guard
import io.harnesscontrol.app.chat.SecretFinding
import io.harnesscontrol.app.chat.SecretGuard
import io.harnesscontrol.app.chat.Verdict
import io.harnesscontrol.app.core.CoverWay
import io.harnesscontrol.app.core.LockAfter
import io.harnesscontrol.app.core.Server
import io.harnesscontrol.app.core.UnlockGuard
import io.harnesscontrol.app.vault.ENV_TARGET_DEFAULT
import io.harnesscontrol.app.vault.EnvFail
import io.harnesscontrol.app.vault.EnvFile
import io.harnesscontrol.app.vault.EnvWriteFailed
import io.harnesscontrol.app.vault.EnvWriter
import io.harnesscontrol.app.vault.VaultEntry
import io.harnesscontrol.app.vault.VaultException
import io.harnesscontrol.app.vault.VaultHub
import io.harnesscontrol.app.vault.releaseNeedsOwnerCheck
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.connectbot.sshlib.SftpClient

/** Dialogs that show or take secrets are their own windows: the screen lock of the activity does not reach them, so each one asks for it. */
private val secureDialog = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)

private fun failText(f: EnvFail) = when (f) {
    EnvFail.BAD_NAME -> R.string.env_fail_bad_name
    EnvFail.BAD_VALUE -> R.string.env_fail_bad_value
    EnvFail.BAD_PATH -> R.string.env_fail_bad_path
    EnvFail.NOT_ENV_FILE -> R.string.env_fail_not_env
    EnvFail.SYMLINK -> R.string.env_fail_symlink
    EnvFail.NOT_REGULAR -> R.string.env_fail_not_regular
    EnvFail.NO_DIR -> R.string.env_fail_no_dir
    EnvFail.TOO_BIG -> R.string.env_fail_too_big
    EnvFail.NOT_TEXT -> R.string.env_fail_not_text
    EnvFail.SERVER -> R.string.env_fail_server
}

private fun vaultFailText(e: VaultException) = when (e.code) {
    "invalidated" -> R.string.vault_invalidated
    "damaged" -> R.string.vault_damaged
    "name" -> R.string.vault_name_bad
    else -> R.string.vault_value_bad
}

/**
 * The vault page. [servers] are the servers a value can be written to; [sftpFor] gives the open file channel of a server (null if it is not connected).
 * Opening needs the fingerprint (or, if the user allowed it, the screen lock); each release asks again. [onWritten] gets (server id, the one line that says
 * which name is now in which file, never the value) after each successful write: for a chat that wants to show that line.
 */
@Composable
fun VaultScreen(servers: List<Server>, sftpFor: suspend (String) -> SftpClient?, onBack: () -> Unit, onHelp: () -> Unit, onWritten: (String, String) -> Unit = { _, _ -> }) {
    val lock = VaultHub.lock
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                HcIconButton(BackIcon, stringResource(R.string.back), onBack)
                HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
            }
            Text(stringResource(R.string.vault_title), style = MaterialTheme.typography.headlineLarge)
            if (lock.vaultUnlocked) VaultOpen(servers, sftpFor, onWritten) else VaultClosed()
        }
    }
}

@Composable
private fun VaultClosed() {
    val lock = VaultHub.lock
    val scope = rememberCoroutineScope()
    val title = stringResource(R.string.vault_prompt_title)
    val cancel = stringResource(R.string.cancel)
    val gate = VaultHub.gate
    val usable = gate?.usable(lock.credential) == true
    fun ask() { val g = VaultHub.gate ?: return; scope.launch { lock.tryUnlock(false) { g.confirmPlain(title, cancel, lock.credential) } } }
    LaunchedEffect(usable) { if (usable) ask() }
    Text(stringResource(R.string.vault_locked), style = MaterialTheme.typography.titleMedium)
    if (lock.guard.shut) Text(stringResource(R.string.lock1712_shut, UnlockGuard.MAX_TRIES, UnlockGuard.WAIT_MS.toInt() / 60_000))
    if (usable) {
        Button(onClick = { ask() }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.vault_unlock)) }
    } else {
        Text(stringResource(R.string.vault_no_unlock))
        // no fingerprint on the phone at all: the screen lock is the only proof there can be, so it may be switched on right here
        if (gate?.available() != true && gate?.credentialAvailable() == true) SwitchRow(R.string.lock_credential, lock.credential) { lock.changeCredential(it) }
    }
}

@Composable
private fun SwitchRow(label: Int, on: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked = on, onCheckedChange = change)
    }
}

@Composable
private fun VaultOpen(servers: List<Server>, sftpFor: suspend (String) -> SftpClient?, onWritten: (String, String) -> Unit) {
    val store = VaultHub.store
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<VaultEntry?>(null) }
    var toServer by remember { mutableStateOf<VaultEntry?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    val copied = stringResource(R.string.vault_copied)
    val cancelled = stringResource(R.string.vault_cancelled)
    val invalidated = stringResource(R.string.vault_invalidated)
    val damaged = stringResource(R.string.vault_damaged)

    Text(stringResource(R.string.vault_intro), style = MaterialTheme.typography.bodyMedium)
    if (store.entries.isEmpty()) Text(stringResource(R.string.vault_empty))
    store.entries.forEach { e ->
        PremiumCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(e.name, style = MaterialTheme.typography.titleMedium)
                if (e.note.isNotEmpty()) Text(e.note, style = MaterialTheme.typography.bodySmall)
                Button(onClick = { message = null; toServer = e }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.vault_to_server)) }
                Row {
                    TextButton(
                        onClick = {
                            scope.launch {
                                message = try { store.reveal(e.id)?.let { v -> Clipboard.copySensitive(v); copied } ?: cancelled } catch (x: VaultException) { if (x.code == "invalidated") invalidated else damaged }
                            }
                        },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(R.string.vault_copy)) }
                    TextButton(onClick = { toDelete = e }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.vault_delete), color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    Button(onClick = { adding = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.vault_add)) }
    LockSettings()

    if (adding) AddDialog(onDone = { adding = false; it?.let { m -> message = m } })
    toDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(stringResource(R.string.vault_delete_ask, e.name)) },
            text = { Text(stringResource(R.string.vault_delete_text)) },
            confirmButton = { TextButton(onClick = { store.delete(e.id); toDelete = null }) { Text(stringResource(R.string.vault_delete), color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    toServer?.let { e ->
        ToServerDialog(e, servers, sftpFor, onDone = { toServer = null; message = it }, onWritten = onWritten)
    }
}

@Composable
internal fun LockSettings() {
    val lock = VaultHub.lock
    var setup by remember { mutableStateOf(false) } // no way to open the cover yet: lead to the screen lock setup
    if (setup) LockSetupDialog { setup = false }
    val labels = mapOf(
        LockAfter.NOW to R.string.lock_now, LockAfter.SEC_30 to R.string.lock_30s, LockAfter.MIN_2 to R.string.lock_2m,
        LockAfter.MIN_5 to R.string.lock_5m, LockAfter.MIN_15 to R.string.lock_15m, LockAfter.NEVER to R.string.lock_never,
    )
    PremiumCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(R.string.lock_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.lock_after), style = MaterialTheme.typography.bodySmall)
            for (a in LockAfter.entries) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = lock.after == a, role = Role.RadioButton, onClick = { lock.changeAfter(a) }), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = lock.after == a, onClick = null)
                    Text(stringResource(labels.getValue(a)), Modifier.padding(start = 12.dp))
                }
            }
            SwitchRow(R.string.lock_app, lock.lockApp) { on -> if (!on) lock.changeLockApp(false) else enableAppLock { setup = true } }
            Text(stringResource(R.string.lock_app_hint), style = MaterialTheme.typography.bodySmall)
            SwitchRow(R.string.lock_credential, lock.credential) { lock.changeCredential(it) }
        }
    }
}

@Composable
private fun AddDialog(onDone: (String?) -> Unit) {
    val store = VaultHub.store
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var value by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val nameOk = EnvFile.validName(name)
    val valueOk = EnvFile.validValue(value)
    AlertDialog(
        onDismissRequest = { if (!busy) { value = ""; onDone(null) } },
        properties = secureDialog,
        title = { Text(stringResource(R.string.vault_add)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it.trim() }, label = { Text(stringResource(R.string.vault_field_name)) }, singleLine = true, isError = name.isNotEmpty() && !nameOk, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                if (name.isNotEmpty() && !nameOk) Text(stringResource(R.string.vault_name_bad), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(note, { note = it }, label = { Text(stringResource(R.string.vault_field_note)) }, singleLine = true)
                OutlinedTextField(
                    value, { value = it }, label = { Text(stringResource(R.string.vault_field_value)) }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), isError = value.isNotEmpty() && !valueOk,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                )
                if (value.isNotEmpty() && !valueOk) Text(stringResource(R.string.vault_value_bad), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = nameOk && valueOk && !busy,
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            if (store.add(name, note, value) != null) { value = ""; onDone(null) } else error = R.string.vault_cancelled
                        } catch (x: VaultException) {
                            error = vaultFailText(x)
                        } finally { busy = false }
                    }
                },
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { value = ""; onDone(null) }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ToServerDialog(entry: VaultEntry, servers: List<Server>, sftpFor: suspend (String) -> SftpClient?, onDone: (String) -> Unit, onWritten: (String, String) -> Unit) {
    val store = VaultHub.store
    val scope = rememberCoroutineScope()
    val choices = servers.filter { !it.guest }
    var picked by remember { mutableStateOf(choices.firstOrNull()) }
    var path by remember { mutableStateOf(ENV_TARGET_DEFAULT) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    val cancelled = stringResource(R.string.vault_cancelled)
    val ownerTitle = stringResource(R.string.vault_prompt_title)
    AlertDialog(
        onDismissRequest = { if (!busy) onDone(cancelled) },
        properties = secureDialog,
        title = { Text(stringResource(R.string.vault_to_server_title, entry.name)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.vault_to_server_what), style = MaterialTheme.typography.bodySmall)
                if (entry.note.isNotEmpty()) Text(stringResource(R.string.vault_purpose, entry.note), style = MaterialTheme.typography.bodySmall)
                if (choices.isEmpty()) Text(stringResource(R.string.vault_no_servers))
                choices.forEach { s ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = picked?.id == s.id, role = Role.RadioButton, onClick = { picked = s }), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = picked?.id == s.id, onClick = null)
                        Text(s.name, Modifier.padding(start = 12.dp))
                    }
                }
                OutlinedTextField(path, { path = it.trim() }, label = { Text(stringResource(R.string.vault_field_file)) }, placeholder = { Text(stringResource(R.string.f_vault_file_hint)) }, singleLine = true, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = picked != null && path.isNotEmpty() && !busy,
                onClick = {
                    val s = picked ?: return@TextButton
                    busy = true; error = null
                    scope.launch {
                        try {
                            val sftp = sftpFor(s.id)
                            if (sftp == null) { error = ctx.getString(R.string.vault_not_connected, s.name); return@launch }
                            val g = VaultHub.gate // without a fingerprint on the phone the key asks nothing, so the screen lock is asked for each release
                            if (g != null && releaseNeedsOwnerCheck(g.available(), g.usable(VaultHub.lock.credential)) && !g.confirmPlain(ownerTitle, cancelled, true)) { error = cancelled; return@launch }
                            val v = store.reveal(entry.id)
                            if (v == null) { error = cancelled; return@launch }
                            val r = withContext(Dispatchers.IO) { EnvWriter(sftp).write(path, entry.name, v) }
                            val line = ctx.getString(R.string.vault_written, entry.name, r.path, s.name)
                            onWritten(s.id, line)
                            onDone(line + if (r.backedUp) " " + ctx.getString(R.string.vault_written_backup, r.path + ".bak") else "")
                        } catch (x: EnvWriteFailed) {
                            error = ctx.getString(failText(x.reason))
                        } catch (x: VaultException) {
                            error = ctx.getString(vaultFailText(x))
                        } finally { busy = false }
                    }
                },
            ) { Text(stringResource(R.string.vault_write)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = { onDone(cancelled) }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The cover over the whole app while it is locked (sessions run on underneath). Asks at once; the button asks again. */
@Composable
fun LockCover() {
    val lock = VaultHub.lock
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val title = stringResource(R.string.lock_prompt_title)
    val cancel = stringResource(R.string.cancel)
    val gate = VaultHub.gate
    if (coverWayNow() == CoverWay.ALLOW_SCREEN_LOCK) lock.changeCredential(true) // a phone with only a screen lock: it is the way to open the cover
    val usable = gate?.usable(lock.credential) == true
    fun ask() { val g = VaultHub.gate ?: return; scope.launch { lock.tryUnlock(true) { g.confirmPlain(title, cancel, lock.credential) } } }
    LaunchedEffect(Unit) { focus.clearFocus(); if (usable) ask() }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.lock_cover_title), style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(if (usable) R.string.lock_cover_text else R.string.lock_cannot), Modifier.padding(vertical = 16.dp))
            if (lock.guard.shut) Text(stringResource(R.string.lock1712_shut, UnlockGuard.MAX_TRIES, UnlockGuard.WAIT_MS.toInt() / 60_000), Modifier.padding(bottom = 16.dp))
            if (usable) Button(onClick = { ask() }, modifier = Modifier.heightIn(min = 56.dp)) { Text(stringResource(R.string.vault_unlock)) }
        }
    }
}

/**
 * Before a text goes out (sent, or pasted into the chat field): [submit] checks it; a clean text goes on at once, a text with a secret or a dangerous command
 * waits for the answer of [GuardDialogs]. The chat screen holds one of these and shows the dialogs once.
 */
class GuardFlow {
    internal class Waiting(val text: String, val verdict: Verdict, val go: (String) -> Unit, val cancel: () -> Unit)

    internal var waiting by mutableStateOf<Waiting?>(null)

    /** [cancel] is called when the user answers "Cancel" (or leaves the dialog). */
    fun submit(text: String, cancel: () -> Unit = {}, go: (String) -> Unit) {
        val v = Guard.check(text)
        if (v is Verdict.Fine) go(text) else waiting = Waiting(text, v, go, cancel)
    }

    /** For the send path of a coroutine: the text to send (a secret may have been swapped for its vault name), or null if the user cancelled. */
    suspend fun check(text: String): String? = kotlinx.coroutines.suspendCancellableCoroutine { c ->
        submit(text, cancel = { if (c.isActive) c.resume(null) }) { if (c.isActive) c.resume(it) }
        c.invokeOnCancellation { if (waiting?.text == text) waiting = null }
    }
}

@Composable
fun GuardDialogs(flow: GuardFlow) {
    val w = flow.waiting ?: return
    val done = { flow.waiting = null }
    val cancel = { done(); w.cancel() }
    when (val v = w.verdict) {
        is Verdict.Secret -> SecretFoundDialog(w.text, v.findings, onSend = { t -> done(); w.go(t) }, onCancel = cancel)
        is Verdict.Danger -> DangerDialog(w.text, v.reason, onSend = { done(); w.go(w.text) }, onCancel = cancel)
        Verdict.Fine -> done()
    }
}

@Composable
private fun SecretFoundDialog(text: String, findings: List<SecretFinding>, onSend: (String) -> Unit, onCancel: () -> Unit) {
    val store = VaultHub.store
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(findings.first().suggestedName) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val nameOk = EnvFile.validName(name)
    val previews = findings.joinToString(", ") { SecretGuard.preview(text, it) }
    AlertDialog(
        onDismissRequest = { if (!busy) onCancel() },
        properties = secureDialog,
        title = { Text(stringResource(R.string.guard_secret_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.guard_secret_text, previews))
                OutlinedTextField(name, { name = it.trim() }, label = { Text(stringResource(R.string.guard_name)) }, singleLine = true, isError = !nameOk, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false))
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = nameOk && !busy,
                onClick = {
                    busy = true; error = null
                    scope.launch {
                        try {
                            val names = { i: Int -> if (i == 0) name else "${name}_${i + 1}" }
                            for ((i, f) in findings.withIndex()) {
                                if (store.add(names(i), "", text.substring(f.start, f.end)) == null) { error = R.string.vault_cancelled; return@launch }
                            }
                            onSend(SecretGuard.replace(text, findings, names))
                        } catch (x: VaultException) {
                            error = vaultFailText(x)
                        } finally { busy = false }
                    }
                },
            ) { Text(stringResource(R.string.guard_secret_vault)) }
        },
        dismissButton = {
            Row {
                TextButton(enabled = !busy, onClick = onCancel) { Text(stringResource(R.string.cancel)) }
                TextButton(enabled = !busy, onClick = { onSend(text) }) { Text(stringResource(R.string.guard_send_anyway), color = MaterialTheme.colorScheme.error) }
            }
        },
    )
}

@Composable
private fun DangerDialog(text: String, reason: DangerReason, onSend: () -> Unit, onCancel: () -> Unit) {
    val why = when (reason) {
        DangerReason.DELETE_ALL -> R.string.guard_danger_delete_all
        DangerReason.PIPE_TO_SHELL -> R.string.guard_danger_pipe
        DangerReason.DISK_WRITE -> R.string.guard_danger_disk
        DangerReason.FORK_BOMB -> R.string.guard_danger_fork
        DangerReason.PERMISSIONS_ROOT -> R.string.guard_danger_perm
        DangerReason.DROP_DATA -> R.string.guard_danger_drop
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.guard_danger_title), color = MaterialTheme.colorScheme.error) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(why))
                Text(text.take(300), style = MaterialTheme.typography.bodySmall)
                Text(stringResource(R.string.guard_danger_ask))
            }
        },
        confirmButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) } },
        dismissButton = { TextButton(onClick = onSend) { Text(stringResource(R.string.guard_send_anyway), color = MaterialTheme.colorScheme.error) } },
    )
}
