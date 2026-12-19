package io.harnesscontrol.app.ui

import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.KeyKind
import io.harnesscontrol.app.core.StoredKey
import io.harnesscontrol.app.keys.KeyCancelled
import kotlinx.coroutines.launch
import org.connectbot.sshlib.SshKeys

@Composable
fun KeysScreen(vm: AppViewModel, onHelp: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // Key pages must not show up in screenshots or the app switcher.
    DisposableEffect(Unit) {
        val w = (ctx as? Activity)?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var newName by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<String?>(null) } // imported text waiting for a passphrase
    var importError by remember { mutableStateOf(false) }
    var toDelete by remember { mutableStateOf<StoredKey?>(null) }
    var showDetails by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val defaultLabel = remember { Build.MODEL.filter { it.isLetterOrDigit() || it == '-' }.ifEmpty { "phone" } }

    fun doImport(text: String, pass: String?, label: String) {
        scope.launch {
            busy = true
            try {
                vm.vault.importKey(label, text, pass, vm.gate)
                vm.refreshKeys()
                pending = null
                importError = false
            } catch (_: KeyCancelled) {
                pending = null
            } catch (_: Exception) {
                importError = true
            } finally {
                busy = false
            }
        }
    }
    fun startImport(text: String) {
        val readable = runCatching { SshKeys.decodePemPrivateKey(text, null) }.isSuccess
        if (readable) doImport(text, null, defaultLabel) else { pending = text; importError = false }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
            if (text != null) startImport(text)
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.List })
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        Text(stringResource(R.string.keys_title), style = MaterialTheme.typography.headlineLarge)
        if (vm.keys.isEmpty()) Text(stringResource(R.string.keys_empty))
        vm.keys.forEach { k ->
            PremiumCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(k.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        stringResource(if (k.kind == KeyKind.KEYSTORE_EC) R.string.key_kind_generated else R.string.key_kind_imported) + " · " +
                            stringResource(if (k.biometric) R.string.key_guard_biometric else R.string.key_guard_device),
                        style = MaterialTheme.typography.bodySmall,
                    )
                    SelectionContainer { Text(k.publicLine, style = MaterialTheme.typography.bodySmall) }
                    val users = vm.servers.filter { it.keyId == k.id }.joinToString { it.name }
                    Text(if (users.isEmpty()) stringResource(R.string.key_unused) else stringResource(R.string.key_used_by, users), style = MaterialTheme.typography.bodySmall)
                    Row {
                        TextButton(
                            onClick = {
                                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, k.publicLine)
                                ctx.startActivity(android.content.Intent.createChooser(send, null))
                            },
                            modifier = Modifier.heightIn(min = 48.dp),
                        ) { Text(stringResource(R.string.key_share)) }
                        Button(onClick = { copyToClipboard(ctx, k.publicLine) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.key_copy)) }
                        TextButton(onClick = { toDelete = k }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.key_delete), color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
        TextButton(onClick = { showDetails = !showDetails }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.details)) }
        if (showDetails) Text(stringResource(R.string.details_authorized_keys), style = MaterialTheme.typography.bodySmall)
        Button(onClick = { newName = defaultLabel }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.key_create)) }
        OutlinedButton(onClick = { picker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text(stringResource(R.string.key_import)) }
        if (importError && pending == null) Text(stringResource(R.string.err_badkey), color = MaterialTheme.colorScheme.error)
    }

    newName?.let { n ->
        var label by remember { mutableStateOf(n) }
        AlertDialog(
            onDismissRequest = { newName = null },
            title = { Text(stringResource(R.string.key_create)) },
            text = {
                Column {
                    Text(stringResource(R.string.key_create_text))
                    OutlinedTextField(label, { label = it.take(40) }, label = { Text(stringResource(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        runCatching { vm.vault.generateEc(label.ifBlank { defaultLabel }, vm.gate) }.onSuccess { vm.refreshKeys() }
                        newName = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.key_create)) }
            },
            dismissButton = { TextButton(onClick = { newName = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    pending?.let { text ->
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(stringResource(R.string.field_passphrase)) },
            text = {
                Column {
                    OutlinedTextField(pass, { pass = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                    if (importError) Text(stringResource(R.string.err_badkey), color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { Button(onClick = { doImport(text, pass, defaultLabel) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.key_import)) } },
            dismissButton = { TextButton(onClick = { pending = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    toDelete?.let { k ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(k.label) },
            text = { Text(stringResource(R.string.key_delete_text)) },
            confirmButton = {
                TextButton(onClick = { vm.deleteKey(k); toDelete = null }, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.key_delete), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { Button(onClick = { toDelete = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
