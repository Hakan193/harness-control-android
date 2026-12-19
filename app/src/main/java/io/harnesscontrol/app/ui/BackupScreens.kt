package io.harnesscontrol.app.ui

import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import android.app.Activity
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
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
import io.harnesscontrol.app.core.BackupError
import io.harnesscontrol.app.core.DuplicateMode
import io.harnesscontrol.app.keys.KeyCancelled
import kotlinx.coroutines.launch
import java.time.LocalDate

private const val MIN_PASSWORD = 8

@Composable
fun BackupScreen(vm: AppViewModel, onHelp: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // passwords are typed here: no screenshots, no preview in the app switcher
    DisposableEffect(Unit) {
        val w = (ctx as? Activity)?.window
        w?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { w?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
    var withKeys by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val pwOk = !withKeys || (pw.length >= MIN_PASSWORD && pw == pw2)
    var withVault by remember { mutableStateOf(false) } // the vault has its own password
    var vpw by remember { mutableStateOf("") }
    var vpw2 by remember { mutableStateOf("") }
    val vaultOk = !withVault || (vpw.length >= MIN_PASSWORD && vpw == vpw2)

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) scope.launch {
            vm.backupMessage = try {
                val bytes = vm.buildBackup(withKeys, if (withKeys) pw.toCharArray() else null, vaultPassword = if (withVault) vpw.toCharArray() else null)
                ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
                R.string.backup_saved
            } catch (_: KeyCancelled) {
                R.string.backup_failed
            } catch (_: Exception) {
                R.string.backup_failed
            }
        }
    }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().takeIf { b -> b.size < 10_000_000 } }
            if (bytes != null) vm.startImport(bytes) else vm.backupMessage = R.string.import_err_notabackup
        }
    }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            HcIconButton(BackIcon, stringResource(R.string.back), { vm.screen = Screen.List })
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
        }
        Text(stringResource(R.string.backup_title), style = MaterialTheme.typography.headlineLarge)

        Text(stringResource(R.string.backup_export_title), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.backup_export_text), style = MaterialTheme.typography.bodyMedium)
        Row(Modifier.fillMaxWidth().clickable { withKeys = !withKeys }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.backup_with_keys), Modifier.weight(1f))
            Switch(checked = withKeys, onCheckedChange = { withKeys = it })
        }
        if (withKeys) {
            Text(stringResource(R.string.backup_keys_note), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(stringResource(R.string.backup_password_hint)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pw2, { pw2 = it }, label = { Text(stringResource(R.string.backup_password2)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = pw2.isNotEmpty() && pw != pw2, modifier = Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth().clickable { withVault = !withVault }.heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.fs_s_backup_vault), Modifier.weight(1f))
            Switch(checked = withVault, onCheckedChange = { withVault = it })
        }
        if (withVault) {
            Text(stringResource(R.string.fs_s_backup_vault_note), style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(vpw, { vpw = it }, label = { Text(stringResource(R.string.fs_s_backup_vault_pw)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(stringResource(R.string.backup_password_hint)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(vpw2, { vpw2 = it }, label = { Text(stringResource(R.string.fs_s_backup_vault_pw2)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = vpw2.isNotEmpty() && vpw != vpw2, modifier = Modifier.fillMaxWidth())
        }
        Button(
            onClick = { vm.backupMessage = null; save.launch("harness-control-sicherung-${LocalDate.now()}.hcbak") },
            enabled = pwOk && vaultOk && !vm.backupBusy,
            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        ) { Text(stringResource(R.string.backup_save)) }

        Text(stringResource(R.string.backup_import_title), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
        Text(stringResource(R.string.backup_import_text), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { vm.backupMessage = null; pick.launch(arrayOf("*/*")) }, enabled = !vm.backupBusy, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.backup_import_pick)) }
        AutoBackupSection(vm)
        vm.backupMessage?.let { Text(stringResource(it), color = if (it == R.string.backup_saved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error) }
    }
}

/** The dialogs of an import (password, preview with duplicate choice, result); they sit over any screen because a file can also arrive from outside. */
@Composable
fun ImportDialogs(vm: AppViewModel) {
    when (val st = vm.importState) {
        null -> Unit
        is ImportState.NeedPassword -> {
            var pw by remember(st) { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { vm.cancelImport() },
                title = { Text(stringResource(R.string.backup_password)) },
                text = {
                    Column {
                        OutlinedTextField(pw, { pw = it }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
                        if (st.wrong) Text(stringResource(R.string.import_password_wrong), color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = { Button(onClick = { vm.importPassword(st, pw.toCharArray()) }, enabled = !vm.backupBusy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.ok)) } },
                dismissButton = { TextButton(onClick = { vm.cancelImport() }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        is ImportState.Preview -> {
            var mode by remember(st) { mutableStateOf(DuplicateMode.MERGE) }
            var vaultPw by remember(st) { mutableStateOf("") }
            val p = st.plan
            AlertDialog(
                onDismissRequest = { vm.cancelImport() },
                title = { Text(stringResource(R.string.import_preview_title)) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text(stringResource(R.string.import_preview, p.newServers.size, p.duplicates.size, p.newKeys.size, st.data.history.size))
                        if (st.data.extras.vault != null) {
                            Text(stringResource(R.string.fs_s_import_vault), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
                            OutlinedTextField(vaultPw, { vaultPw = it }, label = { Text(stringResource(R.string.fs_s_backup_vault_pw)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = vm.importVaultWrong, modifier = Modifier.fillMaxWidth())
                            if (vm.importVaultWrong) Text(stringResource(R.string.fs_s_import_vault_wrong), color = MaterialTheme.colorScheme.error)
                        }
                        if (p.lostKeys > 0) Text(stringResource(R.string.import_lost_keys, p.lostKeys), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                        if (p.duplicates.isNotEmpty()) {
                            Text(stringResource(R.string.import_dups, p.duplicates.joinToString { it.first.name }), modifier = Modifier.padding(top = 8.dp))
                            for ((m, label) in listOf(DuplicateMode.MERGE to R.string.import_merge, DuplicateMode.SKIP to R.string.import_skip)) {
                                Row(Modifier.fillMaxWidth().clickable { mode = m }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                                    RadioButton(selected = mode == m, onClick = { mode = m })
                                    Text(stringResource(label))
                                }
                            }
                        }
                    }
                },
                confirmButton = { Button(onClick = { vm.applyImport(st, mode, vaultPw.toCharArray()) }, enabled = !vm.backupBusy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.import_do)) } },
                dismissButton = { TextButton(onClick = { vm.cancelImport() }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        is ImportState.Failed -> AlertDialog(
            onDismissRequest = { vm.importState = null },
            text = { Text(stringResource(st.message)) },
            confirmButton = { TextButton(onClick = { vm.importState = null }) { Text(stringResource(R.string.ok)) } },
        )
        is ImportState.Done -> AlertDialog(
            onDismissRequest = { vm.importState = null },
            text = {
                Column {
                    Text(stringResource(R.string.import_done, st.servers, st.keys, st.chats))
                    if (st.vault >= 0) Text(stringResource(R.string.fs_s_import_vault_done, st.vault))
                    if (st.vaultLeftOut) Text(stringResource(R.string.fs_s_import_vault_out))
                }
            },
            confirmButton = { TextButton(onClick = { vm.importState = null }) { Text(stringResource(R.string.ok)) } },
        )
    }
}

/** After a password login: add the phone's key to the server, with one tap. */
@Composable
fun KeyOfferDialog(vm: AppViewModel) {
    val o = vm.keyOffer ?: return
    when (o.result) {
        null -> AlertDialog(
            onDismissRequest = { vm.dismissKeyOffer(false) },
            title = { Text(stringResource(R.string.offer_title)) },
            text = { Text(stringResource(R.string.offer_text)) },
            confirmButton = { Button(onClick = { vm.enrollKey() }, enabled = !o.busy, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.offer_yes)) } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.dismissKeyOffer(true) }, enabled = !o.busy) { Text(stringResource(R.string.offer_never)) }
                    TextButton(onClick = { vm.dismissKeyOffer(false) }, enabled = !o.busy) { Text(stringResource(R.string.offer_later)) }
                }
            },
        )
        else -> AlertDialog(
            onDismissRequest = { vm.closeKeyOffer() },
            text = { Text(stringResource(if (o.result == true) R.string.offer_done else R.string.offer_failed)) },
            confirmButton = { TextButton(onClick = { vm.closeKeyOffer() }) { Text(stringResource(R.string.ok)) } },
        )
    }
}
