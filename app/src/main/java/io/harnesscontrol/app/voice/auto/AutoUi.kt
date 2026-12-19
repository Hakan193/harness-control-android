package io.harnesscontrol.app.voice.auto

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.ui.HcIcon
import io.harnesscontrol.app.voice.AutoPhase
import io.harnesscontrol.app.voice.VoiceLang
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The big Auto button: off it starts the mode, on it is the one tap that does the right thing for the moment (stop reading or recording, or "wake word" while waiting).
 * [wake] is the wake word shown in the hint. The same actions are on the media keys.
 */
@Composable
fun AutoBigButton(phase: AutoPhase, wake: String, onTap: () -> Unit, modifier: Modifier = Modifier) {
    val (icon, label) = when (phase) {
        AutoPhase.OFF -> Icons.Rounded.AutoMode to stringResource(R.string.auto_big_start)
        AutoPhase.LISTEN -> Icons.Rounded.Stop to stringResource(R.string.auto_big_listen)
        AutoPhase.READ, AutoPhase.CARD_ANSWER, AutoPhase.CARD_CONFIRM -> Icons.Rounded.Stop to stringResource(R.string.auto_big_read)
        AutoPhase.WAKE -> Icons.Rounded.PlayArrow to stringResource(R.string.auto_big_wake, wake)
        AutoPhase.WAIT_REPLY -> Icons.Rounded.Mic to stringResource(R.string.auto_big_wait)
    }
    Button(onClick = onTap, enabled = phase != AutoPhase.WAIT_REPLY, modifier = modifier.fillMaxWidth().heightIn(min = 120.dp).semantics { contentDescription = label }) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            HcIcon(icon, null, size = 48.dp)
            Text(if (phase == AutoPhase.OFF) stringResource(R.string.auto_big_start) else label, style = MaterialTheme.typography.titleMedium)
        }
    }
}

/** What the loading of the wake word model looks like on the screen. */
class WakeSetup(private val models: WakeModels, private val lang: () -> VoiceLang) {
    var ready by mutableStateOf(models.dir(lang()) != null); private set
    var loadedMb by mutableStateOf<Int?>(null); private set
    var error by mutableStateOf<ModelResult?>(null); private set
    suspend fun load() {
        val l = lang(); error = null; loadedMb = 0
        val r = withContext(Dispatchers.IO) { models.install(l) { loadedMb = (it / 1_000_000).toInt() } }
        loadedMb = null; ready = models.dir(l) != null; error = if (r == ModelResult.OK) null else r
    }
}

/** The part of the settings about the offline wake word: what it does, the model, the echo canceller, the media keys. */
@Composable
fun WakeSettings(setup: WakeSetup, lang: VoiceLang, aec: Boolean, onAec: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val mb = WAKE_MODELS.getValue(lang).megabytes
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.wake_title), style = MaterialTheme.typography.titleSmall)
        Text(stringResource(R.string.wake_note, mb), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(stringResource(if (setup.ready) R.string.wake_status_ready else R.string.wake_status_missing), style = MaterialTheme.typography.bodyMedium)
        setup.error?.let { Text(stringResource(when (it) { ModelResult.NETWORK -> R.string.wake_err_network; ModelResult.CHECKSUM -> R.string.wake_err_checksum; else -> R.string.wake_err_broken }), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
        if (!setup.ready || setup.error != null) OutlinedButton(onClick = { scope.launch { setup.load() } }, enabled = setup.loadedMb == null, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(setup.loadedMb?.let { stringResource(R.string.wake_loading, it) } ?: stringResource(R.string.wake_load, mb))
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) { Checkbox(aec, onAec); Text(stringResource(R.string.wake_aec), Modifier.weight(1f).padding(start = 4.dp)) }
        Text(stringResource(R.string.wake_keys_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
