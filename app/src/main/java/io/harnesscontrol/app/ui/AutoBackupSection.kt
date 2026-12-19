package io.harnesscontrol.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.TimeFormat

private const val MIN_PASSWORD = 8

/** The "Automatic backup" part of the backup screen: off until the user types a password and picks a folder; then it shows the folder and the last run. */
@Composable
fun AutoBackupSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    val st = AutoBackupHub.state(ctx)
    var help by remember { mutableStateOf(false) }
    var pw by remember { mutableStateOf("") }
    var pw2 by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            AutoBackupHub.enable(ctx, uri, pw)
            pw = ""; pw2 = ""
            AutoBackupHub.runIfDue(vm)
        }
    }
    Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.bak1712_title), style = MaterialTheme.typography.titleMedium)
            HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), { help = !help })
        }
        if (help) Text(stringResource(R.string.bak1712_help), style = MaterialTheme.typography.bodySmall)
        if (st.enabled) {
            Text(stringResource(R.string.bak1712_folder, android.net.Uri.parse(st.folder).lastPathSegment.orEmpty()))
            Text(if (st.lastMs == 0L) stringResource(R.string.bak1712_never) else stringResource(R.string.bak1712_last, TimeFormat.dateTime(st.lastMs)))
            if (st.failed) Text(stringResource(R.string.bak1712_failed), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = { AutoBackupHub.disable(ctx) }, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.bak1712_off)) }
        } else {
            OutlinedTextField(pw, { pw = it }, label = { Text(stringResource(R.string.backup_password)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), supportingText = { Text(stringResource(R.string.backup_password_hint)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pw2, { pw2 = it }, label = { Text(stringResource(R.string.backup_password2)) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), isError = pw2.isNotEmpty() && pw != pw2, modifier = Modifier.fillMaxWidth())
            Button(onClick = { pick.launch(null) }, enabled = pw.length >= MIN_PASSWORD && pw == pw2, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text(stringResource(R.string.bak1712_pick)) }
        }
    }
}
