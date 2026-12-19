package io.harnesscontrol.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.harnesscontrol.app.R
import io.harnesscontrol.app.voice.ApiResult
import io.harnesscontrol.app.voice.Preset
import io.harnesscontrol.app.voice.Presets
import io.harnesscontrol.app.voice.Profile
import io.harnesscontrol.app.voice.ProviderType
import io.harnesscontrol.app.voice.Purpose
import io.harnesscontrol.app.voice.UrlCheck
import io.harnesscontrol.app.voice.VoiceHub
import io.harnesscontrol.app.voice.checkBaseUrl
import io.harnesscontrol.app.voice.needsKey
import java.util.UUID

/** The providers of one purpose (dictation or voice): the phone's own, and the ones the user set up, one in use. */
@Composable
fun ProviderSection(hub: VoiceHub, purpose: Purpose) {
    val dict = purpose == Purpose.DICTATION
    var edit by remember { mutableStateOf<Profile?>(null) }
    var adding by remember { mutableStateOf(false) }
    val active = hub.activeId(purpose)
    Text(stringResource(if (dict) R.string.c_dict_provider else R.string.c_speech_provider), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(active == null, { hub.chooseProvider(purpose, null) }); Text(stringResource(if (dict) R.string.c_dict_phone else R.string.c_speech_phone))
    }
    for (p in hub.profiles(purpose)) {
        val hasKey = hub.hasKey(purpose, p.id)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(active == p.id, { hub.chooseProvider(purpose, p.id) })
            Column(Modifier.weight(1f)) {
                Text(p.name)
                val note = when { needsKey(p) && !hasKey -> R.string.c_no_key; hasKey -> R.string.c_key_saved; else -> null }
                Text(p.model + (if (note != null) " · " + stringResource(note) else ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HcIconButton(Icons.Rounded.Edit, stringResource(R.string.c_provider_edit), { edit = p })
        }
    }
    TextButton({ adding = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_provider_add)) }
    if (active != null && !hub.inUse(purpose)) Text(stringResource(if (dict) R.string.c_dict_fallback else R.string.c_speech_fallback), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    Text(stringResource(if (dict) R.string.c_dict_cloud_note else R.string.c_speech_cloud_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (adding) ProfileDialog(hub, purpose, null) { adding = false }
    edit?.let { ProfileDialog(hub, purpose, it) { edit = null } }
}

/** Opens the speech output settings of the phone, where any installed engine (also one with Piper voices) is chosen; this app reads with it. */
@Composable
fun SystemVoicesButton() {
    val ctx = LocalContext.current
    Text(stringResource(R.string.c_more_voices_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    OutlinedButton({ openSpeechSettings(ctx) }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_more_voices)) }
}

internal fun openSpeechSettings(ctx: Context) {
    for (a in listOf("com.android.settings.TTS_SETTINGS", Settings.ACTION_SETTINGS)) {
        try { ctx.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return } catch (_: ActivityNotFoundException) { } catch (_: SecurityException) { }
    }
}

@Composable
private fun ProfileDialog(hub: VoiceHub, purpose: Purpose, initial: Profile?, onClose: () -> Unit) {
    val dict = purpose == Purpose.DICTATION
    val presets = Presets.all.filter { !dict || it.type == ProviderType.OPENAI_COMPAT }
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var type by remember { mutableStateOf(initial?.type ?: ProviderType.OPENAI_COMPAT) }
    var url by remember { mutableStateOf(initial?.baseUrl ?: presets.first().baseUrl) }
    var model by remember { mutableStateOf(initial?.model ?: if (initial == null) presets.first().let { if (dict) it.dictModel else it.speechModel } else "") }
    var voice by remember { mutableStateOf(initial?.voice ?: "") }
    var key by remember { mutableStateOf("") }
    var dropKey by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Pair<String, String>>?>(null) } // id to shown name
    var listFor by remember { mutableStateOf("") }
    var status by remember { mutableStateOf<String?>(null) }
    val saved = initial?.let { hub.hasKey(purpose, it.id) } == true && !dropKey
    val urlCheck = checkBaseUrl(url)
    val draft = Profile(initial?.id ?: "new", name.trim(), type, url.trim(), model.trim(), voice.trim())
    val ok = name.isNotBlank() && urlCheck == UrlCheck.OK && model.isNotBlank()
    val loadingText = stringResource(R.string.c_loading)
    fun apply(p: Preset) { type = p.type; url = p.baseUrl; model = if (dict) p.dictModel else p.speechModel; if (!dict) voice = p.voice; if (name.isBlank()) name = p.name; list = null }
    fun typedKey(): String? = key.trim().ifBlank { null }
    val errorText = voiceErrorTextOf()

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(if (initial == null) R.string.c_provider_add else R.string.c_provider_edit)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.c_field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(stringResource(R.string.c_field_preset), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.forEach { p -> FilterChip(url == p.baseUrl, { apply(p) }, label = { Text(p.name) }, modifier = Modifier.heightIn(min = 48.dp)) }
                    FilterChip(presets.none { it.baseUrl == url }, { if (presets.any { it.baseUrl == url }) { url = "https://"; list = null } }, label = { Text(stringResource(R.string.c_preset_own)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                if (!dict) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(type == ProviderType.OPENAI_COMPAT, { type = ProviderType.OPENAI_COMPAT; list = null }, label = { Text(stringResource(R.string.c_type_openai)) }, modifier = Modifier.heightIn(min = 48.dp))
                    FilterChip(type == ProviderType.ELEVENLABS, { type = ProviderType.ELEVENLABS; list = null }, label = { Text(stringResource(R.string.c_type_eleven)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
                OutlinedTextField(
                    url, { url = it; list = null }, label = { Text(stringResource(R.string.c_field_url)) }, singleLine = true, isError = urlCheck != UrlCheck.OK, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    supportingText = { if (urlCheck != UrlCheck.OK) Text(stringResource(if (urlCheck == UrlCheck.NOT_HTTPS) R.string.c_url_https else R.string.c_url_invalid)) },
                )
                OutlinedTextField(
                    key, { key = it }, label = { Text(stringResource(if (saved) R.string.c_field_key_saved else R.string.c_field_key)) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                    supportingText = { Text(stringResource(if (needsKey(draft)) R.string.c_key_needed else R.string.c_key_optional)) },
                )
                if (saved) TextButton({ dropKey = true; key = "" }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_key_delete)) }
                OutlinedTextField(model, { model = it }, label = { Text(stringResource(R.string.c_field_model)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Box {
                    OutlinedButton(enabled = urlCheck == UrlCheck.OK, onClick = {
                        status = loadingText; listFor = "model"
                        hub.loadModels(purpose, draft, typedKey()) { r -> when (r) { is ApiResult.Ok -> { list = r.value.map { it to it }; status = null }; is ApiResult.Fail -> { list = null; status = errorText(r.error) } } }
                    }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_load_models)) }
                    DropdownMenu(list != null && listFor == "model", { list = null }) { list?.forEach { (id, label) -> DropdownMenuItem({ Text(label) }, { model = id; list = null }) } }
                }
                if (!dict) {
                    OutlinedTextField(voice, { voice = it }, label = { Text(stringResource(if (type == ProviderType.ELEVENLABS) R.string.c_field_voice_id else R.string.c_field_voice)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    if (type == ProviderType.ELEVENLABS) Box {
                        OutlinedButton(enabled = urlCheck == UrlCheck.OK, onClick = {
                            status = loadingText; listFor = "voice"
                            hub.loadVoices(purpose, draft, typedKey()) { r -> when (r) { is ApiResult.Ok -> { list = r.value.map { it.id to it.name }; status = null }; is ApiResult.Fail -> { list = null; status = errorText(r.error) } } }
                        }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_load_voices)) }
                        DropdownMenu(list != null && listFor == "voice", { list = null }) { list?.forEach { (id, label) -> DropdownMenuItem({ Text(label) }, { voice = id; list = null }) } }
                    }
                }
                status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Text(stringResource(if (dict) R.string.c_dict_cloud_note else R.string.c_speech_cloud_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (initial != null) TextButton({ hub.deleteProfile(purpose, initial.id); onClose() }, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.c_provider_delete), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = ok, modifier = Modifier.heightIn(min = 48.dp), onClick = {
                val id = initial?.id ?: UUID.randomUUID().toString().take(8)
                hub.saveProfile(purpose, draft.copy(id = id), if (dropKey) "" else typedKey())
                if (initial == null) hub.chooseProvider(purpose, id)
                onClose()
            }) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(stringResource(R.string.cancel)) } },
    )
}
