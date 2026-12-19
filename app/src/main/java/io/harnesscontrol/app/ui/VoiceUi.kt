package io.harnesscontrol.app.ui

import io.harnesscontrol.app.core.ThemaWerte
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.voice.AutoPhase
import io.harnesscontrol.app.voice.OfflineSupport
import io.harnesscontrol.app.voice.VoiceError
import io.harnesscontrol.app.voice.VoiceHub
import io.harnesscontrol.app.voice.VoiceLang

@Composable
fun voiceErrorText(e: VoiceError): String = stringResource(
    when (e) {
        VoiceError.NOTHING_HEARD -> R.string.voice_err_nothing
        VoiceError.NETWORK -> R.string.voice_err_network
        VoiceError.PERMISSION -> R.string.voice_err_permission
        VoiceError.LANGUAGE_MISSING -> R.string.voice_err_lang_missing
        VoiceError.LANGUAGE_UNSUPPORTED -> R.string.voice_err_lang_unsupported
        VoiceError.BUSY -> R.string.voice_err_busy
        VoiceError.AUDIO -> R.string.voice_err_audio
        VoiceError.READING -> R.string.voice_err_reading
        VoiceError.SPEECH_ENGINE -> R.string.voice_err_speech_engine
        VoiceError.NOT_CONNECTED -> R.string.voice_err_not_connected
        VoiceError.NOT_SENT -> R.string.voice_err_not_sent
        VoiceError.KEY_REJECTED -> R.string.c_err_key_rejected
        VoiceError.SERVICE -> R.string.c_err_service
        VoiceError.TOO_LONG -> R.string.c_err_too_long
        VoiceError.OTHER -> R.string.voice_err_other
    },
)

/** [voiceErrorText] for use in callbacks: the texts are read when composing, the lookup happens later. */
@Composable
fun voiceErrorTextOf(): (VoiceError) -> String { val all = VoiceError.entries.associateWith { voiceErrorText(it) }; return { all.getValue(it) } }

@Composable
private fun langName(l: VoiceLang) = stringResource(if (l == VoiceLang.DE) R.string.voice_lang_de else R.string.voice_lang_en)

