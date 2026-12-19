package io.harnesscontrol.app.ui

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.chat.ServerChat
import io.harnesscontrol.app.chat.UpdateCheck
import io.harnesscontrol.app.chat.UpdateOffer
import io.harnesscontrol.app.chat.UpdateOutcome
import io.harnesscontrol.app.chat.UpdatePolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** The rule for this app: its own version name, the time of the last showing in the preferences (at most once in 6 hours). */
fun updatePolicyFor(ctx: Context, prefs: SharedPreferences) = UpdatePolicy(
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull().orEmpty(),
    System::currentTimeMillis, { prefs.getLong("update_shown", 0L) }, { prefs.edit().putLong("update_shown", it).apply() },
)

/** The certificates an app file is signed with; empty if the system cannot read them. */
@Suppress("DEPRECATION")
private fun signersOf(pm: PackageManager, apkPath: String?, pkg: String): List<ByteArray> = try {
    if (Build.VERSION.SDK_INT >= 28) {
        val info = if (apkPath != null) pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES) else pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        info?.signingInfo?.apkContentsSigners?.map { it.toByteArray() }.orEmpty()
    } else {
        val info = if (apkPath != null) pm.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNATURES) else pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES)
        info?.signatures?.map { it.toByteArray() }.orEmpty()
    }
} catch (_: Exception) { emptyList() }

/** The downloaded file is signed like this app (else the system would refuse the update anyway: better to say it before). */
private fun signedLikeUs(ctx: Context, file: File) = UpdateCheck.sameSigners(signersOf(ctx.packageManager, file.path, ctx.packageName), signersOf(ctx.packageManager, null, ctx.packageName))

/**
 * "New version x.y.z available (server)" in the chat list, with "Download and install" and "Later". Nothing is installed by this alone: after the download the checksum
 * of the offer and the signature are checked, then the usual install dialog (with the SHA-256 and the system's installer) asks.
 */
@Composable
fun UpdateBanner(vm: AppViewModel, chat: ServerChat, offer: UpdateOffer) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    var ready by remember { mutableStateOf<File?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text(stringResource(R.string.fs_k_update_title, offer.version), style = MaterialTheme.typography.bodyMedium)
        failed?.let { Text(stringResource(failedText(it)), Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) }
        Row {
            TextButton(
                onClick = {
                    failed = null; progress = 0f
                    scope.launch {
                        val r = chat.fetchUpdate(File(vm.chatFilesDir, "update"), offer) { d, t -> if (t > 0) progress = d.toFloat() / t }
                        progress = null
                        when {
                            r is UpdateOutcome.Failed -> failed = r.code
                            r is UpdateOutcome.Ready && !withContext(Dispatchers.IO) { signedLikeUs(ctx, r.file) } -> { r.file.delete(); failed = "signature" }
                            r is UpdateOutcome.Ready -> ready = r.file
                        }
                    }
                },
                enabled = progress == null, modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.fs_k_update_install)) }
            TextButton(onClick = chat::dismissUpdate, enabled = progress == null, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_k_update_later)) }
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    ready?.let { f -> ApkInstallDialog(f, f.name) { ready = null; chat.dismissUpdate() } }
}

private fun failedText(code: String) = when {
    code == "checksum" -> R.string.fs_k_update_err_checksum
    code == "signature" -> R.string.fs_k_update_err_signature
    code == "offline" || code == "network" -> R.string.fs_k_update_err_network
    else -> R.string.fs_k_update_err_other
}
