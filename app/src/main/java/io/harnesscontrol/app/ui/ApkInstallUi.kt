package io.harnesscontrol.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ApkInstall
import java.io.File

/**
 * "Install" for an app file Claude sent: nothing is installed before the user taps the button here. The dialog shows the SHA-256 of the file as it lies on the phone, so it can be compared
 * with what the sender says; the system's package installer then asks again. If this app may not install apps yet, the button opens the system page where that is switched on.
 */
@Composable
fun ApkInstallDialog(file: File, name: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val sum by produceState<String?>(null, file) { value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { file.inputStream().use(ApkInstall::sha256Hex) }.getOrNull() } }
    val allowed = ctx.packageManager.canRequestPackageInstalls()
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.y_apk_title), maxLines = 2) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(name, style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.y_apk_warn), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.y_apk_sum), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelMedium)
                SelectionContainer { Text(sum?.let(ApkInstall::readable) ?: "…", fontFamily = HcMono, style = MaterialTheme.typography.bodyMedium) }
                if (!allowed) Text(stringResource(R.string.y_apk_source), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val i = if (allowed) {
                        val uri = androidx.core.content.FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
                        Intent(Intent.ACTION_VIEW).setDataAndType(uri, ApkInstall.MIME).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    } else Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { ctx.startActivity(i) }
                    onClose()
                },
                enabled = sum != null, modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(if (allowed) R.string.y_apk_install else R.string.y_apk_settings)) }
        },
        dismissButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}
