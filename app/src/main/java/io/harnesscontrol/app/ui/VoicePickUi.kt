package io.harnesscontrol.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.voice.VoiceHub
import io.harnesscontrol.app.voice.TtsVoice
import io.harnesscontrol.app.voice.VoiceLang
import io.harnesscontrol.app.voice.VoiceLister
import io.harnesscontrol.app.voice.candidates
import io.harnesscontrol.app.voice.isOnline
import io.harnesscontrol.app.voice.qualityStep
import io.harnesscontrol.app.voice.toInfo

/** the button in the voice settings that opens the choice of the reading voice. */
@Composable
fun VoicePickButton(hub: VoiceHub) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({ open = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_pick_open)) }
    if (open) VoicePickDialog(hub) { open = false }
}

/** The voices of the phone's engine for the reading language, best first, each with a sample; "Automatic" is the first line and the default. */
@Composable
private fun VoicePickDialog(hub: VoiceHub, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val lang: VoiceLang = hub.speakLang
    var voices by remember { mutableStateOf<List<TtsVoice>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(hub.chosenVoice(lang)) }
    val lister = remember { VoiceLister(ctx) { l -> if (l == null) failed = true else voices = l.map { it.toInfo() } } }
    DisposableEffect(Unit) { onDispose { lister.shutdown() } }
    val sample = stringResource(R.string.voice_pick_sample)
    val list = voices?.let { candidates(it, lang, isOnline(ctx)) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.voice_pick_title, if (lang == VoiceLang.DE) stringResource(R.string.voice_lang_de) else stringResource(R.string.voice_lang_en))) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.voice_pick_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                when {
                    failed || (list != null && list.isEmpty()) -> { Text(stringResource(R.string.voice_pick_none), color = MaterialTheme.colorScheme.error); OutlinedButton({ openSpeechSettings(ctx) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_more_voices)) } }
                    list == null -> Text(stringResource(R.string.voice_pick_loading))
                    else -> {
                        VoiceRow(chosen == null, stringResource(R.string.voice_pick_auto), null, { chosen = null; hub.chooseVoice(lang, null) }) { lister.play("", sample, lang) }
                        list.forEach { v ->
                            val sub = stringResource(R.string.voice_pick_quality, qualityStep(v.quality)) + " · " + stringResource(if (v.network) R.string.voice_pick_network else R.string.voice_pick_local) + " · " + v.name
                            VoiceRow(chosen == v.name, v.tag, sub, { chosen = v.name; hub.chooseVoice(lang, v.name) }) { lister.play(v.name, sample, lang) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun VoiceRow(selected: Boolean, title: String, sub: String?, onSelect: () -> Unit, onPlay: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onSelect)
        Column(Modifier.weight(1f)) {
            Text(title)
            if (sub != null) Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HcIconButton(Icons.Rounded.PlayArrow, stringResource(R.string.voice_pick_play), onPlay)
    }
}
