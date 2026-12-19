package io.harnesscontrol.app.ui

import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.core.CoverWay
import io.harnesscontrol.app.core.LockPolicy
import io.harnesscontrol.app.vault.VaultHub

/** How the app cover can be opened on this phone right now; READY while there is no activity to ask. */
fun coverWayNow(): CoverWay {
    val g = VaultHub.gate ?: return CoverWay.READY
    return LockPolicy.coverWay(g.available(), VaultHub.lock.credential, g.credentialAvailable())
}

/** The system page where a PIN, pattern or fingerprint is set up. */
fun openSecuritySettings(ctx: Context) {
    try { ctx.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) { ctx.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Switch the app cover on: where the phone has no way to open it, the dialog that leads to the screen lock setup is shown instead (nothing is changed). */
fun enableAppLock(onNeedSetup: () -> Unit) { if (!VaultHub.lock.tryEnableApp(coverWayNow())) onNeedSetup() }

@Composable
fun LockSetupDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.fs_s_lock_setup_title)) },
        text = { Text(stringResource(R.string.fs_s_lock_setup_text)) },
        confirmButton = { TextButton(onClick = { openSecuritySettings(ctx); onClose() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_s_lock_setup_open)) } },
        dismissButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Once, on a phone that had the app before the lock became "on from the factory": "Switch the app lock on?" (Not now = never again by itself). */
@Composable
fun LockAskDialog() {
    val lock = VaultHub.lock
    if (!lock.askPending) return
    var setup by remember { mutableStateOf(false) }
    if (setup) { LockSetupDialog { setup = false }; return }
    AlertDialog(
        onDismissRequest = { lock.answerAsk() },
        title = { Text(stringResource(R.string.fs_s_lock_ask_title)) },
        text = { Text(stringResource(R.string.fs_s_lock_ask_text)) },
        confirmButton = { TextButton(onClick = { enableAppLock { setup = true }; if (!setup) lock.answerAsk() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_s_lock_ask_yes)) } },
        dismissButton = { TextButton(onClick = { lock.answerAsk() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.fs_s_lock_ask_no)) } },
    )
}