/** Language of dictation and reading, offline wish and voice. Kept on the phone. */
@Composable
fun VoiceSettingsDialog(hub: VoiceHub, onClose: () -> Unit) {
    var help by remember { mutableStateOf(false) }
    var tut by remember { mutableStateOf(false) }
    if (help) HelpDialog(R.string.help_voice) { help = false }
    if (tut) AutoTutorialDialog { tut = false }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.voice_settings)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.voice_dict_lang), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { VoiceLang.entries.forEach { l -> FilterChip(hub.dictLang == l, { hub.chooseDictLang(l) }, label = { Text(langName(l)) }, modifier = Modifier.heightIn(min = 48.dp)) } }
                Text(stringResource(R.string.voice_speak_lang), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { VoiceLang.entries.forEach { l -> FilterChip(hub.speakLang == l, { hub.chooseSpeakLang(l) }, label = { Text(langName(l)) }, modifier = Modifier.heightIn(min = 48.dp)) } }
                SpeechRateRow(hub)
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hub.offline, { hub.chooseOffline(it) })
                    Text(stringResource(R.string.voice_offline), Modifier.weight(1f))
                }
                Text(
                    stringResource(
                        when (hub.offlineSupport) {
                            OfflineSupport.ON_DEVICE -> R.string.voice_offline_on_device
                            OfflineSupport.NOT_AVAILABLE -> R.string.voice_offline_none
                            OfflineSupport.UNKNOWABLE_OLD_ANDROID -> R.string.voice_offline_old
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                ProviderSection(hub, io.harnesscontrol.app.voice.Purpose.DICTATION)
                ProviderSection(hub, io.harnesscontrol.app.voice.Purpose.SPEECH)
                VoicePickButton(hub)
                SystemVoicesButton()
                Text(stringResource(R.string.auto_settings), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                val d = io.harnesscontrol.app.voice.defaultWords(hub.dictLang)
                OutlinedTextField(hub.sendWord, { hub.chooseSendWord(it) }, label = { Text(stringResource(R.string.auto_send_word, d.send)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(hub.wakeWord, { hub.chooseWakeWord(it) }, label = { Text(stringResource(R.string.auto_wake_word, d.wake)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(hub.voiceStop, { hub.chooseVoiceStop(it) })
                    Text(stringResource(R.string.auto_voice_stop), Modifier.weight(1f))
                }
                Text(stringResource(R.string.auto_voice_stop_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { tut = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.auto_tut_show)) }
                val wakeSetup = remember(hub.dictLang) { io.harnesscontrol.app.voice.auto.WakeSetup(hub.wakeModels) { hub.dictLang } }
                io.harnesscontrol.app.voice.auto.WakeSettings(wakeSetup, hub.dictLang, hub.wakeAec, { hub.chooseWakeAec(it) })
                Text(stringResource(R.string.voice_privacy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = { TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
        dismissButton = { TextButton(onClick = { help = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.voice_help)) } },
    )
}

/** Auto mode: the screen shows only what is happening, the text, and big buttons. */
@Composable
fun AutoPanel(hub: VoiceHub, onHelp: () -> Unit, onOff: () -> Unit) {
    val w = hub.autoWords()
    val title = when (hub.autoPhase) {
        AutoPhase.LISTEN -> stringResource(R.string.auto_listen, w.send)
        AutoPhase.WAIT_REPLY -> stringResource(R.string.auto_wait)
        AutoPhase.READ -> stringResource(if (hub.voiceStop) R.string.auto_read_stop else R.string.auto_read, w.stop)
        AutoPhase.WAKE -> stringResource(R.string.auto_wake, w.wake)
        AutoPhase.CARD_ANSWER -> stringResource(R.string.auto_card_answer, hub.autoCardTitle.orEmpty())
        AutoPhase.CARD_CONFIRM -> stringResource(R.string.auto_card_confirm, hub.autoCandidate.orEmpty(), w.confirm)
        AutoPhase.OFF -> ""
    }
    val recording = hub.autoPhase == AutoPhase.LISTEN
    androidx.compose.material3.Surface(color = if (recording) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer, shape = androidx.compose.foundation.shape.RoundedCornerShape(ThemaWerte.ECKE_BANNER.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) { if (recording) { HcIcon(Icons.Rounded.FiberManualRecord, null, tint = MaterialTheme.colorScheme.error, size = ICON_SMALL); Spacer(Modifier.width(6.dp)) }; Text(title, style = MaterialTheme.typography.titleMedium) }
            Text(hub.autoText.ifBlank { " " }, Modifier.heightIn(min = 72.dp), style = MaterialTheme.typography.headlineSmall)
            hub.autoSendIn?.let { Text(stringResource(R.string.auto_sending_in, (it + 99) / 100 / 10.0), style = MaterialTheme.typography.bodyMedium) }
            (hub.autoError ?: hub.read.error)?.let { Text(voiceErrorText(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val stop = stringResource(R.string.auto_stop)
                io.harnesscontrol.app.voice.auto.AutoBigButton(hub.autoPhase, w.wake, onTap = { hub.autoTap() }, modifier = Modifier.weight(1f))
                val keep = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = androidx.compose.material3.LocalContentColor.current)
                OutlinedButton(onClick = onOff, colors = keep, modifier = Modifier.heightIn(min = 72.dp)) { Text(stringResource(R.string.auto_off)) }
                HcIconButton(Icons.Rounded.HelpOutline, stringResource(R.string.help_title), onHelp)
            }
        }
    }
}

/** Four short steps, shown the first time and from the question mark of the panel. */
@Composable
fun AutoTutorialDialog(onClose: () -> Unit) {
    var page by remember { mutableStateOf(0) }
    val steps = listOf(R.string.auto_tut_1 to R.string.auto_tut_1_text, R.string.auto_tut_2 to R.string.auto_tut_2_text, R.string.auto_tut_3 to R.string.auto_tut_3_text, R.string.auto_tut_4 to R.string.auto_tut_4_text)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.auto_tut_title, page + 1, steps.size)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(steps[page].first), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(steps[page].second), style = MaterialTheme.typography.bodyLarge)
            }
        },
        confirmButton = { TextButton(onClick = { if (page < steps.lastIndex) page++ else onClose() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(if (page < steps.lastIndex) R.string.auto_tut_next else R.string.auto_tut_done)) } },
        dismissButton = { if (page > 0) TextButton(onClick = { page-- }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.auto_tut_back)) } else TextButton(onClick = onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.close)) } },
    )
}
